// Synthetic integration probe only. Does not establish real ReplayKit or cross-app capture.
import AVFoundation
import AVKit
import ReplayKit
import Combine
import UIKit

@main
@MainActor
final class MirrorPhoneProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private let label = UILabel()
    private let preview = UIView()
    private var timer: Timer?
    private var handler: SampleHandler?
    private var floating: MirrorFloatingPreview?
    private var states: [String] = []
    private var stateSubscription: AnyCancellable?
    private var phase = "listener"
    private var since = ProcessInfo.processInfo.systemUptime
    private var origin = ProcessInfo.processInfo.systemUptime
    private var lastSample: Double = 0
    private var rows: [[String: Any]] = []
    private let runID = CommandLine.arguments.dropFirst().first ?? UUID().uuidString
    private let receiver = MirrorReceiver.shared
    private var session: MirrorSession { MirrorSession.shared }
    private var demand = DlnaReceiverDemand()
    private var demandSubscription: AnyCancellable?
    /// Optional sustained run (seconds) after the first media phase; 0 = off.
    private let soakSeconds = max(0, Double(ProcessInfo.processInfo.environment["PROBE_SOAK_SECONDS"] ?? "") ?? 0)
    private var soakMinuteFootprint: Int64?
    private var soakMaxQueuedVideo = 0
    private var soakMaxQueuedAudio = 0
    private var expectedRows: Int { soakSeconds > 0 ? 26 : 25 }
    private var docs: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        let view = UIViewController(); view.view.backgroundColor = .black
        preview.frame = CGRect(x: 20, y: 120, width: 340, height: 240)
        receiver.renderer.displayLayer.frame = preview.bounds
        preview.layer.addSublayer(receiver.renderer.displayLayer)
        label.frame = CGRect(x: 20, y: 380, width: 340, height: 220)
        label.textColor = .white; label.numberOfLines = 0
        view.view.addSubview(preview); view.view.addSubview(label)
        window = UIWindow(frame: UIScreen.main.bounds); window?.rootViewController = view; window?.makeKeyAndVisible()
        stateSubscription = receiver.$status.sink { [weak self] status in
            if (self?.states.count ?? 32) < 32 { self?.states.append(status) }
        }
        receiver.start()
        timer = Timer.scheduledTimer(withTimeInterval: 0.05, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.tick() } }
        return true
    }
    private func transition(_ value: String) { phase = value; since = ProcessInfo.processInfo.systemUptime }
    private func tick() {
        let now = ProcessInfo.processInfo.systemUptime
        let elapsed = now - since
        label.text = "Synthetic mirroring integration\n\(phase) · \(receiver.status)\nvideo \(receiver.videoFrames) audio \(receiver.audioPackets) dropped \(receiver.droppedPackets)"
        switch phase {
        case "listener":
            if receiver.running, receiver.status == "Waiting for broadcast", let endpoint = MirrorGroup.endpointURL(), FileManager.default.fileExists(atPath: endpoint.path) {
                handler = SampleHandler()
                handler?.broadcastStarted(withSetupInfo: nil)
                origin = now; transition("media")
            } else if elapsed > 8 { finish("receiver did not publish endpoint: \(receiver.status)") }
        case "media":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if let audio = audioSample(seconds: now - origin) { handler?.processSampleBuffer(audio, with: .audioApp) }
            if elapsed > 3, receiver.videoFrames >= 3, receiver.audioPackets >= 2 {
                rows.append(["case": "syntheticCaptureToPreview", "videoFrames": receiver.videoFrames, "audioPackets": receiver.audioPackets, "scope": "generated samples through real SampleHandler and loopback receiver"])
                // Generated samples on the simulator: this is pipeline (capture→enqueue) latency only.
                guard let m = receiver.metricsSummary, m.samples > 0, m.p95Millis < 150, m.peakFootprintBytes > 0 else {
                    finish("pipeline latency not measured or too high: \(String(describing: receiver.metricsSummary))"); return
                }
                rows.append(["case": "pipelineLatencyMeasured", "passed": true, "samples": m.samples,
                             "p50Millis": m.p50Millis, "p95Millis": m.p95Millis, "maxMillis": m.maxMillis,
                             "peakFootprintBytes": m.peakFootprintBytes])
                try? Data(runID.utf8).write(to: docs.appendingPathComponent("capture-ready"), options: .atomic)
                transition(soakSeconds > 0 ? "soak" : "captureHold")
            } else if elapsed > 15 { finish("synthetic samples did not reach renderer: \(receiver.status)") }
        case "soak":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if let audio = audioSample(seconds: now - origin) { handler?.processSampleBuffer(audio, with: .audioApp) }
            soakMaxQueuedVideo = max(soakMaxQueuedVideo, receiver.renderer.queuedVideoCount)
            soakMaxQueuedAudio = max(soakMaxQueuedAudio, receiver.renderer.queuedAudioCount)
            if soakMinuteFootprint == nil, elapsed >= 60 { soakMinuteFootprint = SampleHandler.currentFootprintBytes() }
            if elapsed >= soakSeconds {
                let end = SampleHandler.currentFootprintBytes()
                // Without the minute-1 sample there is nothing to compare against: never pass trivially.
                guard let minute = soakMinuteFootprint else { finish("soak ended before the minute-1 footprint sample"); return }
                let growth = end - minute
                guard minute > 0, growth < 5 * 1_048_576, soakMaxQueuedVideo <= 3, soakMaxQueuedAudio <= 12,
                      receiver.status == "Receiving preview", let m = receiver.metricsSummary, m.samples > 0 else {
                    finish("soak unstable: growth=\(growth) queues=V\(soakMaxQueuedVideo)/A\(soakMaxQueuedAudio) status=\(receiver.status)"); return
                }
                rows.append(["case": "soakFootprintStable", "passed": true, "seconds": soakSeconds,
                             "footprintMinute1Bytes": minute, "footprintEndBytes": end, "growthBytes": growth,
                             "maxQueuedVideo": soakMaxQueuedVideo, "maxQueuedAudio": soakMaxQueuedAudio,
                             "p50Millis": m.p50Millis, "p95Millis": m.p95Millis, "maxMillis": m.maxMillis,
                             "samples": m.samples, "peakFootprintBytes": m.peakFootprintBytes])
                transition("captureHold")
            }
        case "captureHold":
            if elapsed > 1.5 { handler?.broadcastPaused(); transition("pause") }
        case "pause":
            if elapsed > 1.3 {
                guard receiver.status.contains("paused") else { finish("pause status not delivered"); return }
                rows.append(["case": "pause", "status": receiver.status])
                handler?.broadcastResumed(); transition("resumedMedia")
            }
        case "resumedMedia":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if let audio = audioSample(seconds: now - origin) { handler?.processSampleBuffer(audio, with: .audioApp) }
            if elapsed > 2, receiver.status == "Receiving preview" {
                rows.append(["case": "resume", "videoFrames": receiver.videoFrames, "audioPackets": receiver.audioPackets])
                transition("stale")
            } else if elapsed > 10 { finish("resume did not restore preview") }
        case "stale":
            if elapsed > 1.8 {
                guard receiver.status.contains("cleared") else { finish("stale preview not cleared"); return }
                rows.append(["case": "stale", "status": receiver.status])
                // Reuse the same real sender after stale clearing for car output checks.
                receiver.setCarConnection(true)
                receiver.setCarSceneActive(true)
                receiver.selectCarOutput(true)
                receiver.setCarVideoAllowed(false)
                handler?.broadcastResumed()
                transition("carBlocked")
            }
        case "carBlocked", "carAllowed", "carReblocked", "carInactive", "carBackground", "carIndependent":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if elapsed > (phase == "carIndependent" ? 0.6 : 1) {
                if phase == "carBlocked" {
                    guard !receiver.carRenderer.hasVideo else { finish("blocked car retained video"); return }
                    rows.append(["case": "carBlocked", "passed": true])
                    receiver.setCarVideoAllowed(true); transition("carAllowed")
                } else if phase == "carAllowed" {
                    guard receiver.carRenderer.hasVideo else { finish("eligible car received no video"); return }
                    rows.append(["case": "carAllowed", "passed": true])
                    // Force a legitimate phone-only clock rejection. It must not starve the car.
                    receiver.renderer.flush()
                    let image = UIGraphicsImageRenderer(size: CGSize(width: 32, height: 32)).image { c in
                        UIColor.red.setFill(); c.fill(CGRect(x: 0, y: 0, width: 32, height: 32))
                    }
                    let packet = MirrorPacket(header: MirrorHeader(kind: .video, ptsMicros: 1_000_000_000_000,
                        width: image.cgImage!.width, height: image.cgImage!.height), payload: image.jpegData(compressionQuality: 0.7)!)
                    guard receiver.renderer.consume(packet) else { finish("phone clock fixture failed"); return }
                    receiver.setCarVideoAllowed(false); receiver.setCarVideoAllowed(true)
                    transition("carIndependent")
                } else if phase == "carIndependent" {
                    guard receiver.carRenderer.hasVideo else { finish("phone renderer rejection starved car output"); return }
                    rows.append(["case": "carIndependentOfPhoneClock", "passed": true])
                    receiver.renderer.flush()
                    receiver.setCarVideoAllowed(false)
                    guard !receiver.carRenderer.hasVideo else { finish("gate block did not synchronously clear car"); return }
                    transition("carReblocked")
                } else if phase == "carReblocked" {
                    guard !receiver.carRenderer.hasVideo else { finish("car accepted frames while blocked"); return }
                    rows.append(["case": "carReblocked", "passed": true])
                    receiver.setCarVideoAllowed(true)
                    receiver.setCarSceneActive(false)
                    transition("carInactive")
                } else if phase == "carInactive" {
                    guard !receiver.carRenderer.hasVideo else { finish("inactive scene retained car video"); return }
                    rows.append(["case": "carInactive", "passed": true])
                    receiver.setCarSceneActive(true)
                    receiver.clearForBackground()
                    transition("carBackground")
                } else {
                    guard receiver.carRenderer.hasVideo else { finish("phone background lost active car preview"); return }
                    rows.append(["case": "carBackground", "passed": true])
                    receiver.carRenderer.setAudioEnabled(true)
                    guard !receiver.carRenderer.audioOutputEnabled else { finish("car renderer can emit duplicate captured audio"); return }
                    rows.append(["case": "carPermanentlyMuted", "passed": true])
                    guard receiver.renderer.queuedVideoCount <= 3, receiver.renderer.queuedAudioCount <= 12 else { finish("renderer backlog exceeded caps"); return }
                    receiver.resumeFromBackground()
                    receiver.setCarConnection(false)
                    guard !receiver.running, !receiver.carSelected else { finish("disconnect retained broadcast"); return }
                    rows.append(["case": "disconnectStops", "passed": true])
                    handler?.broadcastFinished(); transition("stop")
                }
            }
        case "stop":
            if elapsed > 0.5 {
                guard !receiver.running, let endpoint = MirrorGroup.endpointURL(), !FileManager.default.fileExists(atPath: endpoint.path) else { finish("stop retained receiver or descriptor"); return }
                rows.append(["case": "stop", "descriptorRemoved": true])
                receiver.setAudioEnabled(true)
                receiver.start(); transition("newSession")
            }
        case "newSession":
            if receiver.status == "Waiting for broadcast" {
                rows.append(["case": "newSessionMuted", "passed": !receiver.audioEnabled])
                receiver.floatingPreviewActive = true
                receiver.clearForBackground()
                let floating = MirrorFloatingPreview(); self.floating = floating
                let controller = AVPictureInPictureController(contentSource: .init(sampleBufferDisplayLayer: receiver.renderer.displayLayer, playbackDelegate: floating))
                floating.pictureInPictureController(controller, failedToStartPictureInPictureWithError: NSError(domain: "owned-probe", code: 1))
                transition("pipFailure")
            } else if elapsed > 8 { finish("new session listener did not start") }
        case "pipFailure":
            if elapsed > 0.4 {
                rows.append(["case": "pipFailureClearsBackground", "passed": receiver.status.contains("suspended")])
                receiver.resumeFromBackground(); receiver.stop(); transition("finalStop")
            }
        case "finalStop":
            if elapsed > 0.5 {
                receiver.resumeFromBackground(); receiver.start()
                NotificationCenter.default.post(name: UIApplication.protectedDataWillBecomeUnavailableNotification, object: nil)
                guard !receiver.running else { finish("lock did not stop broadcast"); return }
                rows.append(["case": "lockStops", "passed": true])
                receiver.start()
                receiver.setAudioEnabled(true)
                NotificationCenter.default.post(name: AVAudioSession.interruptionNotification, object: nil,
                    userInfo: [AVAudioSessionInterruptionTypeKey: AVAudioSession.InterruptionType.began.rawValue])
                guard receiver.running && !receiver.audioEnabled else { finish("source audio interruption ended capture instead of muting preview"); return }
                rows.append(["case": "sourceAudioInterruptionKeepsCapture", "passed": true])
                guard AVAudioSession.sharedInstance().categoryOptions.contains(.mixWithOthers) else { finish("mirror audio session competes with source app"); return }
                rows.append(["case": "sourceAudioMixing", "passed": true])
                // Production session: the car is connected and the lab left captured audio on.
                receiver.stop()
                receiver.setCarConnection(true); receiver.setCarSceneActive(true); receiver.setCarVideoAllowed(true)
                demand.owners = [.phoneScreen]
                demandSubscription = receiver.$carSelected.sink { [weak self] in self?.demand.suspended = $0 }
                receiver.start(); receiver.setAudioEnabled(true)
                session.prepareForCar()
                guard receiver.running, receiver.carSelected, !receiver.audioEnabled, !demand.shouldRun else { finish("prepareForCar did not take car ownership muted"); return }
                transition("sessionListener")
            }
        case "sessionListener":
            if receiver.status == "Waiting for broadcast", let endpoint = MirrorGroup.endpointURL(), FileManager.default.fileExists(atPath: endpoint.path) {
                guard session.status == .waiting else { finish("armed session not waiting: \(session.status.rawValue)"); return }
                handler = SampleHandler()
                handler?.broadcastStarted(withSetupInfo: nil)
                transition("sessionMedia")
            } else if elapsed > 8 { finish("production session did not publish endpoint: \(receiver.status)") }
        case "sessionMedia":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if let audio = audioSample(seconds: now - origin) { handler?.processSampleBuffer(audio, with: .audioApp) }
            if receiver.carRenderer.hasVideo, session.status == .mirroring, elapsed > 1 {
                for type in [AVAudioSession.InterruptionType.began, .ended] {
                    NotificationCenter.default.post(name: AVAudioSession.interruptionNotification, object: nil,
                        userInfo: [AVAudioSessionInterruptionTypeKey: type.rawValue])
                }
                guard !receiver.audioEnabled, !receiver.renderer.audioOutputEnabled, !receiver.carRenderer.audioOutputEnabled else { finish("production session can play captured audio"); return }
                rows.append(["case": "productionNeverPlaysCapturedAudio", "passed": true, "status": session.status.rawValue])
                guard !demand.shouldRun else { finish("mirroring did not suspend DLNA"); return }
                receiver.setCarConnection(false)
                guard !receiver.running, !receiver.carRenderer.hasVideo, demand.shouldRun, session.status == .unavailable else { finish("car disconnect kept mirroring or lost DLNA demand"); return }
                rows.append(["case": "disconnectStopsAndRestoresDlna", "passed": true])
                handler?.broadcastFinished(); handler = nil
                receiver.setCarConnection(true)
                session.setArmingTimeoutForProbe(1)
                session.prepareForCar()
                guard receiver.running, receiver.carSelected else { finish("second prepareForCar did not arm"); return }
                transition("arming")
            } else if elapsed > 10 { finish("production session did not mirror to car: \(session.status.rawValue)") }
        case "arming":
            if elapsed > 1.5 {
                guard !receiver.running, !receiver.carSelected, session.status == .idle else { finish("arming timeout kept ownership: \(session.status.rawValue)"); return }
                rows.append(["case": "armingTimeoutReleases", "passed": true])
                session.setArmingTimeoutForProbe(MirrorSession.armingTimeout)
                session.prepareForCar()
                transition("rearmListener")
            }
        case "rearmListener":
            if receiver.status == "Waiting for broadcast", let endpoint = MirrorGroup.endpointURL(), FileManager.default.fileExists(atPath: endpoint.path) {
                handler = SampleHandler()
                handler?.broadcastStarted(withSetupInfo: nil)
                transition("rearmMedia")
            } else if elapsed > 8 { finish("re-arm session did not publish endpoint: \(receiver.status)") }
        case "rearmMedia":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if receiver.hasClient, receiver.hasVideo, receiver.carSelected {
                // An authenticated broadcast ends (e.g. stopped from Control Center) while the car waits.
                session.setArmingTimeoutForProbe(1)
                handler?.broadcastFinished(); handler = nil
                transition("rearm")
            } else if elapsed > 10 { finish("re-arm broadcast did not authenticate: \(session.status.rawValue)") }
        case "rearm":
            if elapsed > 1.8 {
                guard !receiver.running, !receiver.carSelected, session.status == .idle, demand.shouldRun else { finish("client loss did not re-arm and release: \(session.status.rawValue)"); return }
                rows.append(["case": "clientLossRearmsAndReleases", "passed": true])
                session.setArmingTimeoutForProbe(MirrorSession.armingTimeout)
                receiver.failNextStartForProbe = true
                session.prepareForCar()
                guard !receiver.running, !receiver.carSelected, demand.shouldRun, session.status == .failed else { finish("failed start kept car ownership: \(session.status.rawValue) selected=\(receiver.carSelected)"); return }
                rows.append(["case": "failedStartReleasesCar", "passed": true])
                // The earlier disconnect cleared the scene and gate; a parked, active car again.
                receiver.setCarSceneActive(true); receiver.setCarVideoAllowed(true)
                session.prepareForCar()
                guard receiver.running, receiver.carSelected else { finish("prepareForCar after failed start did not arm"); return }
                transition("playbackListener")
            }
        case "playbackListener":
            if receiver.status == "Waiting for broadcast", let endpoint = MirrorGroup.endpointURL(), FileManager.default.fileExists(atPath: endpoint.path) {
                handler = SampleHandler()
                handler?.broadcastStarted(withSetupInfo: nil)
                transition("playbackMedia")
            } else if elapsed > 8 { finish("playback case did not publish endpoint: \(receiver.status)") }
        case "playbackMedia":
            if now - lastSample >= 0.13 {
                lastSample = now
                if let video = videoSample(seconds: now - origin) { handler?.processSampleBuffer(video, with: .video) }
            }
            if receiver.carRenderer.hasVideo, session.status == .mirroring {
                // The car model's playback observer path: ordinary playback takes the car back.
                session.ordinaryPlaybackStarted()
                guard !receiver.running, !receiver.carSelected, !receiver.carRenderer.hasVideo, demand.shouldRun else { finish("ordinary playback kept mirroring on the car"); return }
                handler?.broadcastFinished(); handler = nil
                // Without car ownership (phone-only lab receiver) playback leaves the receiver alone.
                receiver.start()
                session.ordinaryPlaybackStarted()
                guard receiver.running else { finish("ordinary playback stopped a receiver the car did not own"); return }
                receiver.stop()
                rows.append(["case": "playbackStartStopsMirroring", "passed": true])
                receiver.setCarConnection(false)
                transition("cleanup")
            } else if elapsed > 10 { finish("playback case did not mirror to car: \(session.status.rawValue)") }
        case "cleanup":
            if elapsed > 0.5 { finish() }
        default: break
        }
    }
    private func videoSample(seconds: Double) -> CMSampleBuffer? {
        var pixel: CVPixelBuffer?
        guard CVPixelBufferCreate(kCFAllocatorDefault, 32, 32, kCVPixelFormatType_32BGRA,
            [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pixel) == kCVReturnSuccess, let pixel else { return nil }
        CVPixelBufferLockBaseAddress(pixel, [])
        if let ptr = CVPixelBufferGetBaseAddress(pixel) {
            for y in 0..<32 { for x in 0..<32 {
                let at = ptr.advanced(by: y * CVPixelBufferGetBytesPerRow(pixel) + x * 4).assumingMemoryBound(to: UInt8.self)
                at[0] = 0; at[1] = 0; at[2] = 240; at[3] = 255
            } }
        }
        CVPixelBufferUnlockBaseAddress(pixel, [])
        var format: CMVideoFormatDescription?
        guard CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixel, formatDescriptionOut: &format) == noErr, let format else { return nil }
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 8), presentationTimeStamp: CMTime(seconds: seconds, preferredTimescale: 1_000_000), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixel, formatDescription: format, sampleTiming: &timing, sampleBufferOut: &sample) == noErr else { return nil }
        return sample
    }
    private func audioSample(seconds: Double) -> CMSampleBuffer? {
        let frames = 480
        var asbd = AudioStreamBasicDescription(mSampleRate: 48_000, mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked, mBytesPerPacket: 8,
            mFramesPerPacket: 1, mBytesPerFrame: 8, mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0)
        var format: CMAudioFormatDescription?
        guard CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: &asbd, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &format) == noErr, let format else { return nil }
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: frames * 8,
            blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0, dataLength: frames * 8, flags: 0, blockBufferOut: &block) == noErr, let block else { return nil }
        CMBlockBufferFillDataBytes(with: 0, blockBuffer: block, offsetIntoDestination: 0, dataLength: frames * 8)
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 48_000), presentationTimeStamp: CMTime(seconds: seconds, preferredTimescale: 1_000_000), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreateReady(allocator: kCFAllocatorDefault, dataBuffer: block, formatDescription: format, sampleCount: frames,
            sampleTimingEntryCount: 1, sampleTimingArray: &timing, sampleSizeEntryCount: 0, sampleSizeArray: nil, sampleBufferOut: &sample) == noErr else { return nil }
        return sample
    }
    private func finish(_ failure: String? = nil) {
        timer?.invalidate(); timer = nil
        handler?.broadcastFinished(); receiver.stop()
        var result: [String: Any] = ["runID": runID, "scope": "synthetic ReplayKit callback samples + real sender/TCP/decoder; not system broadcast, PiP or physical capture", "allPassed": failure == nil && rows.count == expectedRows && rows.allSatisfy { $0["passed"] as? Bool != false }, "results": rows, "states": states]
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("results.json"), options: .atomic)
        }
        label.text = failure ?? "Synthetic integration passed"
    }
}
