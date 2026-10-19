/// What the screen-mirroring feature is doing, without any captured content. Raw values are
/// the strings reported to shared Kotlin code.
enum MirrorStatus: String {
    case unavailable, idle, waiting, noPicture, mirroring, blocked, paused, failed

    /// Precedence: failed → unavailable (no car) → idle (not running) → paused → waiting
    /// (no authenticated broadcast) → noPicture → blocked → mirroring.
    static func derive(carConnected: Bool, running: Bool, failed: Bool, hasClient: Bool,
                       paused: Bool, receivedVideo: Bool, carOutputAllowed: Bool) -> MirrorStatus {
        if failed { return .failed }
        if !carConnected { return .unavailable }
        if !running { return .idle }
        if paused { return .paused }
        if !hasClient { return .waiting }
        if !receivedVideo { return .noPicture }
        if !carOutputAllowed { return .blocked }
        return .mirroring
    }

    /// Session mapping of the picture timing: an authenticated broadcast without a decoded frame
    /// reads `waiting` until `pictureOverdue` (5 s), then `noPicture`.
    static func derive(carConnected: Bool, running: Bool, failed: Bool, hasClient: Bool, paused: Bool,
                       hasVideo: Bool, pictureOverdue: Bool, carOutputAllowed: Bool) -> MirrorStatus {
        derive(carConnected: carConnected, running: running, failed: failed,
               hasClient: hasClient && (hasVideo || pictureOverdue), paused: paused,
               receivedVideo: hasVideo, carOutputAllowed: carOutputAllowed)
    }

    /// Ordinary playback takes the car (and stops mirroring to it) only on an idle → non-idle
    /// transition of the playback state. `previous` is nil for the first snapshot, which the
    /// shared StateFlow replays on subscription; it is a baseline, not a fresh start.
    static func ordinaryPlaybackTookCar(previous: String?, current: String) -> Bool {
        previous == "idle" && current != "idle"
    }
}
