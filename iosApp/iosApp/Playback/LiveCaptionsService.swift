import AVFoundation
import Speech
import UIKit
import Shared

/// Playback PCM only. Never uses a microphone, server fallback, persisted text or raw error logging.
final class LiveCaptionsService {
    static let shared = LiveCaptionsService()
    private let lifetime = CaptionRecognitionLifetime()
    private var token: String?
    private weak var player: AVPlayer?
    private weak var item: AVPlayerItem?
    private var tap: CaptionAudioTap?
    private var recognizer: SFSpeechRecognizer?
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var timer: Timer?
    private var observations: [NSObjectProtocol] = []
    private var requestGeneration: UInt64 = 0
    private var startedAt = Date.distantPast
    private var requestAt = Date.distantPast
    private var lastWordsAt = Date.distantPast
    private var receivedAudio = false

    static func install() {
        LiveCaptionPlatform.shared.supportedLocales = ["en-US", "tr-TR"].filter {
            SFSpeechRecognizer(locale: Locale(identifier: $0))?.supportsOnDeviceRecognition == true
        }
        LiveCaptionPlatform.shared.start = { locale, token in shared.start(locale: locale, token: token) }
        LiveCaptionPlatform.shared.stop = { shared.stop() }
        let center = NotificationCenter.default
        for name in [UIApplication.didEnterBackgroundNotification, AVAudioSession.interruptionNotification] {
            shared.observations.append(center.addObserver(forName: name, object: nil, queue: .main) { _ in
                if shared.token != nil { LiveCaptionsBridge.shared.interrupt() }
            })
        }
        shared.observations.append(center.addObserver(forName: AVPlayerItem.timeJumpedNotification, object: nil, queue: .main) { notice in
            if let item = shared.item, notice.object as? AVPlayerItem === item { LiveCaptionsBridge.shared.interrupt() }
        })
    }
    private func start(locale: String, token: String) {
        stop()
        self.token = token
        let generation = lifetime.begin()
        guard LiveCaptionsBridge.shared.premiumAllowed else { fail(.premiumrequired); return }
        guard CaptionRecognitionLifetime.localeAllowed(locale),
              let recognizer = SFSpeechRecognizer(locale: Locale(identifier: locale)),
              recognizer.supportsOnDeviceRecognition, recognizer.isAvailable else { fail(.modelunavailable); return }
        guard let player = CarPlayBridge.shared.currentAVPlayer(), let item = player.currentItem,
              player.timeControlStatus == .playing, !player.isExternalPlaybackActive,
              let asset = item.asset as? AVURLAsset, asset.url.isFileURL else { fail(.unavailable); return }
        self.player = player; self.item = item; self.recognizer = recognizer
        // Capturing the generation before authorization prevents a delayed permission response from
        // attaching to another item or restarting after Stop.
        switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: beginCapture(generation)
        case .notDetermined:
            SFSpeechRecognizer.requestAuthorization { [weak self] status in
                DispatchQueue.main.async {
                    guard let self, self.lifetime.accepts(generation) else { return }
                    if status == .authorized { self.beginCapture(generation) } else { self.fail(.permissiondenied) }
                }
            }
        default: fail(.permissiondenied)
        }
    }
    private func beginCapture(_ generation: UInt64) {
        guard lifetime.accepts(generation), let player, let item, player.currentItem === item,
              player.timeControlStatus == .playing, !player.isExternalPlaybackActive else { fail(.unavailable); return }
        do {
            let tap = CaptionAudioTap(); try tap.attach(to: item); self.tap = tap
            startedAt = Date(); receivedAudio = false
            let timer = Timer(timeInterval: 0.05, repeats: true) { [weak self] _ in self?.poll(generation) }
            RunLoop.main.add(timer, forMode: .common); self.timer = timer
        } catch { fail(.unavailable) }
    }
    private func poll(_ generation: UInt64) {
        guard lifetime.accepts(generation) else { return }
        guard let player, let item, player.currentItem === item, player.timeControlStatus == .playing,
              !player.isExternalPlaybackActive else { LiveCaptionsBridge.shared.interrupt(); return }
        if !receivedAudio && Date().timeIntervalSince(startedAt) >= 5 { fail(.unavailable); return }
        if request != nil && Date().timeIntervalSince(requestAt) >= 45 { endRequest() }
        // At most eight buffers per tick: a producer cannot keep this loop busy indefinitely.
        for _ in 0..<8 {
            guard let buffer = tap?.pop() else { break }
            receivedAudio = true
            if request == nil { beginRequest(generation) }
            request?.append(buffer)
        }
        if lastWordsAt != .distantPast && Date().timeIntervalSince(lastWordsAt) > 3 {
            lastWordsAt = .distantPast
            if let token { LiveCaptionsBridge.shared.report(token: token, status: .running, text: nil) }
        }
    }
    private func beginRequest(_ generation: UInt64) {
        guard lifetime.accepts(generation), let recognizer, recognizer.supportsOnDeviceRecognition,
              recognizer.isAvailable else { fail(.modelunavailable); return }
        requestGeneration &+= 1
        let requestID = requestGeneration
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.requiresOnDeviceRecognition = true
        request.shouldReportPartialResults = true
        request.taskHint = .dictation
        self.request = request; requestAt = Date()
        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            DispatchQueue.main.async {
                guard let self, self.lifetime.accepts(generation), self.requestGeneration == requestID,
                      let token = self.token else { return }
                if let result {
                    let text = result.bestTranscription.segments.suffix(24).map(\.substring).joined(separator: " ")
                    self.lastWordsAt = Date()
                    LiveCaptionsBridge.shared.report(token: token, status: .running, text: text)
                    if result.isFinal { self.endRequest() }
                } else if error != nil { self.fail(.unavailable) }
            }
        }
        if let token { LiveCaptionsBridge.shared.report(token: token, status: .running, text: nil) }
    }
    private func endRequest() {
        requestGeneration &+= 1
        request?.endAudio(); task?.cancel(); request = nil; task = nil
    }
    private func fail(_ status: LiveCaptionStatus) {
        let token = token
        stop()
        if let token { LiveCaptionsBridge.shared.report(token: token, status: status, text: nil) }
    }
    func stop() {
        lifetime.invalidate(); token = nil
        timer?.invalidate(); timer = nil
        endRequest(); tap?.stop(); tap = nil
        recognizer = nil; item = nil; player = nil; lastWordsAt = .distantPast
    }
}
