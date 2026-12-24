import Combine
import UIKit
import ComposeApp

let manualPictureInPictureClosedNotification = Notification.Name("NuvioManualPictureInPictureClosed")

@MainActor
final class SystemUI: ObservableObject {
    static let shared = SystemUI()

    private init() {}

    private(set) weak var activePlayer: UIViewController?
    @Published private(set) var isPlayerImmersive = false
    @Published private(set) var isPlayerMinimized = false
    private(set) var hasHostedPlayer = false

    func setHostedPlayer(_ hosted: Bool) {
        hasHostedPlayer = hosted
        if !hosted {
            if let player = activePlayer { playerDidBecomeHidden(player) }
            setMinimized(false)
        }
    }

    func setMinimized(_ minimized: Bool) {
        guard isPlayerMinimized != minimized else { return }
        isPlayerMinimized = minimized
        PlayerPlatformEffects_iosKt.setIosManualPictureInPicture(active: minimized)
        isPlayerImmersive = !minimized && activePlayer != nil
        if minimized { pictureInPictureMessage = nil }
        refresh()
    }

    func minimizePlayer(_ player: UIViewController) -> Bool {
        guard hasHostedPlayer, activePlayer === player else { return false }
        setMinimized(true)
        return true
    }

    func restoreMinimizedPlayer(_ player: UIViewController) -> Bool {
        guard hasHostedPlayer, activePlayer === player, isPlayerMinimized else { return false }
        setMinimized(false)
        return true
    }

    func closeMinimizedPlayer(_ player: UIViewController) {
        guard hasHostedPlayer, activePlayer === player, isPlayerMinimized else { return }
        NotificationCenter.default.post(name: manualPictureInPictureClosedNotification, object: player)
    }
    @Published private(set) var pictureInPictureMessage: String?
    private var localizedPictureInPictureMessage: String?

    func playerDidBecomeVisible(_ player: UIViewController) {
        guard activePlayer !== player else { return }
        activePlayer = player
        localizedPictureInPictureMessage = LocalizedUiTextKt.localizedPlayerPictureInPicture()
        pictureInPictureMessage = nil
        isPlayerImmersive = !isPlayerMinimized
        refresh()
    }

    func playerDidBecomeHidden(_ player: UIViewController) {
        guard activePlayer === player || activePlayer == nil else { return }
        activePlayer = nil
        localizedPictureInPictureMessage = nil
        isPlayerImmersive = false
        pictureInPictureMessage = nil
        setMinimized(false)
        refresh()
    }

    func setPictureInPicturePlaceholder(_ player: UIViewController, visible: Bool) {
        guard activePlayer === player else { return }
        pictureInPictureMessage = visible && !isPlayerMinimized ? localizedPictureInPictureMessage : nil
    }

    private func refresh() {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for window in windowScene.windows {
                guard let root = window.rootViewController else { continue }
                markNeedsUpdate(root)
            }
        }
    }

    private func markNeedsUpdate(_ controller: UIViewController) {
        controller.setNeedsUpdateOfHomeIndicatorAutoHidden()
        controller.setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
        controller.setNeedsStatusBarAppearanceUpdate()

        for child in controller.children {
            markNeedsUpdate(child)
        }
        if let presented = controller.presentedViewController {
            markNeedsUpdate(presented)
        }
    }
}
