// Standalone integration verification: real native/VLC engines, controlled HTTP delivery stall.
import UIKit
import Shared
import AVFoundation

@main
final class NetworkProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var player: StreamPlayer!
    private var timer: Timer?
    private let label = UILabel()
    private var phase = "native"
    private var since = ProcessInfo.processInfo.systemUptime
    private var origin: Int64 = 0
    private var base = ""
    private var runID = ""
    private var rows: [[String: Any]] = []
    private var released = false
    private var controlPending = false
    private var now: Double { ProcessInfo.processInfo.systemUptime }
    private var docs: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let args = ProcessInfo.processInfo.arguments
        guard args.count == 3, let url = URL(string: args[1]), url.host == "127.0.0.1", url.scheme == "http" else { return false }
        base = args[1]; runID = args[2]
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        VLCProbeBackend.install()
        let controller = UIViewController(); controller.view.backgroundColor = .black
        label.frame = CGRect(x: 20, y: 150, width: 350, height: 180)
        label.textColor = .white; label.numberOfLines = 0; controller.view.addSubview(label)
        window = UIWindow(frame: UIScreen.main.bounds); window?.rootViewController = controller; window?.makeKeyAndVisible()
        player = StreamPlayerFactory().create()
        player.setMuted(muted: true)
        player.setMedia(url: base + "/owned.m3u8", userAgent: nil)
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }
        return true
    }
    private func transition(_ name: String) {
        phase = name; since = now; origin = player.positionMillis()
        saveProgress()
    }
    private func saveProgress() {
        let value: [String: Any] = ["phase": phase, "elapsed": now - since, "results": rows, "state": String(describing: player.state.value), "position": player.positionMillis()]
        if let data = try? JSONSerialization.data(withJSONObject: value, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("progress.json"), options: .atomic)
        }
    }
    private func control(_ action: String, next: @escaping () -> Void) {
        controlPending = true
        URLSession.shared.dataTask(with: URL(string: base + "/control/" + action)!) { _, response, error in
            DispatchQueue.main.async {
                self.controlPending = false
                guard error == nil, (response as? HTTPURLResponse)?.statusCode == 204 else { self.finish("fault control failed"); return }
                next()
            }
        }.resume()
    }
    private func tick() {
        let elapsed = now - since
        saveProgress()
        label.text = "Real native/VLC network probe\n\(phase): \(Int(elapsed)) seconds"
        if controlPending { if elapsed > 12 { finish("fault control deadline") }; return }
        let state = player.state.value
        switch phase {
        case "native":
            if state is PlaybackStatePlaying, player.positionMillis() > 1500 {
                guard !player.usingCompatibilityEngine else { finish("initial engine is not native"); return }
                rows.append(["case": "nativePlayback", "positionMillis": player.positionMillis()])
                transition("compatibility")
                guard player.useCompatibilityEngine() else { finish("VLC unavailable"); return }
            } else if elapsed > 45 { finish("native readiness deadline; state=\(String(describing: state)), position=\(player.positionMillis())") }
        case "compatibility":
            if player.usingCompatibilityEngine, state is PlaybackStatePlaying, player.positionMillis() > 1500 {
                guard player.isMuted() else { finish("mute lost switching to VLC"); return }
                rows.append(["case": "nativeToVlc", "positionMillis": player.positionMillis(), "muteIntentRetained": true])
                control("drop") { self.transition("networkStall") }
            } else if elapsed > 45 { finish("VLC readiness deadline") }
        case "networkStall":
            if state is PlaybackStateError {
                rows.append(["case": "networkStallError", "secondsAfterDrop": elapsed])
                control("restore") { self.player.retry(); self.transition("nativeRetry") }
            } else if elapsed > 38 { finish("stalled HTTP delivery never reached Error") }
        case "nativeRetry":
            if !player.usingCompatibilityEngine, state is PlaybackStatePlaying, player.positionMillis() > 1500 {
                guard player.isMuted() else { finish("mute lost on native retry"); return }
                rows.append(["case": "restoreAndNativeRetry", "positionMillis": player.positionMillis(), "muteIntentRetained": true])
                player.pause(); transition("pausedSwitch")
                guard player.useCompatibilityEngine() else { finish("second VLC selection refused"); return }
            } else if elapsed > 45 { finish("native retry failed after delivery restored") }
        case "pausedSwitch":
            if elapsed > 3, player.usingCompatibilityEngine {
                guard state is PlaybackStatePaused, player.isMuted() else { finish("pause/mute lost during engine switch"); return }
                rows.append(["case": "pausedNativeToVlc", "paused": true, "muteIntentRetained": true])
                player.useNativeEngine(); transition("pausedNativeReturn")
            } else if elapsed > 10 { finish("paused VLC switch deadline") }
        case "pausedNativeReturn":
            if elapsed > 3, !player.usingCompatibilityEngine {
                guard state is PlaybackStatePaused, player.isMuted() else { finish("pause/mute lost returning native"); return }
                rows.append(["case": "pausedVlcToNative", "paused": true, "muteIntentRetained": true])
                transition("release"); player.releaseWhenStopped { self.released = true }
            } else if elapsed > 10 { finish("paused native return deadline") }
        case "release":
            if released { rows.append(["case": "release", "acknowledged": true]); finish() }
            else if elapsed > 8 { finish("release deadline") }
        default: break
        }
    }
    private func finish(_ failure: String? = nil) {
        timer?.invalidate(); timer = nil
        var result: [String: Any] = ["runID": runID, "scope": "simulator real StreamPlayerFactory/native/VLC; HTTP delivery stall, not device radio loss", "results": rows, "allPassed": failure == nil && rows.count == 7]
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("results.json"), options: .atomic)
        }
        label.text = failure ?? "Network stall, recovery and engine switching passed"
    }
}
