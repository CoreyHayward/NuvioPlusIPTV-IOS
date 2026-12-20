import SwiftUI
import ComposeApp
import os

final class ProcessMemory: NSObject, AppHeadroomProvider {
    static let shared = ProcessMemory()
    private var timer: Timer?
    private let smallDevice = AppMemoryBridge.shared.smallDevice
    private var nextTrim: TimeInterval = 0
    private static let historyQueue = DispatchQueue(label: "Nuvio.memoryHistory", qos: .utility)
    private var low = false
    private var playing = false
    private var warningUntil: TimeInterval = 0
    private var nextLog: TimeInterval = 0

    func start() {
        guard timer == nil else { return }
        AppHeadroomBridge.shared.install(provider: self)
        NotificationCenter.default.addObserver(self, selector: #selector(memoryWarning(_:)),
                                               name: UIApplication.didReceiveMemoryWarningNotification, object: nil)
        sample()
        if timer == nil { schedule(interval: 2) }
    }

    private func schedule(interval: TimeInterval) {
        guard timer?.timeInterval != interval else { return }
        timer?.invalidate()
        let timer = Timer(timeInterval: interval, repeats: true) { _ in ProcessMemory.shared.sample() }
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    @objc private func memoryWarning(_ notification: Notification) {
        warningUntil = ProcessInfo.processInfo.systemUptime + 30
        if smallDevice { schedule(interval: 0.5) }
        low = true
        record("warning")
        AppMemoryBridge.shared.warning()
    }

    private func sample() {
        let now = ProcessInfo.processInfo.systemUptime
        // Hysteresis avoids repeatedly evicting caches near the threshold.
        let available = availableBytes()
        let constrained = now < warningUntil || available < (low ? 768 : 512) * 1024 * 1024
        let active = AppMemoryBridge.shared.sample(low: constrained)
        if smallDevice {
            schedule(interval: constrained || active ? 0.5 : 2)
            if constrained && now >= nextTrim {
                AppMemoryBridge.shared.trimForPressure(critical: available < 256 * 1024 * 1024)
                nextTrim = now + 5
            }
        }
        if now >= nextLog || low != constrained || playing != active {
            record(active ? "playback" : "browse")
            nextLog = now + (active || constrained ? 4 : 15)
        }
        low = constrained
        playing = active
    }

    // No URLs, account information, titles or subtitle text in diagnostics.
    func record(_ event: String) {
        #if !DEBUG
        guard smallDevice else { return }
        #endif
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let capacity = Int(count)
        let result = withUnsafeMutablePointer(to: &info) { pointer in
            pointer.withMemoryRebound(to: integer_t.self, capacity: capacity) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        let used = result == KERN_SUCCESS ? Int64(info.phys_footprint / 1048576) : -1
        let heap = AppMemoryBridge.shared.lastHeapBytes()
        let line = "NuvioMemory \(event) footprintMiB=\(used) availableMiB=\(availableBytes() / 1048576) lastKotlinHeapBytes=\(heap)"
        #if DEBUG
        os_log("%{public}@", log: .default, type: .default, line)
        #endif
        guard smallDevice else { return }
        let entry = "\(Int(Date().timeIntervalSince1970)) \(line)"
        Self.historyQueue.async {
            let defaults = UserDefaults.standard
            let key = "NuvioMemoryHistory"
            var history = defaults.stringArray(forKey: key) ?? []
            history.append(entry)
            defaults.set(Array(history.suffix(48)), forKey: key)
        }
    }

    func trimAfterTabChange() {
        guard smallDevice && low else { return }
        AppMemoryBridge.shared.trimForPressure(critical: false)
    }

    func availableBytes() -> Int64 {
        Int64(clamping: os_proc_available_memory())
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(OrientationLockAppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase

    init() {
        IosWireGuardBridgeFactory.shared.registerCreator(value: NuvioIosWireGuardBridgeCreator())
        ProcessMemory.shared.start()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .preferredColorScheme(.dark)
                .onAppear { IosWireGuardRuntime.shared.applicationDidBecomeActive() }
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
                        IosWireGuardRuntime.shared.applicationDidBecomeActive()
                    } else if phase == .background {
                        IosWireGuardRuntime.shared.applicationDidEnterBackground()
                    }
                }
                .onOpenURL { url in
                    AppUrlBridgeKt.handleAppUrl(url: url.absoluteString)
                }
        }
    }
}
