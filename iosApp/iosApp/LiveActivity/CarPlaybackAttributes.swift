import ActivityKit
import Foundation

/// What the Lock Screen and Dynamic Island show while something plays on the car screen.
/// Compiled into both the app and the Live Activity extension.
@available(iOS 16.2, *)
struct CarPlaybackAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var title: String
        /// "channel", "cast" or "video".
        var kind: String
        var isPlaying: Bool
    }
}
