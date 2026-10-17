// Standalone simulator library probe. No StreamBox production modules are imported.
import UIKit
import MobileVLCKit

@main
final class ProbeApp: UIResponder, UIApplicationDelegate, VLCMediaPlayerDelegate {
    var window: UIWindow?
    private var player: VLCMediaPlayer?
    private let video = UIView()
    private let label = UILabel()
    private var timer: Timer?
    private let fixtures = ["owned.mp4", "owned.ts", "owned.mkv", "owned.m3u8", "corrupt.mp4"]
    private var index = 0
    private var phase = "opening"
    private var since = ProcessInfo.processInfo.systemUptime
    private var origin: Int32 = 0
    private var row: [String: Any] = [:]
    private var rows: [[String: Any]] = []
    private var stopEvent = false
    private var baseURL = ""
    private var runID = ""
    private var documents: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }
    private var now: Double { ProcessInfo.processInfo.systemUptime }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let args = ProcessInfo.processInfo.arguments
        guard args.count == 3, let url = URL(string: args[1]), url.scheme == "http", url.host == "127.0.0.1", url.user == nil, url.password == nil else { return false }
        baseURL = args[1]; runID = args[2]
        let controller = UIViewController()
        controller.view.backgroundColor = .black
        video.backgroundColor = .black
        video.translatesAutoresizingMaskIntoConstraints = false
        label.translatesAutoresizingMaskIntoConstraints = false
        label.textColor = .white; label.numberOfLines = 0
        controller.view.addSubview(video); controller.view.addSubview(label)
        NSLayoutConstraint.activate([
            video.leadingAnchor.constraint(equalTo: controller.view.leadingAnchor),
            video.trailingAnchor.constraint(equalTo: controller.view.trailingAnchor),
            video.topAnchor.constraint(equalTo: controller.view.safeAreaLayoutGuide.topAnchor, constant: 80),
            video.heightAnchor.constraint(equalTo: video.widthAnchor, multiplier: 360.0 / 640.0),
            label.topAnchor.constraint(equalTo: video.bottomAnchor, constant: 24),
            label.leadingAnchor.constraint(equalTo: controller.view.leadingAnchor, constant: 20),
            label.trailingAnchor.constraint(equalTo: controller.view.trailingAnchor, constant: -20)
        ])
        window = UIWindow(frame: UIScreen.main.bounds); window?.rootViewController = controller; window?.makeKeyAndVisible()
        begin()
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }
        return true
    }

    private func setPhase(_ value: String) { phase = value; since = now }
    private func begin() {
        row = ["fixture": fixtures[index], "passed": false]
        stopEvent = false
        let p = VLCMediaPlayer(options: ["--quiet", "--no-stats", "--no-video-title-show"])
        player = p; p.delegate = self; p.drawable = video
        p.media = VLCMedia(url: URL(string: baseURL + "/" + fixtures[index])!)
        setPhase("opening"); p.play()
    }

    func mediaPlayerStateChanged(_ notification: Notification) {
        DispatchQueue.main.async { [weak self] in
            guard let self, self.phase == "stopping", self.player?.state == .stopped else { return }
            self.stopEvent = true
        }
    }

    private func stop(_ reason: String? = nil) {
        if let reason {
            row["failure"] = reason
            if let p = player {
                row["failureTimeMs"] = p.time.intValue
                row["failureVideoWidth"] = p.videoSize.width
                row["failureVideoHeight"] = p.videoSize.height
                row["failureAudioTracks"] = p.numberOfAudioTracks
                row["failureIsPlaying"] = p.isPlaying
            }
        }
        row["stateBeforeStop"] = player.map { String(describing: $0.state) }
        stopEvent = false
        setPhase("stopping")
        player?.stop() // Asynchronous: retain player/drawable until stopped callback.
    }

    private func tick() {
        guard let p = player else { return }
        let elapsed = now - since
        let t = p.time.intValue
        label.text = "Standalone VLC format probe\n\(fixtures[index]) · \(phase) · \(t) ms"
        if phase == "stopping" {
            if stopEvent && p.state == .stopped && !p.isPlaying {
                row["stopAcknowledged"] = true
                row["stopLatencySeconds"] = elapsed
                row["passed"] = row["failure"] == nil && (row["negativeRejected"] as? Bool == true || row["resumeAdvanceMs"] != nil)
                rows.append(row)
                p.delegate = nil; p.drawable = nil; p.media = nil; player = nil
                index += 1
                if index == fixtures.count { finish() } else { begin() }
            } else if elapsed > 6 {
                row["stopAcknowledged"] = false; row["failure"] = "stop acknowledgement timeout; no next fixture started"
                rows.append(row); finish() // Do not reuse/release a potentially active player.
            }
            return
        }
        if fixtures[index] == "corrupt.mp4" {
            if p.isPlaying || p.videoSize.width > 0 || t > 0 {
                stop("corrupt input unexpectedly produced playback")
            } else if p.state == .error || elapsed > 8 {
                row["negativeRejected"] = true
                row["negativeOutcome"] = p.state == .error ? "error" : "timeout_without_playback"
                row["negativeWaitSeconds"] = elapsed
                stop()
            }
            return
        }
        if p.state == .error { stop("player error during \(phase)"); return }
        switch phase {
        case "opening":
            if p.isPlaying && p.videoSize == CGSize(width: 640, height: 360) && p.numberOfAudioTracks > 0 && t >= 0 {
                row["isPlaying"] = true; row["videoWidth"] = 640; row["videoHeight"] = 360
                row["audioTracks"] = p.numberOfAudioTracks; row["initialTimeMs"] = t
                origin = t; setPhase("advancing")
            } else if elapsed > 12 { stop("readiness timeout") }
        case "advancing":
            if p.isPlaying && t - origin > 1500 {
                row["playAdvanceMs"] = t - origin
                if !FileManager.default.fileExists(atPath: documents.appendingPathComponent("capture-ready").path) || (try? String(contentsOf: documents.appendingPathComponent("capture-ready"), encoding: .utf8)) != runID { try? Data(runID.utf8).write(to: documents.appendingPathComponent("capture-ready"), options: .atomic) }
                setPhase("captureHold")
            } else if elapsed > 6 { stop("playback time did not advance >1500ms") }
        case "captureHold":
            if elapsed > 2 { p.pause(); setPhase("pauseSettling") }
        case "pauseSettling":
            if elapsed > 1 && p.state == .paused && !p.isPlaying {
                origin = t; row["pauseStartMs"] = t; setPhase("pauseStable")
            } else if elapsed > 4 { stop("pause acknowledgement timeout") }
        case "pauseStable":
            if elapsed > 1.5 {
                let drift = abs(Int64(t) - Int64(origin))
                row["pauseDriftMs"] = drift; row["pauseObservationSeconds"] = elapsed
                if drift > 100 || p.isPlaying || p.state != .paused { stop("pause did not remain stable") }
                else { origin = t; p.play(); setPhase("resuming") }
            }
        case "resuming":
            if p.isPlaying && t - origin > 1500 {
                row["resumeAdvanceMs"] = t - origin; stop()
            } else if elapsed > 6 { stop("resume time did not advance >1500ms") }
        default: break
        }
    }

    private func finish() {
        timer?.invalidate(); timer = nil
        let result: [String: Any] = ["runID": runID, "scope": "standalone MobileVLCKit simulator HTTP format/lifecycle probe", "results": rows,
            "allPassed": rows.count == fixtures.count && rows.allSatisfy { $0["passed"] as? Bool == true }]
        do {
            let data = try JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys])
            try data.write(to: documents.appendingPathComponent("results.json"), options: .atomic)
            label.text = "Standalone probe finished. Runner will terminate this app."
        } catch { label.text = "Result write failed: \(error)" }
    }
}
