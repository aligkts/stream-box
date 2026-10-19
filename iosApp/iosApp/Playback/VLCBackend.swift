import UIKit
import Shared
import MobileVLCKit

/// Compatibility playback engine (MobileVLCKit). Never enables VLCLibrary.debugLogging:
/// libVLC log lines carry media URLs, which may embed credentials. Subtitle track names and cue text are never logged.
final class VLCBackend: NSObject, VLCMediaPlayerDelegate {
    private let player = VLCMediaPlayer(options: ["--quiet", "--no-stats", "--verbose=-1", "--sub-text-scale=150"])
    let relay: IosCompatibilityPlayer
    private var released = false
    private var stopping = false
    private var teardownRetention: VLCBackend?
    private var ticker: Timer?
    /// Last SPU arrays sent to the relay; reported again only on change.
    private var reportedSubtitles: (ids: [Int64], names: [String], selected: Int64)?
    private let watchdog = CompatibilityWatchdog(timeoutMillis: 20_000)
    private static var nowMillis: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

    static func install() {
        IosCompatibilityPlayback.shared.createPlayer = {
            VLCBackend().relay
        }
    }

    override init() {
        let view = UIView()
        view.backgroundColor = .black
        view.isUserInteractionEnabled = false
        relay = IosCompatibilityPlayer(videoView: view)
        super.init()
        player.drawable = view
        player.delegate = self
        // The relay owns this backend through the command closure, until release breaks the cycle.
        relay.command = { [self] action, url, userAgent, value in
            switch action {
            case "load":
                guard let url, let mediaURL = URL(string: url) else { relay.reportState(value: "error"); return }
                let media = VLCMedia(url: mediaURL)
                if let userAgent, !userAgent.isEmpty, !userAgent.contains("\r"), !userAgent.contains("\n") {
                    media.addOption(":http-user-agent=\(userAgent)")
                }
                reportedSubtitles = nil // the relay cleared its tracks for the new media
                watchdog.load(nowMillis: Self.nowMillis)
                player.media = media
                player.play()
                ticker?.invalidate()
                let timer = Timer(timeInterval: 0.25, repeats: true) { [weak self] _ in self?.poll() }
                RunLoop.main.add(timer, forMode: .common)
                ticker = timer
            case "play": watchdog.resume(nowMillis: Self.nowMillis); player.play()
            case "pause": watchdog.pause(); player.pause()
            case "mute": player.audio?.isMuted = value.int64Value != 0
            case "seek": player.time = VLCTime(int: Int32(clamping: value.int64Value))
            case "subtitle": player.currentVideoSubTitleIndex = Int32(clamping: value.int64Value); reportSubtitles()
            case "release":
                beginStop()
            default: break
            }
        }
    }

    func mediaPlayerStateChanged(_ aNotification: Notification) {
        DispatchQueue.main.async { [weak self] in self?.poll() }
    }

    func mediaPlayerTimeChanged(_ aNotification: Notification) {
        DispatchQueue.main.async { [weak self] in self?.updatePosition() }
    }

    private func poll() {
        guard !released else { return }
        if stopping {
            if player.state == .stopped { finishStop() }
            return
        }
        let state: String
        if player.isPlaying { state = "playing" }
        else {
            switch player.state {
            case .playing: state = "playing"
            case .paused: state = "paused"
            case .opening, .buffering: state = "buffering"
            case .ended: state = "ended"
            case .error: state = "error"
            default: state = "buffering"
            }
        }
        if state == "error" { fail(reason: "error"); return }
        let now = Self.nowMillis
        watchdog.report(state: state, nowMillis: now)
        watchdog.progress(positionMillis: Int64(player.time.intValue), nowMillis: now)
        if watchdog.hasTimedOut(nowMillis: now) { fail(reason: "timeout"); return }
        relay.reportState(value: state)
        updatePosition()
        reportSubtitles()
    }

    private func reportSubtitles() {
        guard !released, !stopping else { return }
        let ids = player.videoSubTitlesIndexes.compactMap { ($0 as? NSNumber)?.int64Value }
        let names = player.videoSubTitlesNames.map { ($0 as? String) ?? "" }
        let selected = Int64(player.currentVideoSubTitleIndex)
        if let last = reportedSubtitles, last.ids == ids, last.names == names, last.selected == selected { return }
        reportedSubtitles = (ids, names, selected)
        relay.reportSubtitleTracks(ids: ids.map { KotlinLong(value: $0) }, names: names, selectedId: selected)
    }

    private func beginStop() {
        guard !stopping, !released else { return }
        watchdog.stop()
        if player.media == nil { finishStop(); return }
        stopping = true
        teardownRetention = self
        player.audio?.isMuted = true
        player.stop() // async; keep drawable/backend alive until the stopped notification/poll
    }

    private func fail(reason: String) {
        // Set stopping before publishing Error: a backup/Retry may synchronously request release.
        beginStop()
        relay.reportState(value: reason)
    }

    private func finishStop() {
        guard !released else { return }
        released = true
        ticker?.invalidate(); ticker = nil
        player.delegate = nil
        player.drawable = nil
        player.media = nil
        relay.reportStopped()
        teardownRetention = nil
    }

    private func updatePosition() {
        guard !released else { return }
        relay.position = Int64(player.time.intValue)
        relay.duration = Int64(player.media?.length.intValue ?? -1)
    }
}
