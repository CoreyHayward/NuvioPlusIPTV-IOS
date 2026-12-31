import Foundation
import Security
import Darwin
import Libmpv
import ComposeApp

@_silgen_name("nuvioPolicy")
private func goPolicy(_ handle: Int64, _ httpOnly: Int32, _ lan: Int32)
@_silgen_name("nuvioOpenTunErrors")
private func openTunErrors(_ session: UnsafeMutableRawPointer, _ output: UnsafeMutablePointer<Int64>?)
@_silgen_name("nuvioPacketReport")
private func goPacketReport(_ handle: Int64) -> UnsafeMutablePointer<CChar>?
@_silgen_name("nuvioThroughput")
private func goThroughput(_ handle: Int64) -> UnsafeMutablePointer<CChar>?
@_silgen_name("nuvioOpenTraffic")
private func openTraffic(_ session: UnsafeMutableRawPointer, _ output: UnsafeMutablePointer<Int64>?)
@_silgen_name("nuvioReadBundle")
private func readBundle(_ data: UnsafeRawPointer, _ size: Int32) -> UnsafeMutablePointer<CChar>?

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

@_silgen_name("nuvioOpenProxy")
private func openProxy(_ tuned: Int32) -> Int64
@_silgen_name("nuvioOpenEvaluate")
private func openEvaluate(_ config: UnsafePointer<CChar>) -> Int32
@_silgen_name("nuvioOpenStart")
private func openStart(_ handle: Int64, _ config: UnsafePointer<CChar>, _ user: UnsafePointer<CChar>,
                       _ password: UnsafePointer<CChar>) -> UnsafeMutableRawPointer?
@_silgen_name("nuvioOpenStop")
private func openStop(_ session: UnsafeMutableRawPointer)
@_silgen_name("nuvioOpenState")
private func openState(_ session: UnsafeMutableRawPointer) -> Int32

private final class OpenSession {
    let pointer: UnsafeMutableRawPointer
    init?(_ profile: StoredWireGuardProfile, handle: Int64) {
        guard let result = profile.contents.withCString({ config in
            (profile.username ?? "").withCString { user in
                (profile.password ?? "").withCString { openStart(handle, config, user, $0) }
            }
        }) else { return nil }
        pointer = result
    }
    deinit {
        // Joining the core thread must never block the main thread or the runtime lock.
        let address = UInt(bitPattern: pointer)
        DispatchQueue.global().async { openStop(UnsafeMutableRawPointer(bitPattern: address)!) }
    }
}

private struct StoredWireGuardProfile: Codable, Equatable {
    let name: String
    let contents: String
    var openVPN: Bool?
    var username: String?
    var password: String?

    // Android's v1 payload stores service credentials in an inline auth-user-pass block.
    var portableConfiguration: String? {
        guard openVPN == true, let username, let password else { return contents }
        guard Self.validField(username), Self.validField(password) else { return nil }
        var lines = contents.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
        let matches = lines.indices.filter {
            let option = lines[$0].trimmingCharacters(in: .whitespaces).lowercased()
            return option.range(of: #"^(--)?auth-user-pass(\s.*)?$"#, options: .regularExpression) != nil
        }
        guard matches.count == 1, let index = matches.first else { return nil }
        lines[index] = "<auth-user-pass>\n\(username)\n\(password)\n</auth-user-pass>"
        return lines.joined(separator: "\n")
    }

    static func validField(_ field: String) -> Bool {
        let trimmed = field.trimmingCharacters(in: .whitespacesAndNewlines)
        return !trimmed.isEmpty && field.utf16.count <= 1024 && !trimmed.hasPrefix("</")
            && field.rangeOfCharacter(from: .newlines) == nil && !field.utf8.contains(0)
    }

    static func restoredOpenVPN(name: String, configuration: String) -> Self? {
        var lines = configuration.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
        let tags = lines.map { $0.trimmingCharacters(in: .whitespaces).lowercased() }
        let starts = tags.indices.filter { tags[$0] == "<auth-user-pass>" }
        let ends = tags.indices.filter { tags[$0] == "</auth-user-pass>" }
        var user: String?
        var secret: String?
        if let start = starts.first {
            guard starts.count == 1, ends == [start + 3],
                  validField(lines[start + 1]), validField(lines[start + 2]) else { return nil }
            user = lines[start + 1]
            secret = lines[start + 2]
            lines.replaceSubrange(start...start + 3, with: ["auth-user-pass"])
        } else if !ends.isEmpty { return nil }
        let config = lines.joined(separator: "\n")
        let auth = config.withCString { openEvaluate($0) }
        guard auth == (user == nil ? 1 : 2) else { return nil }
        return Self(name: name, contents: config, openVPN: true, username: user, password: secret)
    }
}

final class IosWireGuardRuntime {
    static let shared = IosWireGuardRuntime()

