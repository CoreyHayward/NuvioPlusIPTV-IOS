import Foundation
import XCTest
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
