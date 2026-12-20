import Foundation
import Security
import Darwin
import Libmpv
import ComposeApp

@_silgen_name("nuvioValidateProfile")
private func goNuvioValidateProfile(_ profile: UnsafePointer<CChar>?) -> Int32
@_silgen_name("nuvioStartProfile")
private func goNuvioStartProfile(_ profile: UnsafePointer<CChar>?) -> Int64
@_silgen_name("nuvioStartFailure")
private func goNuvioStartFailure() -> UnsafeMutablePointer<CChar>?
@_silgen_name("nuvioStop")
private func goNuvioStop(_ handle: Int64)
@_silgen_name("nuvioPort")
private func goNuvioPort(_ handle: Int64) -> Int32
@_silgen_name("nuvioToken")
private func goNuvioToken(_ handle: Int64) -> UnsafeMutablePointer<CChar>?
@_silgen_name("nuvioProxyCounts")
private func goNuvioProxyCounts(_ handle: Int64, _ output: UnsafeMutablePointer<Int64>?)
@_silgen_name("nuvioStats")
private func goNuvioStats(_ handle: Int64, _ output: UnsafeMutablePointer<Int64>?)
@_silgen_name("nuvioProbe")
private func goNuvioProbe(_ handle: Int64) -> UnsafeMutablePointer<CChar>?
@_silgen_name("nuvioEgressAt")
private func goNuvioEgressAt(_ handle: Int64, _ endpoint: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>?

private struct StoredWireGuardProfile: Codable, Equatable {
    let name: String
    let contents: String
}

private struct IosWireGuardProfileRow: Codable {
    let id: String
    let name: String
}

final class IosWireGuardRuntime {
    static let shared = IosWireGuardRuntime()

    private let lock = NSRecursiveLock()
    private let defaults = UserDefaults.standard
    private let keychainService = "com.nuvio.iptv.app.wireguard-profile"
    private let profileIdsKey = "nuvio.wireguard.profile-ids"
    private let selectedProfileKey = "nuvio.wireguard.selected-profile"
    private let autoConnectKey = "nuvio.wireguard.auto-connect"
    private let protectionRequestedKey = "nuvio.wireguard.protection-requested"
    private var generation = 0
    private var handle: Int64 = 0
    private var port: Int32 = 0
    private var proxyToken: String?
    private var protectionRequested = UserDefaults.standard.bool(forKey: "nuvio.wireguard.protection-requested")
    private var status = "disconnected"
    private var detail = ""
    private var lastProbePassed = false
    private var playerCheck = "idle"

    private init() {
        if protectionRequested {
            detail = "Reconnect to continue protected requests."
        }
    }

    func profilesJson() -> String {
        lock.lock()
        defer { lock.unlock() }
        let rows = profileIds().compactMap { id -> IosWireGuardProfileRow? in
            guard let profile = readProfile(id: id) else { return nil }
            return IosWireGuardProfileRow(id: id, name: profile.name)
        }
        let profiles = rows.map { ["id": $0.id, "name": $0.name] }
        let selectedId: Any = defaults.string(forKey: selectedProfileKey) as Any? ?? NSNull()
        let object: [String: Any] = [
            "profiles": profiles,
            "selectedId": selectedId,
        ]
        return jsonString(object)
    }

    func snapshotJson() -> String {
        lock.lock()
        refreshStatusFromHandshakeLocked()
        let id = defaults.string(forKey: selectedProfileKey)
        let name = id.flatMap { readProfile(id: $0)?.name }
        var counts = [Int64](repeating: 0, count: 3)
        if handle != 0 {
            counts.withUnsafeMutableBufferPointer { goNuvioProxyCounts(handle, $0.baseAddress) }
        }
        let snapshot: [String: Any] = [
            "proxyChallenges": counts[0], "proxyAccepted": counts[1], "upstream407": counts[2],
            "status": status,
            "detail": detail,
            "profileName": name ?? "",
            "profileId": id ?? "",
            "autoConnect": defaults.bool(forKey: autoConnectKey),
            "protectionRequested": protectionRequested,
        ]
        lock.unlock()
        return jsonString(snapshot)
    }

    func proxyConfigurationJson() -> String {
        lock.lock()
        refreshStatusFromHandshakeLocked()
        let configuration: [String: Any] = [
            "enabled": protectionRequested,
            "running": handle != 0 && port > 0 && proxyToken != nil,
            "ready": handle != 0 && port > 0 && proxyToken != nil && lastProbePassed && status == "connected",
            "host": "127.0.0.1",
            "port": Int(port),
            "username": "nuvio",
            "password": proxyToken ?? "",
        ]
        lock.unlock()
        return jsonString(configuration)
    }

    func importProfile(name rawName: String, contents: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard profileIds().count < 32 else { return false }
        let contents = contents.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !contents.isEmpty, contents.utf8.count <= 1_048_576,
              contents.withCString({ goNuvioValidateProfile($0) }) == 1 else { return false }
        let name = String(rawName.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        let id = UUID().uuidString.lowercased()
        let profile = StoredWireGuardProfile(name: name.isEmpty ? "WireGuard profile" : name, contents: contents)
        guard let data = try? JSONEncoder().encode(profile), writeProfile(id: id, data: data) else { return false }

        var ids = profileIds()
        ids.append(id)
        defaults.set(ids, forKey: profileIdsKey)
        if defaults.string(forKey: selectedProfileKey) == nil {
            defaults.set(id, forKey: selectedProfileKey)
        }
        return true
    }

    func selectProfile(id: String) {
        lock.lock()
        defer { lock.unlock() }
        guard !protectionRequested, profileIds().contains(id), readProfile(id: id) != nil else { return }
        defaults.set(id, forKey: selectedProfileKey)
    }

    func removeProfile(id: String) {
        lock.lock()
        defer { lock.unlock() }
        guard !protectionRequested || defaults.string(forKey: selectedProfileKey) != id else { return }
        guard profileIds().contains(id), deleteItem(storageId(id)) else { return }
        var mapping = storageIds
        mapping.removeValue(forKey: id)
        defaults.set(mapping, forKey: storageIdsKey)
        defaults.set(profileIds().filter { $0 != id }, forKey: profileIdsKey)
        if defaults.string(forKey: selectedProfileKey) == id {
            defaults.removeObject(forKey: selectedProfileKey)
            defaults.set(false, forKey: autoConnectKey)
        }
    }

    func connect() {
        lock.lock()
        if handle != 0 || status == "connecting" {
            protectionRequested = true
            defaults.set(true, forKey: protectionRequestedKey)
            lock.unlock()
            return
        }
        protectionRequested = true
        defaults.set(true, forKey: protectionRequestedKey)
        status = "connecting"
        detail = ""
        lastProbePassed = false
        playerCheck = "idle"
        generation += 1
        let attempt = generation
        let profileId = defaults.string(forKey: selectedProfileKey)
        lock.unlock()

        guard let profileId else {
            setFailure("Choose a WireGuard profile before connecting.", generation: attempt)
            return
        }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self, let profile = self.readProfile(id: profileId) else {
                self?.setFailure("The selected WireGuard profile could not be read from Keychain.", generation: attempt)
                return
            }
            let newHandle = profile.contents.withCString { goNuvioStartProfile($0) }
            guard newHandle != 0 else {
                let reason = Self.takeString(goNuvioStartFailure())
                let message = reason.isEmpty || reason == "unavailable"
                    ? "The WireGuard userspace tunnel could not start."
                    : "The WireGuard userspace tunnel could not start (\(reason))."
                self.setFailure(message, generation: attempt)
                return
            }
            let newPort = goNuvioPort(newHandle)
            guard newPort > 0, let tokenPointer = goNuvioToken(newHandle) else {
                goNuvioStop(newHandle)
                self.setFailure("The authenticated local tunnel proxy could not start.", generation: attempt)
                return
            }
            let token = String(cString: tokenPointer)
            free(tokenPointer)

            self.lock.lock()
            guard self.generation == attempt, self.protectionRequested else {
                self.lock.unlock()
                goNuvioStop(newHandle)
                return
            }
            self.handle = newHandle
            self.port = newPort
            self.proxyToken = token
            self.status = "connecting"
            self.lock.unlock()
            self.verifyConnection(handle: newHandle, generation: attempt, attempt: 0)
        }
    }

    func disconnect() {
        lock.lock()
        generation += 1
        protectionRequested = false
        defaults.set(false, forKey: protectionRequestedKey)
        status = "disconnected"
        detail = ""
        lastProbePassed = false
        playerCheck = "idle"
        let oldHandle = handle
        handle = 0
        port = 0
        proxyToken = nil
        lock.unlock()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
    }

    func setAutoConnect(_ enabled: Bool) {
        defaults.set(enabled, forKey: autoConnectKey)
    }

    func applicationDidBecomeActive() {
        guard defaults.bool(forKey: autoConnectKey) else { return }
        connect()
    }

    func applicationDidEnterBackground() {
        lock.lock()
        generation += 1
        let oldHandle = handle
        handle = 0
        port = 0
        proxyToken = nil
        lastProbePassed = false
        status = "disconnected"
        detail = protectionRequested ? "Reconnect to continue protected requests." : ""
        lock.unlock()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
    }

    func verificationSettingsJson() -> String {
        jsonString([
            "ipEchoUrl": defaults.string(forKey: "nuvio.wireguard.verify.echo") ?? "https://api.ipify.org",
            "expectedIp": defaults.string(forKey: "nuvio.wireguard.verify.expected-ip") ?? "",
            "syntheticOrigin": defaults.string(forKey: "nuvio.wireguard.verify.origin") ?? "",
            "playlistUrl": defaults.string(forKey: "nuvio.wireguard.verify.playlist") ?? "",
            "guideUrl": defaults.string(forKey: "nuvio.wireguard.verify.guide") ?? "",
            "playerUrl": defaults.string(forKey: "nuvio.wireguard.verify.player") ?? "",
            "directComparison": defaults.bool(forKey: "nuvio.wireguard.verify.direct-comparison"),
        ])
    }

    func saveVerificationSettings(
        ipEchoUrl: String,
        expectedIp: String,
        syntheticOrigin: String,
        playlistUrl: String,
        guideUrl: String,
        playerUrl: String,
        directComparison: Bool
    ) {
        defaults.set(ipEchoUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.echo")
        defaults.set(expectedIp.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.expected-ip")
        defaults.set(syntheticOrigin.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.origin")
        defaults.set(playlistUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.playlist")
        defaults.set(guideUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.guide")
        defaults.set(playerUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "nuvio.wireguard.verify.player")
        defaults.set(directComparison, forKey: "nuvio.wireguard.verify.direct-comparison")
    }

    func checkEgress(url: String) -> String {
        lock.lock()
        let currentHandle = handle
        let verified = lastProbePassed && status == "connected"
        lock.unlock()
        guard currentHandle != 0, verified,
              let components = URLComponents(string: url), components.scheme?.lowercased() == "https",
              components.host?.isEmpty == false, components.user == nil, components.password == nil else { return "unavailable" }
        guard let result = url.withCString({ goNuvioEgressAt(currentHandle, $0) }) else { return "unavailable" }
        let address = String(cString: result)
        free(result)
        return address
    }

    func compareExpectedIp(actual: String, expected: String) -> Bool {
        guard let actual = Self.canonicalIp(actual), let expected = Self.canonicalIp(expected) else { return false }
        return actual == expected
    }

    func checkDirectEgress(url: String) -> String {
        guard let components = URLComponents(string: url), components.scheme?.lowercased() == "https",
              components.host?.isEmpty == false, components.user == nil, components.password == nil else { return "unavailable" }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 8
        configuration.timeoutIntervalForResource = 10
        let delegate = NoRedirectDelegate()
        let session = URLSession(configuration: configuration, delegate: delegate, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        guard let requestURL = URL(string: url) else { return "unavailable" }
        let task = session.dataTask(with: requestURL)
        task.resume()
        let address = delegate.waitForAddress(timeout: 11)
        task.cancel()
        return address
    }

    func startPlayerCheck(url: String) -> Bool {
        lock.lock()
        guard handle != 0, lastProbePassed, status == "connected", let token = proxyToken, port > 0 else {
            lock.unlock()
            return false
        }
        let proxyURL = "http://nuvio:\(token)@127.0.0.1:\(port)"
        playerCheck = "running"
        lock.unlock()

        guard let components = URLComponents(string: url), components.scheme?.lowercased() == "https",
              components.host?.isEmpty == false else {
            lock.lock(); playerCheck = "failed"; lock.unlock()
            return false
        }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let passed = IosLibmpvRouteCheck.run(url: url, proxyURL: proxyURL)
            guard let self else { return }
            self.lock.lock()
            self.playerCheck = passed ? "passed" : "failed"
            self.lock.unlock()
        }
        return true
    }

    func playerCheckStatus() -> String {
        lock.lock()
        let result = playerCheck
        lock.unlock()
        return result
    }

    private func verifyConnection(handle currentHandle: Int64, generation attempt: Int, attempt count: Int) {
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self else { return }
            let result = Self.takeString(goNuvioProbe(currentHandle))
            self.lock.lock()
            guard self.generation == attempt, self.handle == currentHandle, self.protectionRequested else {
                self.lock.unlock()
                return
            }
            if result == "ok" {
                self.status = "connected"
                self.detail = ""
                self.lastProbePassed = true
                self.lock.unlock()
                return
            }
            self.lastProbePassed = false
            if count >= 6 {
                self.status = "error"
                self.detail = "WireGuard did not pass the HTTPS tunnel check."
                self.handle = 0
                self.port = 0
                self.proxyToken = nil
                self.lock.unlock()
                goNuvioStop(currentHandle)
                return
            }
            self.lock.unlock()
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + 2) {
                self.verifyConnection(handle: currentHandle, generation: attempt, attempt: count + 1)
            }
        }
    }

    private func setFailure(_ message: String, generation attempt: Int) {
        lock.lock()
        guard generation == attempt else { lock.unlock(); return }
        status = "error"
        detail = message
        lastProbePassed = false
        lock.unlock()
    }

    private func refreshStatusFromHandshakeLocked() {
        guard handle != 0 else { return }
        var values = [Int64](repeating: 0, count: 3)
        values.withUnsafeMutableBufferPointer { buffer in
            goNuvioStats(handle, buffer.baseAddress)
        }
        let handshakeAge = Int64(Date().timeIntervalSince1970 * 1000) - values[2]
        if status == "connected" && (values[0] <= 0 || values[2] <= 0 || handshakeAge > 180_000) {
            status = "reconnecting"
        } else if lastProbePassed && values[0] > 0 && values[2] > 0 && handshakeAge <= 180_000 {
            status = "connected"
        }
    }

    private func profileIds() -> [String] {
        defaults.stringArray(forKey: profileIdsKey) ?? []
    }

    // Stage changed profiles under fresh Keychain accounts before publishing their IDs.
    private let storageIdsKey = "nuvio.wireguard.storage-ids"
    private var storageIds: [String: String] {
        defaults.dictionary(forKey: storageIdsKey) as? [String: String] ?? [:]
    }
    private func storageId(_ id: String) -> String { storageIds[id] ?? id }

    @discardableResult
    private func deleteItem(_ account: String) -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: account,
        ]
        let result = SecItemDelete(query as CFDictionary)
        return result == errSecSuccess || result == errSecItemNotFound
    }

    func accountProfilesJson() -> String? {
        lock.lock()
        defer { lock.unlock() }
        var rows = [[String: String]]()
        for id in profileIds().sorted() {
            guard let profile = readProfile(id: id) else { return nil }
            rows.append(["id": id, "name": profile.name, "protocol": "WIREGUARD", "configuration": profile.contents])
        }
        let value: [String: Any] = ["version": 1, "profiles": rows, "scope": "OFF",
            "selected": defaults.string(forKey: selectedProfileKey) as Any? ?? NSNull()]
        guard let data = try? JSONSerialization.data(withJSONObject: value, options: [.sortedKeys]) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func applyAccountProfiles(value: String, expected: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard accountProfilesJson() == expected, value.utf8.count <= 8 * 1024 * 1024,
              let payload = try? JSONSerialization.jsonObject(with: Data(value.utf8)) as? [String: Any],
              let rows = payload["profiles"] as? [[String: Any]], rows.count <= 32 else { return false }
        let previous = profileIds()
        let active = defaults.string(forKey: selectedProfileKey)
        var incoming = [String: StoredWireGuardProfile]()
        for row in rows {
            guard row["protocol"] as? String == "WIREGUARD", let id = row["id"] as? String,
                  UUID(uuidString: id)?.uuidString.lowercased() == id, incoming[id] == nil,
                  let name = row["name"] as? String, !name.isEmpty, name.utf8.count <= 256,
                  let config = row["configuration"] as? String, !config.utf8.contains(0),
                  config.utf8.count <= 1_048_576, config.withCString({ goNuvioValidateProfile($0) }) == 1 else { return false }
            incoming[id] = StoredWireGuardProfile(name: name, contents: config)
        }
        let selected = payload["selected"] as? String
        if let selected, incoming[selected] == nil { return false }
        let changesTarget = selected != active || active.map { incoming[$0] != readProfile(id: $0) } == true
        if protectionRequested && changesTarget { return false }
        var staged = [String]()
        var published = false
        defer { if !published { for key in staged { deleteItem(key) } } }
        var mapping = [String: String]()
        let oldKeys = previous.map { storageId($0) }
        for (id, profile) in incoming {
            if previous.contains(id), readProfile(id: id) == profile {
                mapping[id] = storageId(id)
            } else {
                let key = "sync-" + UUID().uuidString
                guard let data = try? JSONEncoder().encode(profile), writeProfile(id: key, data: data) else { return false }
                staged.append(key)
                mapping[id] = key
            }
        }
        defaults.set(mapping, forKey: storageIdsKey)
        defaults.set(incoming.keys.sorted(), forKey: profileIdsKey)
        defaults.set(selected, forKey: selectedProfileKey)
        if changesTarget || selected == nil { defaults.set(false, forKey: autoConnectKey) }
        published = true
        for key in oldKeys where !mapping.values.contains(key) { deleteItem(key) }
        return true
    }

    private func readProfile(id: String) -> StoredWireGuardProfile? {
        lock.lock()
        defer { lock.unlock() }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: storageId(id),
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return try? JSONDecoder().decode(StoredWireGuardProfile.self, from: data)
    }

    private func writeProfile(id: String, data: Data) -> Bool {
        let attributes: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: id,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        return SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess
    }

    private func jsonString(_ object: Any) -> String {
        guard JSONSerialization.isValidJSONObject(object),
              let data = try? JSONSerialization.data(withJSONObject: object, options: [.fragmentsAllowed]),
              let result = String(data: data, encoding: .utf8) else { return "{}" }
        return result
    }

    private static func takeString(_ pointer: UnsafeMutablePointer<CChar>?) -> String {
        guard let pointer else { return "unavailable" }
        let result = String(cString: pointer)
        free(pointer)
        return result
    }

    fileprivate static func canonicalIp(_ value: String) -> String? {
        let input = value.trimmingCharacters(in: .whitespacesAndNewlines)
        var v4 = in_addr()
        if input.withCString({ inet_pton(AF_INET, $0, &v4) }) == 1 {
            var output = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
            guard inet_ntop(AF_INET, &v4, &output, socklen_t(output.count)) != nil else { return nil }
            return String(cString: output)
        }
        var v6 = in6_addr()
        guard input.withCString({ inet_pton(AF_INET6, $0, &v6) }) == 1 else { return nil }
        var output = [CChar](repeating: 0, count: Int(INET6_ADDRSTRLEN))
        guard inet_ntop(AF_INET6, &v6, &output, socklen_t(output.count)) != nil else { return nil }
        return String(cString: output).lowercased()
    }
}

private final class NoRedirectDelegate: NSObject, URLSessionDataDelegate {
    private let lock = NSLock()
    private let completed = DispatchSemaphore(value: 0)
    private var responseIsOk = false
    private var responseData = Data()
    private var responseTooLarge = false
    private var result = "unavailable"

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        let accepted = (response as? HTTPURLResponse)?.statusCode == 200
        lock.lock()
        responseIsOk = accepted
        lock.unlock()
        completionHandler(accepted ? .allow : .cancel)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        lock.lock()
        if responseData.count + data.count > 64 {
            responseTooLarge = true
        } else {
            responseData.append(data)
        }
        let cancel = responseTooLarge
        lock.unlock()
        if cancel { dataTask.cancel() }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        lock.lock()
        if error == nil && responseIsOk && !responseTooLarge,
           let text = String(data: responseData, encoding: .utf8),
           let parsed = IosWireGuardRuntime.canonicalIp(text) {
            result = parsed
        }
        lock.unlock()
        completed.signal()
    }

    func waitForAddress(timeout: TimeInterval) -> String {
        _ = completed.wait(timeout: .now() + timeout)
        lock.lock()
        let value = result
        lock.unlock()
        return value
    }
}

final class NuvioIosWireGuardBridge: NSObject, IosWireGuardBridge {
    func accountProfilesJson() -> String? { IosWireGuardRuntime.shared.accountProfilesJson() }
    func applyAccountProfiles(value: String, expected: String) -> Bool {
        IosWireGuardRuntime.shared.applyAccountProfiles(value: value, expected: expected)
    }
    func profilesJson() -> String { IosWireGuardRuntime.shared.profilesJson() }
    func snapshotJson() -> String { IosWireGuardRuntime.shared.snapshotJson() }
    func proxyConfigurationJson() -> String { IosWireGuardRuntime.shared.proxyConfigurationJson() }
    func importProfile(name: String, contents: String) -> Bool { IosWireGuardRuntime.shared.importProfile(name: name, contents: contents) }
    func selectProfile(id: String) { IosWireGuardRuntime.shared.selectProfile(id: id) }
    func removeProfile(id: String) { IosWireGuardRuntime.shared.removeProfile(id: id) }
    func connect() { IosWireGuardRuntime.shared.connect() }
    func disconnect() { IosWireGuardRuntime.shared.disconnect() }
    func setAutoConnect(enabled: Bool) { IosWireGuardRuntime.shared.setAutoConnect(enabled) }
    func verificationSettingsJson() -> String { IosWireGuardRuntime.shared.verificationSettingsJson() }
    func saveVerificationSettings(ipEchoUrl: String, expectedIp: String, syntheticOrigin: String,
                                  playlistUrl: String, guideUrl: String, playerUrl: String, directComparison: Bool) {
        IosWireGuardRuntime.shared.saveVerificationSettings(ipEchoUrl: ipEchoUrl, expectedIp: expectedIp,
            syntheticOrigin: syntheticOrigin, playlistUrl: playlistUrl, guideUrl: guideUrl,
            playerUrl: playerUrl, directComparison: directComparison)
    }
    func checkEgress(url: String) -> String { IosWireGuardRuntime.shared.checkEgress(url: url) }
    func compareExpectedIp(actual: String, expected: String) -> Bool {
        IosWireGuardRuntime.shared.compareExpectedIp(actual: actual, expected: expected)
    }
    func checkDirectEgress(url: String) -> String { IosWireGuardRuntime.shared.checkDirectEgress(url: url) }
    func startPlayerCheck(url: String) -> Bool { IosWireGuardRuntime.shared.startPlayerCheck(url: url) }
    func playerCheckStatus() -> String { IosWireGuardRuntime.shared.playerCheckStatus() }
}

final class NuvioIosWireGuardBridgeCreator: NSObject, IosWireGuardBridgeCreator {
    func createBridge() -> any IosWireGuardBridge { NuvioIosWireGuardBridge() }
}

private final class IosLibmpvRouteCheck {
    static func run(url: String, proxyURL: String) -> Bool {
        guard let mpv = mpv_create() else { return false }
        defer { mpv_terminate_destroy(mpv) }
        let options = [
            ("config", "no"),
            ("terminal", "no"),
            ("vo", "null"),
            ("ao", "null"),
            ("hwdec", "no"),
            ("cache", "no"),
            ("stream-lavf-o", "http_proxy=\(proxyURL)"),
        ]
        for (name, value) in options {
            let result = name.withCString { key in value.withCString { mpv_set_option_string(mpv, key, $0) } }
            if result < 0 { return false }
        }
        guard mpv_initialize(mpv) >= 0 else { return false }
        let routedURL = "lavf://\(url)"
        let strings: [String?] = ["loadfile", routedURL, "replace", nil]
        var arguments: [UnsafePointer<CChar>?] = strings.map { value in
            value.flatMap { UnsafePointer<CChar>(strdup($0)) }
        }
        defer { arguments.forEach { if let value = $0 { free(UnsafeMutablePointer(mutating: value)) } } }
        guard mpv_command(mpv, &arguments) >= 0 else { return false }

        let deadline = Date().addingTimeInterval(45)
        while Date() < deadline {
            guard let event = mpv_wait_event(mpv, 0.5) else { continue }
            if event.pointee.event_id == MPV_EVENT_FILE_LOADED { return true }
            if event.pointee.event_id == MPV_EVENT_END_FILE,
               let data = event.pointee.data?.assumingMemoryBound(to: mpv_event_end_file.self),
               data.pointee.reason == MPV_END_FILE_REASON_ERROR { return false }
        }
        return false
    }
}
