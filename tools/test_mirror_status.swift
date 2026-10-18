import Foundation
@main struct MirrorStatusChecks {
    static func main() {
        precondition(MirrorStatus.derive(carConnected: false, running: false, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .unavailable)
        precondition(MirrorStatus.derive(carConnected: true, running: false, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .idle)
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: true) == .waiting)
        // connectedWithoutVideoIsNoPicture
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: false, carOutputAllowed: true) == .noPicture)
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: true, carOutputAllowed: true) == .mirroring)
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: true, carOutputAllowed: false) == .blocked)
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: true, receivedVideo: true, carOutputAllowed: true) == .paused)
        precondition(MirrorStatus.derive(carConnected: true, running: false, failed: true, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .failed)
        // Raw values are the strings sent to Kotlin.
        precondition(MirrorStatus.noPicture.rawValue == "noPicture" && MirrorStatus.unavailable.rawValue == "unavailable")
        // Session mapping: an authenticated broadcast without a frame reads waiting during the
        // 5 s grace (never mirroring over a blank car layer), noPicture after it.
        func session(hasVideo: Bool, overdue: Bool, allowed: Bool = true) -> MirrorStatus {
            MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false,
                                hasVideo: hasVideo, pictureOverdue: overdue, carOutputAllowed: allowed)
        }
        precondition(session(hasVideo: false, overdue: false) == .waiting, "grace must not read mirroring")
        precondition(session(hasVideo: false, overdue: false, allowed: false) == .waiting)
        precondition(session(hasVideo: false, overdue: true) == .noPicture)
        precondition(session(hasVideo: true, overdue: false) == .mirroring)
        precondition(session(hasVideo: true, overdue: true, allowed: false) == .blocked)
        precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: false, paused: false,
                                         hasVideo: false, pictureOverdue: false, carOutputAllowed: true) == .waiting)
        print("PASS: 15 mirror status derivations, including the no-picture grace")
    }
}
