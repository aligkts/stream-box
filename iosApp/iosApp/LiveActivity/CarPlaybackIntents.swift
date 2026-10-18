import AppIntents
import Foundation

/// What a Live Activity button asks the app to do.
enum LiveActivityCommand {
    /// The state the user asked for, not a toggle: a tap while buffering (shown as playing) pauses.
    case setPlaying(Bool)
    case stop
}

/// Where Live Activity buttons land. The app installs the handler at launch; the extension leaves it nil,
/// because the system runs a `LiveActivityIntent` in the app's process.
/// Compiled into both the app and the Live Activity extension.
enum LiveActivityControl {
    static var handler: ((LiveActivityCommand) -> Void)?
}

@available(iOS 17.0, *)
struct PlayPauseIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Play or pause"

    /// Whether the card showed "playing" when tapped; the intent asks for the opposite.
    @Parameter(title: "Shown playing", default: false)
    var shownPlaying: Bool

    init() {}

    init(shownPlaying: Bool) {
        self.shownPlaying = shownPlaying
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        LiveActivityControl.handler?(.setPlaying(!shownPlaying))
        return .result()
    }
}

@available(iOS 17.0, *)
struct StopPlaybackIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Stop"

    init() {}

    @MainActor
    func perform() async throws -> some IntentResult {
        LiveActivityControl.handler?(.stop)
        return .result()
    }
}
