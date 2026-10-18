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
}
