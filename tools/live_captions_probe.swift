import UIKit
import AVFoundation

@main @MainActor final class LiveCaptionsProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var player: AVPlayer?
    private var tap: CaptionAudioTap?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey:Any]?) -> Bool {
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = UIViewController(); window.makeKeyAndVisible(); self.window = window
        Task { await run() }; return true
    }
    private func run() async {
        var checks: [String:Bool] = [:]
        let phrase = "Older captions must leave room while the speaker keeps talking and the newest spoken words arrive"
        let font = UIFont.systemFont(ofSize: 26, weight: .semibold)
        var fitsEveryWidth = true, preservesEnd = true
        for width in [150.0, 220.0, 700.0] {
            let fits: (String) -> Bool = { value in
                let bounds = (value as NSString).boundingRect(with: CGSize(width: width, height: .greatestFiniteMagnitude),
                    options: [.usesLineFragmentOrigin, .usesFontLeading], attributes: [.font: font], context: nil)
                return ceil(bounds.height) <= ceil(font.lineHeight * 2)
            }
            let visible = CaptionTextTail.fit(phrase, fits: fits)
            fitsEveryWidth = fitsEveryWidth && fits(visible)
            preservesEnd = preservesEnd && visible.hasSuffix("words arrive") && phrase.hasSuffix(visible)
        }
        checks["caption_tail_fits_two_lines"] = fitsEveryWidth
        checks["caption_tail_keeps_newest_words"] = preservesEnd
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback)
            try AVAudioSession.sharedInstance().setActive(true)
            let item = AVPlayerItem(url: Bundle.main.url(forResource: "spoken-video", withExtension: "mov")!)
            let tap = CaptionAudioTap(); self.tap = tap
            try tap.attach(to: item)
            let ownedMix = item.audioMix
            let player = AVPlayer(playerItem: item); self.player = player
            player.play()
            var buffers = 0, samples = 0
            var energy: Double = 0
            for _ in 0..<80 {
                try await Task.sleep(nanoseconds: 100_000_000)
                while let buffer = tap.pop() {
                    buffers += 1; samples += Int(buffer.frameLength)
                    if let floats = buffer.floatChannelData {
                        for index in 0..<Int(buffer.frameLength) { energy += abs(Double(floats[0][index])) }
                    }
                }
            }
            checks["pcm_received"] = buffers > 0 && samples > 0
            checks["nonzero_audio"] = energy > 0.01
            checks["playback_advances"] = player.currentTime().seconds > 3
            tap.stop()
            checks["owned_mix_detached"] = item.audioMix == nil && ownedMix != nil
            checks["stopped_queue_empty"] = tap.pop() == nil
            let other = AVMutableAudioMix(); item.audioMix = other
            tap.stop()
            checks["unrelated_mix_preserved"] = item.audioMix != nil
            player.pause(); player.replaceCurrentItem(with: nil)
            self.tap = nil; self.player = nil
        } catch { checks["capture_setup"] = false }
        let result: [String:Any] = ["runID":CommandLine.arguments.dropFirst().first ?? "", "checks": checks,
                                  "allPassed": checks.count == 8 && checks.values.allSatisfy { $0 }]
        let documents = FileManager.default.urls(for:.documentDirectory,in:.userDomainMask)[0]
        if let data = try? JSONSerialization.data(withJSONObject: result, options:[.prettyPrinted,.sortedKeys]) {
            try? data.write(to: documents.appendingPathComponent("results.json"),options:.atomic)
        }
    }
}
