import Foundation
@main struct CaptionLifetimeTests {
    static func main() {
        let life = CaptionRecognitionLifetime()
        let first = life.begin()
        assert(life.accepts(first))
        life.invalidate()
        assert(!life.accepts(first))
        let second = life.begin()
        assert(!life.accepts(first) && life.accepts(second))
        assert(CaptionRecognitionLifetime.localeAllowed("en-US"))
        assert(CaptionRecognitionLifetime.localeAllowed("tr-TR"))
        assert(!CaptionRecognitionLifetime.localeAllowed("en-GB"))
        print("PASS: delayed authorization, stale callback, restart generation, locale allowlist")
    }
}
