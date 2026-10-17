// Simulator probe: a credentialed URL goes through the real VLCBackend to its error state.
// The runner scans the app's console and unified log for the credentials afterwards.
import UIKit
import Shared
import MobileVLCKit

@main
final class LoggingProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private let canvas = UIView()
    private var relay: IosCompatibilityPlayer?
    private var timer: Timer?
    private var runID = ""
    private var start = ProcessInfo.processInfo.systemUptime
    private var errorAt: Double?
    private var done = false
    private lazy var control = VLCMediaPlayer(options: ["--quiet", "--no-stats", "--verbose=-1"])
    private var now: Double { ProcessInfo.processInfo.systemUptime }
    private var docs: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let args = ProcessInfo.processInfo.arguments
        guard args.count >= 3, let base = URL(string: args[1]), base.scheme == "http", base.host == "127.0.0.1", let port = base.port else { return false }
        runID = args[2]
        // Markers prove each capture channel works; they never carry the URL.
        print("VLCLoggingProbe marker stdout \(runID) pid \(ProcessInfo.processInfo.processIdentifier)"); fflush(stdout)
        NSLog("VLCLoggingProbe marker nslog %@", runID)
        VLCBackend.install()
        let controller = UIViewController(); controller.view.backgroundColor = .black
        canvas.frame = CGRect(x: 0, y: 120, width: 390, height: 220)
        controller.view.addSubview(canvas)
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = controller; window?.makeKeyAndVisible()
        relay = IosCompatibilityPlayback.shared.createPlayer?()
        guard let relay else { finish("factory unavailable"); return true }
        let view = relay.videoView; view.frame = canvas.bounds; canvas.addSubview(view)
        relay.setMedia(url: "http://probeuser:SB_SENTINEL_9F2C@127.0.0.1:\(port)/missing.ts", userAgent: nil)
        // Control run only: a separate player, same options, with a console logger attached to its
        // library. Proves the captures would see libVLC's own lines if VLCBackend ever enabled one.
        if args.count == 4, args[3] == "control" {
            let logger = VLCConsoleLogger(); logger.level = .debug
            control.libraryInstance.loggers = [logger]
            control.audio?.isMuted = true
            control.media = VLCMedia(url: URL(string: "http://probeuser:SB_SENTINEL_9F2C@127.0.0.1:\(port)/missing.ts")!)
            control.play()
        }
        start = now
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }
        return true
    }

    private func tick() {
        guard let relay, !done else { return }
        if errorAt == nil, relay.state.value is PlaybackStateError, relay.command == nil { errorAt = now }
        // Give libVLC a moment to flush anything it would print after the error.
        if let errorAt, now - errorAt > 2 {
            let message = (relay.state.value as? PlaybackStateError)?.message ?? ""
            finish(nil, extra: ["errorReached": true, "seconds": errorAt - start, "messageClean": !message.contains("SB_SENTINEL_9F2C") && !message.contains("probeuser")])
        } else if now - start > 40 {
            finish("error state not reached")
        }
    }

    private func finish(_ failure: String?, extra: [String: Any] = [:]) {
        done = true; timer?.invalidate(); timer = nil
        var result: [String: Any] = ["runID": runID, "scope": "real VLCBackend + Kotlin relay, credentialed 404 URL, simulator"]
        result.merge(extra) { $1 }
        result["allPassed"] = failure == nil && (extra["messageClean"] as? Bool) == true
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("results.json"), options: .atomic)
        }
    }
}