    private let lock = NSRecursiveLock()
    private var openSession: OpenSession?
    private let defaults = UserDefaults.standard
    private let keychainService = "com.nuvio.iptv.app.wireguard-profile"
    private let profileIdsKey = "nuvio.wireguard.profile-ids"
    private var user = 1
    private var playbackLifecycle = VpnBackgroundPlaybackState()
    private var foreground: Bool { playbackLifecycle.foreground }
    private var overrides: [String] {
        get { defaults.stringArray(forKey: "vpn.overrides") ?? [] }
        set { defaults.set(newValue, forKey: "vpn.overrides") }
    }
    private var suffix: String { overrides.contains(String(user)) ? ".p\(user)" : "" }
    private let sharedKey = "nuvio.wireguard.selected-profile"
    private var selectedProfileKey: String { sharedKey + suffix }
    private var protectionRequestedKey: String { "nuvio.wireguard.protection-requested" + suffix }
    private var lan: Bool { defaults.bool(forKey: "vpn.lan" + suffix) }
    private func mode(_ key: String) -> String {
        defaults.string(forKey: "vpn.mode" + key) ??
            (defaults.bool(forKey: "nuvio.wireguard.auto-connect" + key) ? "HTTP_HTTPS" : "OFF")
    }
    private func setMode(_ value: String, _ key: String) {
        defaults.set(value, forKey: "vpn.mode" + key)
    }
    private func updateRoute() {
        if handle != 0 { goPolicy(handle, mode(suffix) == "HTTP_ONLY" ? 1 : 0, lan ? 1 : 0) }
    }
    func forgetUser(_ id: Int) {
        lock.lock()
        defer { lock.unlock() }
        let key = ".p" + String(id)
        let wasActive = user == id && suffix == key
        if wasActive { disconnect() }
        overrides.removeAll { $0 == String(id) }
        for prefix in [sharedKey, "vpn.mode", "vpn.lan", "nuvio.wireguard.protection-requested"] {
            defaults.removeObject(forKey: prefix + key)
        }
        if wasActive && mode(suffix) != "OFF" {
            protectionRequested = true
            if foreground { connect() }
        }
    }
    func switchUser(_ id: Int) {
        lock.lock()
        defer { lock.unlock() }
        guard id > 0, id != user else { return }
        let old = suffix
        user = id
        guard old != suffix else { return }
        let resume = foreground
        // Profile changes must invalidate the old route even if a PiP player owns a lease.
        let oldHandle = suspendTunnelLocked()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
        protectionRequested = defaults.bool(forKey: protectionRequestedKey) || mode(suffix) != "OFF"
        detail = protectionRequested ? "Reconnect to continue protected requests." : ""
        if resume && mode(suffix) != "OFF" { connect() }
    }

