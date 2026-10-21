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
                                  "allPassed": checks.count == 6 && checks.values.allSatisfy { $0 }]
        let documents = FileManager.default.urls(for:.documentDirectory,in:.userDomainMask)[0]
        if let data = try? JSONSerialization.data(withJSONObject: result, options:[.prettyPrinted,.sortedKeys]) {
            try? data.write(to: documents.appendingPathComponent("results.json"),options:.atomic)
        }
    }
}
