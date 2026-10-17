// Simulator integration probe using the real Debug adapter and Kotlin relay/watchdog.
import UIKit
import Shared

@main
final class TimeoutProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private let canvas = UIView()
    private let label = UILabel()
    private var relay: IosCompatibilityPlayer?
    private var timer: Timer?
    private var phase = "startupTimeout"
    private var since = ProcessInfo.processInfo.systemUptime
    private var released = false
    private var rows: [[String: Any]] = []
    private var base = ""
    private var runID = ""
    private var now: Double { ProcessInfo.processInfo.systemUptime }
    private var docs: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let args = ProcessInfo.processInfo.arguments
        guard args.count == 3, let url = URL(string: args[1]), url.scheme == "http", url.host == "127.0.0.1" else { return false }
        base = args[1]; runID = args[2]
        VLCProbeBackend.install()
        let controller = UIViewController()
        controller.view.backgroundColor = .black
        canvas.frame = CGRect(x: 0, y: 120, width: 390, height: 220)
        label.frame = CGRect(x: 20, y: 360, width: 350, height: 120)
        label.numberOfLines = 0; label.textColor = .white
        controller.view.addSubview(canvas); controller.view.addSubview(label)
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = controller; window?.makeKeyAndVisible()
        load("corrupt.mp4")
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }
        return true
    }
    private func load(_ name: String) {
        relay = IosCompatibilityPlayback.shared.createPlayer?()
        guard let relay else { finish("factory unavailable"); return }
        canvas.subviews.forEach { $0.removeFromSuperview() }
        let view = relay.videoView; view.frame = canvas.bounds
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]; canvas.addSubview(view)
        relay.setMedia(url: base + "/" + name, userAgent: nil)
        since = now; released = false
    }
    private func transition(_ next: String) { phase = next; since = now }
    private func tick() {
        guard let relay else { return }
        let elapsed = now - since
        label.text = "StreamBox real adapter probe\n\(phase): \(Int(elapsed)) seconds"
        let error = relay.state.value as? PlaybackStateError
        switch phase {
        case "startupTimeout":
            if let error, relay.command == nil {
                guard error.message?.contains("timeout") == true, elapsed >= 19, elapsed < 26 else { finish("unexpected startup error timing"); return }
                rows.append(["case": "startupTimeout", "seconds": elapsed, "terminalError": true, "nativeStopped": true])
                transition("pausedWaiting"); load("corrupt.mp4")
                self.relay?.pause()
            } else if elapsed > 27 { finish("startup timeout did not terminate native backend") }
        case "pausedWaiting":
            if error != nil { finish("explicitly paused request timed out"); return }
            if elapsed > 22 {
                guard relay.state.value is PlaybackStatePaused else { finish("pause intent overwritten"); return }
                rows.append(["case": "pausedWaiting", "seconds": elapsed, "paused": true])
                relay.play(); transition("resumedTimeout")
            }
        case "resumedTimeout":
            if let error, relay.command == nil {
                guard error.message?.contains("timeout") == true, elapsed >= 19, elapsed < 26 else { finish("resume budget was not reset"); return }
                rows.append(["case": "resumedTimeout", "seconds": elapsed, "terminalError": true, "nativeStopped": true])
                transition("recovery"); load("owned.ts")
            } else if elapsed > 27 { finish("resumed request did not time out") }
        case "recovery":
            if error != nil { finish("fresh backend failed after timeout"); return }
            if relay.state.value is PlaybackStatePlaying, relay.position > 1500 {
                rows.append(["case": "recovery", "positionMillis": relay.position, "playing": true])
                try? Data(runID.utf8).write(to: docs.appendingPathComponent("capture-ready"), options: .atomic)
                transition("capture")
            } else if elapsed > 15 { finish("fresh backend never played") }
        case "capture":
            if elapsed > 2 {
                transition("release")
                relay.releaseWhenStopped { self.released = true }
            }
        case "release":
            if released { rows.append(["case": "release", "acknowledged": true]); finish() }
            else if elapsed > 6 { finish("final release not acknowledged") }
        default: break
        }
    }
    private func finish(_ failure: String? = nil) {
        timer?.invalidate(); timer = nil
        var result: [String: Any] = ["runID": runID, "scope": "real VLCProbeBackend + Kotlin relay/watchdog, simulator", "results": rows, "allPassed": failure == nil && rows.count == 5]
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("results.json"), options: .atomic)
        }
        label.text = failure ?? "Timeout, pause/resume, recovery and release passed"
    }
}
