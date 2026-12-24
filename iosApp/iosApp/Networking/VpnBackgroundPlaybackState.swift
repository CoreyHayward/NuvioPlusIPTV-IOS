import Foundation

/// Runtime lock owns all mutations. A lease is scoped to a single PiP controller.
struct VpnBackgroundPlaybackState {
    private(set) var foreground = false
    private var pictureInPictureOwners = Set<UUID>()

    mutating func enterForeground() {
        foreground = true
    }

    /// Whether the app should shut down its in-process tunnel.
    mutating func enterBackground() -> Bool {
        foreground = false
        return pictureInPictureOwners.isEmpty
    }

    /// A duplicate release, or a release by a different player, cannot tear down
    /// another player's tunnel or restart an already-disconnected session.
    mutating func setPictureInPicture(_ owner: UUID, active: Bool) -> Bool {
        if active {
            pictureInPictureOwners.insert(owner)
            return false
        }
        return pictureInPictureOwners.remove(owner) != nil
            && !foreground && pictureInPictureOwners.isEmpty
    }
}
