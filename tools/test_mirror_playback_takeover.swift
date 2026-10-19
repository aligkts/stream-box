import Foundation
@main struct MirrorPlaybackTakeoverChecks {
    static func main() {
        let takes = MirrorStatus.ordinaryPlaybackTookCar(previous:current:)
        // The first snapshot (StateFlow replay) is only a baseline, never a fresh start.
        precondition(!takes(nil, "idle"))
        precondition(!takes(nil, "playing"), "a replayed non-idle state must not stop mirroring")
        // Only an idle -> non-idle transition is ordinary playback taking the car.
        precondition(takes("idle", "loading"))
        precondition(takes("idle", "playing"))
        precondition(!takes("idle", "idle"))
        // Further snapshots of the same playback (position, queue, render revision) do not repeat it.
        precondition(!takes("loading", "playing"))
        precondition(!takes("playing", "playing"))
        precondition(!takes("paused", "playing"))
        precondition(!takes("playing", "idle"))
        print("PASS: 9 playback takeover transitions")
    }
}
