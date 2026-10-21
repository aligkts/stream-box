import Foundation

/// Main-thread identity for asynchronous authorization and recognition callbacks.
final class CaptionRecognitionLifetime {
    private var generation: UInt64 = 0
    private var active = false
    func begin() -> UInt64 { generation &+= 1; active = true; return generation }
    func invalidate() { generation &+= 1; active = false }
    func accepts(_ value: UInt64) -> Bool { active && generation == value }
    static func localeAllowed(_ value: String) -> Bool { value == "en-US" || value == "tr-TR" }
}
