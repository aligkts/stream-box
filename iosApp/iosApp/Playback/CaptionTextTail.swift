import Foundation

/// Keep the latest speech within the renderer's measured two-line area.
enum CaptionTextTail {
    static func fit(_ text: String, fits: (String) -> Bool) -> String {
        var candidate = text
        while !candidate.isEmpty && !fits(candidate) {
            if let space = candidate.firstIndex(of: " ") { candidate = String(candidate[candidate.index(after: space)...]) }
            else { candidate.removeFirst() }
        }
        return candidate
    }
}