    func configure(_ option: String, _ enabled: Bool) {
        lock.lock()
        defer { lock.unlock() }
        guard !protectionRequested else { return }
        switch option {
        case "personal":
            let key = String(user)
            if enabled && !overrides.contains(key) && overrides.count < 32 {
                let selected = defaults.string(forKey: sharedKey)
                let current = mode("")
                let bypass = lan
                overrides.append(key)
                defaults.set(selected, forKey: selectedProfileKey)
                setMode(current, suffix)
                defaults.set(bypass, forKey: "vpn.lan" + suffix)
                defaults.set(false, forKey: protectionRequestedKey)
            } else if !enabled {
                overrides.removeAll { $0 == key }
            }
        case "lan": defaults.set(enabled, forKey: "vpn.lan" + suffix)
        case "OFF", "HTTP_ONLY", "HTTP_HTTPS":
            guard option == "OFF" || defaults.string(forKey: selectedProfileKey) != nil else { return }
            setMode(option, suffix)
        default: return
        }
        if option != "lan" && mode(suffix) != "OFF" && foreground { connect() }
    }

    func editLogin(_ id: String, _ username: String, _ password: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard !protectionRequested || defaults.string(forKey: selectedProfileKey) != id,
              profileIds().contains(id), var profile = readProfile(id: id),
              profile.openVPN == true, profile.username != nil else { return false }
        profile.username = username
        profile.password = password
        guard profile.portableConfiguration != nil, let data = try? JSONEncoder().encode(profile) else { return false }
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService, kSecAttrAccount as String: storageId(id)]
        return SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary) == errSecSuccess
    }

    private var generation = 0
    private var handle: Int64 = 0
    private var port: Int32 = 0
    private var proxyToken: String?
    private var protectionRequested = UserDefaults.standard.bool(forKey: "nuvio.wireguard.protection-requested")
    private var status = "disconnected"
    private var detail = ""
    private var lastProbePassed = false
    private var playerCheck = "idle"
    private let packetTuningKey = "nuvio.vpn.test.large-packet-buffers"
    private var throughputRunning = false
    private var packetTuning: Bool {
        defaults.object(forKey: packetTuningKey) as? Bool ?? true
    }

    func setPacketTuning(enabled: Bool) {
        lock.lock()
        defaults.set(enabled, forKey: packetTuningKey)
        lock.unlock()
    }

    private init() {
        protectionRequested = defaults.bool(forKey: protectionRequestedKey) || mode(suffix) != "OFF"
        if protectionRequested {
            detail = "Reconnect to continue protected requests."
        }
    }

    func profilesJson() -> String {
        lock.lock()
        defer { lock.unlock() }
        let profiles = profileIds().compactMap { id -> [String: Any]? in
            guard let profile = readProfile(id: id) else { return nil }
            return ["id": id, "name": profile.name, "kind": profile.openVPN == true ? "OpenVPN" : "WireGuard",
                    "editable": profile.openVPN == true && profile.username != nil]
        }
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
        let selectedProfile = id.flatMap { readProfile(id: $0) }
        let name = selectedProfile?.name
        var counts = [Int64](repeating: 0, count: 3)
        if handle != 0 {
            counts.withUnsafeMutableBufferPointer { goNuvioProxyCounts(handle, $0.baseAddress) }
        }
        var traffic = [Int64](repeating: 0, count: 3)
        if handle != 0 {
            traffic.withUnsafeMutableBufferPointer { buffer in
                if let session = openSession { openTraffic(session.pointer, buffer.baseAddress) }
                else { goNuvioStats(handle, buffer.baseAddress) }
            }
        }
        var packetReport = ""
        var tunErrors = [Int64](repeating: 0, count: 2)
        if handle != 0, let session = openSession {
            if let result = goPacketReport(handle) {
                packetReport = String(cString: result)
                free(result)
            }
            tunErrors.withUnsafeMutableBufferPointer { openTunErrors(session.pointer, $0.baseAddress) }
        }
        let snapshot: [String: Any] = [
            "openVPN": selectedProfile?.openVPN == true,
            "packetTuning": packetTuning,
            "packetReport": packetReport,
            "coreTunWriteErrors": tunErrors[0], "coreTunReadErrors": tunErrors[1],
            "received": traffic[0], "sent": traffic[1], "mode": mode(suffix),
            "personal": !suffix.isEmpty, "lan": lan, "user": user,
            "proxyChallenges": counts[0], "proxyAccepted": counts[1], "upstream407": counts[2],
            "status": status,
            "detail": detail,
            "profileName": name ?? "",
            "profileId": id ?? "",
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

    func importProfile(name rawName: String, contents: String, username: String, password: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard profileIds().count < 32 else { return false }
        let contents = contents.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !contents.isEmpty, contents.utf8.count <= 1_048_576, !contents.utf8.contains(0) else { return false }
        let isOpen = rawName.lowercased().hasSuffix(".ovpn")
        let name = String(rawName.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        let id = UUID().uuidString.lowercased()
        let profile: StoredWireGuardProfile
        if isOpen && contents.lowercased().contains("<auth-user-pass>") {
            guard let parsed = StoredWireGuardProfile.restoredOpenVPN(name: name, configuration: contents)
                else { return false }
            profile = parsed
        } else {
            let auth = isOpen ? contents.withCString { openEvaluate($0) } : 0
            if isOpen {
                guard auth > 0, auth != 2 || (StoredWireGuardProfile.validField(username) &&
                    StoredWireGuardProfile.validField(password)) else { return false }
            } else if contents.withCString({ goNuvioValidateProfile($0) }) != 1 { return false }
            profile = StoredWireGuardProfile(name: name.isEmpty ? "VPN profile" : name, contents: contents,
                openVPN: isOpen ? true : nil, username: auth == 2 ? username : nil, password: auth == 2 ? password : nil)
        }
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
        for key in [""] + overrides.map({ ".p" + $0 }) where defaults.string(forKey: sharedKey + key) == id {
            defaults.removeObject(forKey: sharedKey + key)
            setMode("OFF", key)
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
        let tuned = packetTuning
        lock.unlock()

        guard let profileId else {
            setFailure("Choose a VPN profile before connecting.", generation: attempt)
            return
        }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self, let profile = self.readProfile(id: profileId) else {
                self?.setFailure("The selected VPN profile could not be read from Keychain.", generation: attempt)
                return
            }
            let isOpen = profile.openVPN == true
            let newHandle = isOpen ? openProxy(tuned ? 1 : 0) : profile.contents.withCString { goNuvioStartProfile($0) }
            guard newHandle != 0 else {
                let reason = Self.takeString(goNuvioStartFailure())
                let message = reason.isEmpty || reason == "unavailable"
                    ? "The VPN userspace tunnel could not start."
                    : "The VPN userspace tunnel could not start (\(reason))."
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
            if isOpen {
                guard let session = OpenSession(profile, handle: newHandle) else {
                    self.lock.unlock()
                    goNuvioStop(newHandle)
                    self.setFailure("OpenVPN could not start. Check the profile and credentials.", generation: attempt)
                    return
                }
                self.openSession = session
            }
            self.handle = newHandle
            self.updateRoute()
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
        openSession = nil
        let oldHandle = handle
        handle = 0
        port = 0
        proxyToken = nil
        lock.unlock()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
    }

    func applicationDidBecomeActive() {
        lock.lock()
        defer { lock.unlock() }
        playbackLifecycle.enterForeground()
        if mode(suffix) != "OFF" { connect() }
    }

    func applicationWillEnterForeground() {
        lock.lock()
        playbackLifecycle.enterForeground()
        lock.unlock()
    }

    func applicationDidEnterBackground() {
        lock.lock()
        let oldHandle = playbackLifecycle.enterBackground() ? suspendTunnelLocked() : 0
        lock.unlock()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
    }

    // A PiP lease covers AVKit's bounded handoff and its active playback, not
    // ordinary background work. A real tunnel failure still fails closed.
    func setPictureInPicturePlayback(_ owner: UUID, active: Bool) {
        lock.lock()
        let oldHandle = playbackLifecycle.setPictureInPicture(owner, active: active)
            ? suspendTunnelLocked() : 0
        lock.unlock()
        if oldHandle != 0 { goNuvioStop(oldHandle) }
    }

    // Caller holds the runtime lock. Preserve the requested protection flag
    // so subsequent protected requests cannot silently use the direct route.
    private func suspendTunnelLocked() -> Int64 {
        generation += 1
        openSession = nil
        let oldHandle = handle
        handle = 0
        port = 0
        proxyToken = nil
        lastProbePassed = false
        status = "disconnected"
        detail = protectionRequested ? "Reconnect to continue protected requests." : ""
        return oldHandle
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

    func runThroughputTest() -> String {
        lock.lock()
        guard handle != 0, lastProbePassed, status == "connected", !throughputRunning else {
            lock.unlock()
            return "VPN not connected or speed test already running"
        }
        let currentHandle = handle
        let attempt = generation
        throughputRunning = true
        lock.unlock()
        let report = Self.takeString(goThroughput(currentHandle))
        lock.lock()
        throughputRunning = false
        let sameSession = handle == currentHandle && generation == attempt && status == "connected"
        lock.unlock()
        return sameSession ? report : "VPN session changed; run the test again"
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
            let engine = self.openSession.map { openState($0.pointer) } ?? 1
            if result == "ok" && engine == 1 {
                self.status = "connected"
                self.detail = ""
                self.lastProbePassed = true
                self.lock.unlock()
                return
            }
            self.lastProbePassed = false
            if engine < 0 || count >= (self.openSession == nil ? 6 : 16) {
                self.status = "error"
                self.detail = engine == -2 ? "OpenVPN authentication failed." : "VPN did not pass the HTTPS tunnel check."
                self.openSession = nil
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
        if let session = openSession {
            let state = openState(session.pointer)
            if state < 0 {
                status = "error"
                detail = state == -2 ? "OpenVPN authentication failed." : "OpenVPN stopped. Reconnect to resume."
                lastProbePassed = false
                openSession = nil
                let old = handle
                handle = 0
                proxyToken = nil
                goNuvioStop(old)
            } else if lastProbePassed {
                status = state == 1 ? "connected" : "reconnecting"
            }
            return
        }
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
            let isOpen = profile.openVPN == true
            guard let config = profile.portableConfiguration else { return nil }
            rows.append(["id": id, "name": profile.name, "protocol": isOpen ? "OPENVPN" : "WIREGUARD", "configuration": config])
        }
        func policy(_ key: String) -> [String: Any] {
            let selected = defaults.string(forKey: sharedKey + key)
            return ["selected": selected as Any? ?? NSNull(), "scope": selected == nil ? "OFF" : mode(key)]
        }
        var value = policy("")
        value["profiles"] = rows
        value["version"] = 1
        value["profileOverrides"] = Dictionary(uniqueKeysWithValues: overrides.map { ($0, policy(".p" + $0)) })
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
            guard let kind = row["protocol"] as? String, let id = row["id"] as? String,
                  UUID(uuidString: id)?.uuidString.lowercased() == id, incoming[id] == nil,
                  let name = row["name"] as? String, !name.isEmpty, name.utf8.count <= 256,
                  let config = row["configuration"] as? String, !config.utf8.contains(0),
                  config.utf8.count <= 1_048_576 else { return false }
            if kind == "OPENVPN" {
                if previous.contains(id), let old = readProfile(id: id), old.openVPN == true,
                   old.name == name, old.portableConfiguration == config {
                    incoming[id] = old
                } else {
                    guard let restored = StoredWireGuardProfile.restoredOpenVPN(name: name, configuration: config)
                        else { return false }
                    incoming[id] = restored
                }
            } else {
                guard kind == "WIREGUARD", config.withCString({ goNuvioValidateProfile($0) }) == 1 else { return false }
                incoming[id] = StoredWireGuardProfile(name: name, contents: config)
            }
        }
        guard let users = payload["profileOverrides"] as? [String: [String: Any]],
              users.count <= 32 else { return false }
        var policies = ["": payload]
        for (id, policy) in users {
            guard let number = Int(id), number > 0, String(number) == id else { return false }
            policies[".p" + id] = policy
        }
        for policy in policies.values {
            guard let scope = policy["scope"] as? String, ["OFF","HTTP_ONLY","HTTP_HTTPS"].contains(scope) else { return false }
            if let id = policy["selected"] as? String {
                guard incoming[id] != nil else { return false }
            } else if scope != "OFF" { return false }
        }
        let previousMode = mode(suffix)
        let wasPersonal = !suffix.isEmpty
        let current = users[String(user)] ?? payload
        let selected = current["selected"] as? String
        let changesTarget = selected != active || active.map { incoming[$0] != readProfile(id: $0) } == true
        if protectionRequested && (changesTarget || current["scope"] as? String != mode(suffix) ||
            (users[String(user)] != nil) != wasPersonal) { return false }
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
        for id in Set(overrides).symmetricDifference(Set(users.keys)) {
            let key = ".p" + id
            defaults.removeObject(forKey: "vpn.lan" + key)
            defaults.removeObject(forKey: "nuvio.wireguard.protection-requested" + key)
        }
        overrides = users.keys.sorted()
        for (key, policy) in policies {
            defaults.set(policy["selected"] as? String, forKey: sharedKey + key)
            setMode(policy["scope"] as? String ?? "OFF", key)
        }
        published = true
        for key in oldKeys where !mapping.values.contains(key) { deleteItem(key) }
        if !protectionRequested && mode(suffix) != "OFF" && (changesTarget || previousMode != mode(suffix)) {
            protectionRequested = true
            if foreground { connect() }
        }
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
    func openVpnAuth(contents: String) -> Int32 {
        guard !contents.utf8.contains(0), contents.utf8.count <= 1_048_576 else { return 0 }
        return contents.withCString { openEvaluate($0) }
    }
    func importProfile(name: String, contents: String, username: String, password: String) -> Bool {
        IosWireGuardRuntime.shared.importProfile(name: name, contents: contents, username: username, password: password)
    }
    func selectProfile(id: String) { IosWireGuardRuntime.shared.selectProfile(id: id) }
    func removeProfile(id: String) { IosWireGuardRuntime.shared.removeProfile(id: id) }
    func connect() { IosWireGuardRuntime.shared.connect() }
    func disconnect() { IosWireGuardRuntime.shared.disconnect() }
    func forgetUser(id: Int32) { IosWireGuardRuntime.shared.forgetUser(Int(id)) }
    func switchUser(id: Int32) { IosWireGuardRuntime.shared.switchUser(Int(id)) }
    func configure(option: String, enabled: Bool) { IosWireGuardRuntime.shared.configure(option, enabled) }
    func editLogin(id: String, username: String, password: String) -> Bool {
        IosWireGuardRuntime.shared.editLogin(id, username, password)
    }
    func unpackBundle(path: String) -> String? {
        guard let data = try? Data(contentsOf: URL(fileURLWithPath: path)), data.count <= 1_048_576 else { return nil }
        return data.withUnsafeBytes { (bytes: UnsafeRawBufferPointer) -> String? in
            guard let base = bytes.baseAddress, let result = readBundle(base, Int32(bytes.count)) else { return nil }
            defer { free(result) }
            return String(cString: result)
        }
    }
    func verificationSettingsJson() -> String { IosWireGuardRuntime.shared.verificationSettingsJson() }
    func saveVerificationSettings(ipEchoUrl: String, expectedIp: String, syntheticOrigin: String,
                                  playlistUrl: String, guideUrl: String, playerUrl: String, directComparison: Bool) {
        IosWireGuardRuntime.shared.saveVerificationSettings(ipEchoUrl: ipEchoUrl, expectedIp: expectedIp,
            syntheticOrigin: syntheticOrigin, playlistUrl: playlistUrl, guideUrl: guideUrl,
            playerUrl: playerUrl, directComparison: directComparison)
    }
    func checkEgress(url: String) -> String { IosWireGuardRuntime.shared.checkEgress(url: url) }
    func setPacketTuning(enabled: Bool) { IosWireGuardRuntime.shared.setPacketTuning(enabled: enabled) }
    func runThroughputTest() -> String { IosWireGuardRuntime.shared.runThroughputTest() }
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
