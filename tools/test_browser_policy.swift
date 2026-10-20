import Foundation

@main struct BrowserPolicyTests {
    static func main() {
        precondition(BrowserPage.url("example.test/path?q=1")?.absoluteString == "https://example.test/path?q=1")
        for text in ["file:///tmp/a", "javascript:alert(1)", "https://a:b@example.test", "https://example.test/\nsecret", "//example.test", "https://", String(repeating: "a", count: 4097)] {
            precondition(BrowserPage.url(text) == nil, "unsafe URL accepted")
        }
        let values = ["https://example.test/video", "https://example.test/video", "blob:https://example.test/a", "file:///tmp/a"]
        let candidates = BrowserPage.candidates(values)
        precondition(candidates.count == 1)
        precondition(!String(describing: candidates[0]).contains("example.test"))
        precondition(BrowserPage.candidates((0..<100).map { "https://example.test/\($0)" }).count == 16)
        let life = BrowserLifetime()
        let first = life.token
        precondition(life.accepts(first))
        life.invalidate()
        precondition(!life.accepts(first))
        precondition(life.beginHandoff(life.token))
        precondition(life.handoffInProgress)
        life.invalidate() // navigation or content process termination cancels pending handoff
        precondition(!life.handoffInProgress)
        precondition(life.beginHandoff(life.token))
        let second = life.token
        life.close()
        precondition(!life.handoffInProgress)
        precondition(!life.accepts(second))
        print("browser policy: 8 groups passed")
    }
}
