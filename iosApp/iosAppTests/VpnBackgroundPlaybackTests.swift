import Foundation
import XCTest
import ComposeApp
@testable import Nuvio

final class VpnBackgroundPlaybackTests: XCTestCase {
    func testOrdinaryBackgroundStopsTunnel() {
        var state = VpnBackgroundPlaybackState()
        state.enterForeground()
        XCTAssertTrue(state.enterBackground())
        XCTAssertFalse(state.foreground)
    }

    func testAutomaticPiPHandoffKeepsTunnelThenFailureStopsIt() {
        var state = VpnBackgroundPlaybackState()
        let player = UUID()
        state.enterForeground()
        XCTAssertFalse(state.setPictureInPicture(player, active: true))
        XCTAssertFalse(state.enterBackground())
        XCTAssertTrue(state.setPictureInPicture(player, active: false))
        XCTAssertFalse(state.setPictureInPicture(player, active: false))
    }

    func testPiPContinuesOnBackgroundAndStopsWhenClosed() {
        var state = VpnBackgroundPlaybackState()
        let player = UUID()
        state.enterForeground()
        XCTAssertFalse(state.setPictureInPicture(player, active: true))
        XCTAssertFalse(state.enterBackground())
        // AVKit didStart may follow the provisional handoff registration.
        XCTAssertFalse(state.setPictureInPicture(player, active: true))
        XCTAssertFalse(state.enterBackground())
        XCTAssertTrue(state.setPictureInPicture(player, active: false))
    }

    func testReturningToForegroundDoesNotStopTunnel() {
        var state = VpnBackgroundPlaybackState()
        let player = UUID()
        state.enterForeground()
        _ = state.setPictureInPicture(player, active: true)
        XCTAssertFalse(state.enterBackground())
        state.enterForeground()
        XCTAssertFalse(state.setPictureInPicture(player, active: false))
        XCTAssertTrue(state.enterBackground())
    }

    func testDifferentPlayerCannotReleaseActivePiPLease() {
        var state = VpnBackgroundPlaybackState()
        let player = UUID()
        state.enterForeground()
        _ = state.setPictureInPicture(player, active: true)
        XCTAssertFalse(state.enterBackground())
        XCTAssertFalse(state.setPictureInPicture(UUID(), active: false))
        XCTAssertTrue(state.setPictureInPicture(player, active: false))
    }

    func testLastPiPLeaseEndsBackgroundLifetime() {
        var state = VpnBackgroundPlaybackState()
        let first = UUID()
        let second = UUID()
        state.enterForeground()
        _ = state.setPictureInPicture(first, active: true)
        _ = state.setPictureInPicture(second, active: true)
        XCTAssertFalse(state.enterBackground())
        XCTAssertFalse(state.setPictureInPicture(first, active: false))
        XCTAssertTrue(state.setPictureInPicture(second, active: false))
    }
}


@MainActor
final class HostedPlayerNavigationTests: XCTestCase {
    func testPlayerHostRemainsAcrossTabNavigationAndClosesExplicitly() {
        let coordinator = AppNavigationCoordinator()
        coordinator.updateAppReady(true)
        coordinator.push(PlayerRoute(launchId: 987654321, title: "Test"), from: coordinator.homeCoordinator, launchSingleTop: false)
        defer { coordinator.closeHostedPlayer() }
        let initial = coordinator.hostedPlayer?.wrapper.id
        XCTAssertNotNil(initial)
        XCTAssertTrue(coordinator.homeCoordinator.path.isEmpty)

        coordinator.selectTab(.library)
        coordinator.push(SettingsPageRoute(pageName: "Account", title: "Account"), from: coordinator.libraryCoordinator, launchSingleTop: false)
        XCTAssertEqual(coordinator.hostedPlayer?.wrapper.id, initial)
        XCTAssertEqual(coordinator.libraryCoordinator.path.count, 1)
        coordinator.closeHostedPlayer(expectedID: initial)
        XCTAssertNil(coordinator.hostedPlayer)
        XCTAssertEqual(coordinator.libraryCoordinator.path.count, 1)
    }

    func testReplacingStreamRouteRetiresOnlyThatRouteAndNewPlayerReplacesOldHost() {
        let coordinator = AppNavigationCoordinator()
        coordinator.updateAppReady(true)
        coordinator.homeCoordinator.push(SettingsPageRoute(pageName: "Account", title: "Account"), launchSingleTop: false)
        coordinator.homeCoordinator.push(StreamRoute(launchId: 987654321, title: "Test"), launchSingleTop: false)
        coordinator.replace(PlayerRoute(launchId: 987654322, title: "Test"), in: coordinator.homeCoordinator)
        defer { coordinator.closeHostedPlayer() }
        let initial = coordinator.hostedPlayer?.wrapper.id
        XCTAssertNotNil(initial)
        XCTAssertEqual(coordinator.homeCoordinator.path.count, 1)

        coordinator.push(PlayerRoute(launchId: 987654323, title: "Next"), from: coordinator.homeCoordinator, launchSingleTop: false)
        XCTAssertNotEqual(coordinator.hostedPlayer?.wrapper.id, initial)
        coordinator.closeHostedPlayer(expectedID: initial)
        XCTAssertNotNil(coordinator.hostedPlayer, "An old player callback must not close the new player.")
        coordinator.updateAppReady(false)
        XCTAssertNil(coordinator.hostedPlayer)
    }
}
