import SwiftUI
import ComposeApp

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(OrientationLockAppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase

    init() {
        IosWireGuardBridgeFactory.shared.registerCreator(creator: NuvioIosWireGuardBridgeCreator())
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
