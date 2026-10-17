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
                try? Data(runID.utf8).write(to: docs.appendingPathComponent("capture-ready"), options: .atomic)
                transition("captureHold")
            } else if elapsed > 15 { finish("synthetic samples did not reach renderer: \(receiver.status)") }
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
                handler?.broadcastFinished(); receiver.stop(); transition("stop")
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
        var result: [String: Any] = ["runID": runID, "scope": "synthetic ReplayKit callback samples + real sender/TCP/decoder; not system broadcast, PiP or physical capture", "allPassed": failure == nil && rows.count == 7 && rows.allSatisfy { $0["passed"] as? Bool != false }, "results": rows, "states": states]
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: docs.appendingPathComponent("results.json"), options: .atomic)
        }
        label.text = failure ?? "Synthetic integration passed"
    }
}
