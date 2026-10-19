import ReplayKit
import AVFoundation
import CoreImage
import ImageIO
import Network
import Foundation
import os

/// No callback enqueues a captured sample. All mutable capture/transport state is under lock.
final class SampleHandler: RPBroadcastSampleHandler {
    private let lock = NSLock()
    private let logger = Logger(subsystem: "com.alicious.streambox.mirroring", category: "broadcast")
    private let networkQueue = DispatchQueue(label: "com.alicious.streambox.mirroring.capture")
    private let context = CIContext(options: [.cacheIntermediates: false])
    private let colorSpace = CGColorSpaceCreateDeviceRGB()
    private var connection: NWConnection?
    private var timer: DispatchSourceTimer?
    private var parser = MirrorParser()
    private var token = ""
    private var ready = false
    private var outstanding = false
    private var outstandingStatus: String?
    // Only startup/hello and terminal shutdown have deadlines. Media ACK waits stay bounded indefinitely.
    private var deadline: TimeInterval?
    private var active = false
    private var paused = false
    private var finishing = false
    private var pendingStatus: String?
    private var lastVideoTime: TimeInterval?
    private var lastVideoPTS: Int64?
    private var converter: AVAudioConverter?
    private var audioInputEnd: Double?
    private var lastMetrics: TimeInterval?
    private static let metricsInterval: TimeInterval = 5
    // ReplayKit shows these in the system alert. An extension can only end a broadcast through
    // finishBroadcastWithError (there is no quiet finish), so a deliberate stop in the Cast tab or
    // the car (the receiver closes the socket) uses the same plain text as a disconnect or timeout.
    private static let openCastTabMessage =
        "Open StreamBox's Cast tab while connected to CarPlay and tap the screen mirroring button."
    private static let stoppedMessage = "StreamBox stopped screen mirroring."

    override func broadcastStarted(withSetupInfo setupInfo: [String: NSObject]?) {
        lock.lock(); defer { lock.unlock() }
        guard !active, connection == nil else { return }
        guard let url = MirrorGroup.endpointURL(),
              let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize,
              size <= 4096,
              let bytes = try? Data(contentsOf: url), bytes.count <= 4096,
              let endpoint = try? JSONDecoder().decode(MirrorEndpoint.self, from: bytes),
              endpoint.port != 0, !endpoint.token.isEmpty, endpoint.token.utf8.count <= 512,
              abs(endpoint.createdAt.timeIntervalSinceNow) <= 60,
              let port = NWEndpoint.Port(rawValue: endpoint.port) else {
            failLocked(Self.openCastTabMessage)
            return
        }
        active = true; token = endpoint.token; parser = MirrorParser()
        paused = false; finishing = false; pendingStatus = nil
        lastVideoTime = nil; lastVideoPTS = nil; converter = nil; lastMetrics = nil
        ready = false; outstanding = false; outstandingStatus = nil
        deadline = ProcessInfo.processInfo.systemUptime + 5
        // An explicit IPv4 loopback address prevents LAN/DNS transport.
        let c = NWConnection(host: NWEndpoint.Host("127.0.0.1"), port: port, using: .tcp)
        connection = c
        c.stateUpdateHandler = { [weak self, weak c] state in
            guard let self, let c else { return }
            self.lock.lock(); defer { self.lock.unlock() }
            guard self.connection === c else { return }
            switch state {
            case .ready:
                self.ready = true
                self.sendLocked(MirrorPacket(header: MirrorHeader(kind: .hello, token: self.token), payload: Data()))
                self.receiveLocked(c)
            case .failed(let error):
                self.logger.error("Broadcast socket failed: \(String(describing: error), privacy: .public)")
                self.failLocked(Self.stoppedMessage)
            case .cancelled:
                self.failLocked(Self.stoppedMessage)
            default: break
            }
        }
        let clock = DispatchSource.makeTimerSource(queue: networkQueue)
        clock.schedule(deadline: .now() + .milliseconds(500), repeating: .milliseconds(500))
        clock.setEventHandler { [weak self] in
            guard let self else { return }
            self.lock.lock(); defer { self.lock.unlock() }
            let now = ProcessInfo.processInfo.systemUptime
            if self.active, let deadline = self.deadline, now >= deadline {
                self.failLocked(Self.stoppedMessage)
                return
            }
            self.sendMetricsLocked(now: now)
        }
        timer = clock; clock.resume()
        c.start(queue: networkQueue)
    }

    override func broadcastPaused() {
        lock.lock(); defer { lock.unlock() }
        guard active, !finishing else { return }
        paused = true; converter = nil; audioInputEnd = nil
        pendingStatus = "pause"
        flushStatusLocked()
    }

    override func broadcastResumed() {
        lock.lock(); defer { lock.unlock() }
        guard active, !finishing else { return }
        paused = false; converter = nil; audioInputEnd = nil; lastVideoTime = nil; lastVideoPTS = nil
        pendingStatus = "resume"
        flushStatusLocked()
    }

    override func broadcastFinished() {
        lock.lock(); defer { lock.unlock() }
        guard active, !finishing else { return }
        finishing = true; paused = true; converter = nil; audioInputEnd = nil
        pendingStatus = "finished"
        deadline = ProcessInfo.processInfo.systemUptime + 3
        // Bound shutdown even if an ordinary media ACK is still pending.
        flushStatusLocked()
    }

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        // Content-free timing: when ReplayKit handed us the sample, on the device-wide uptime clock.
        let captureMicros = Int64(ProcessInfo.processInfo.systemUptime * 1_000_000)
        guard sampleBufferType != .audioMic, lock.try() else { return }
        defer { lock.unlock() }
        guard active, ready, !paused, !finishing, !outstanding, pendingStatus == nil,
              CMSampleBufferDataIsReady(sampleBuffer), let pts = presentationMicros(sampleBuffer) else { return }
        autoreleasepool {
            switch sampleBufferType {
            case .video:
                let now = ProcessInfo.processInfo.systemUptime
                guard lastVideoTime.map({ now - $0 >= 0.125 }) ?? true,
                      lastVideoPTS.map({ pts >= $0 && pts - $0 >= 125_000 }) ?? true,
                      var packet = videoPacket(sampleBuffer, pts: pts) else { return }
                packet.header.captureUptimeMicros = captureMicros
                lastVideoTime = now; lastVideoPTS = pts
                sendLocked(packet)
            case .audioApp:
                if let packet = audioPacket(sampleBuffer, pts: pts) { sendLocked(packet) }
            default: break
            }
        }
    }

    private func presentationMicros(_ sample: CMSampleBuffer) -> Int64? {
        let time = CMSampleBufferGetPresentationTimeStamp(sample)
        guard time.isValid, time.isNumeric else { return nil }
        let seconds = CMTimeGetSeconds(time)
        guard seconds.isFinite, seconds >= 0, seconds < Double(Int64.max / 2) / 1_000_000 else { return nil }
        return Int64(seconds * 1_000_000)
    }

    private func videoPacket(_ sample: CMSampleBuffer, pts: Int64) -> MirrorPacket? {
        guard let pixels = CMSampleBufferGetImageBuffer(sample) else { return nil }
        var image = CIImage(cvPixelBuffer: pixels)
        if let orientation = CMGetAttachment(sample, key: RPVideoSampleOrientationKey as CFString, attachmentModeOut: nil) as? NSNumber,
           (1...8).contains(orientation.intValue) {
            image = image.oriented(forExifOrientation: orientation.int32Value)
        }
        let extent = image.extent
        guard extent.width.isFinite, extent.height.isFinite, extent.width > 0, extent.height > 0 else { return nil }
        let scale = min(1, 640 / max(extent.width, extent.height))
        image = image.transformed(by: CGAffineTransform(translationX: -extent.minX, y: -extent.minY))
            .transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let width = max(1, min(640, Int(floor(extent.width * scale))))
        let height = max(1, min(640, Int(floor(extent.height * scale))))
        image = image.cropped(to: CGRect(x: 0, y: 0, width: width, height: height))
        guard let jpeg = context.jpegRepresentation(of: image, colorSpace: colorSpace,
                options: [kCGImageDestinationLossyCompressionQuality as CIImageRepresentationOption: 0.55]),
              !jpeg.isEmpty, jpeg.count <= MirrorWire.maximumPayloadBytes else { return nil }
        return MirrorPacket(header: MirrorHeader(kind: .video, token: token, ptsMicros: pts,
                                                width: width, height: height), payload: jpeg)
    }

    private func audioPacket(_ sample: CMSampleBuffer, pts: Int64) -> MirrorPacket? {
        guard let description = CMSampleBufferGetFormatDescription(sample),
              let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(description),
              asbd.pointee.mFormatID == kAudioFormatLinearPCM,
              asbd.pointee.mBytesPerFrame > 0 else { return nil }
        let inputFormat = AVAudioFormat(cmAudioFormatDescription: description)
        guard inputFormat.sampleRate.isFinite, inputFormat.sampleRate >= 8000,
              inputFormat.channelCount > 0, inputFormat.channelCount <= 32 else { return nil }
        let count = CMSampleBufferGetNumSamples(sample)
        guard count > 0, count <= 8192,
              Int(asbd.pointee.mBytesPerFrame) * count * (inputFormat.isInterleaved ? 1 : Int(inputFormat.channelCount)) <= 1_048_576,
              let input = AVAudioPCMBuffer(pcmFormat: inputFormat, frameCapacity: AVAudioFrameCount(count)) else { return nil }
        input.frameLength = AVAudioFrameCount(count)
        guard CMSampleBufferCopyPCMDataIntoAudioBufferList(sample, at: 0, frameCount: Int32(count), into: input.mutableAudioBufferList) == noErr,
              let format = AVAudioFormat(commonFormat: .pcmFormatFloat32,
                                         sampleRate: min(inputFormat.sampleRate, 48_000),
                                         channels: min(inputFormat.channelCount, 2), interleaved: true) else { return nil }
        // Dropped callbacks create gaps; never carry converter history across a gap or a rewind.
        if let end = audioInputEnd, abs(Double(pts) - end) > 2_000 { converter?.reset() }
        audioInputEnd = Double(pts) + Double(count) / inputFormat.sampleRate * 1_000_000
        let output: AVAudioPCMBuffer
        if inputFormat == format {
            output = input
        } else {
            if converter?.inputFormat != inputFormat || converter?.outputFormat != format {
                converter = AVAudioConverter(from: inputFormat, to: format)
            }
            guard let converter,
                  let converted = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 8192) else { return nil }
            var supplied = false
            var conversionError: NSError?
            let status = converter.convert(to: converted, error: &conversionError) { _, state in
                guard !supplied else { state.pointee = .noDataNow; return nil }
                supplied = true; state.pointee = .haveData; return input
            }
            guard status != .error, conversionError == nil else { self.converter = nil; return nil }
            output = converted
        }
        let frames = Int(output.frameLength)
        let channels = Int(format.channelCount)
        let byteCount = frames * channels * MemoryLayout<Float>.size
        guard frames > 0, frames <= 8192,
              let audio = output.audioBufferList.pointee.mBuffers.mData,
              Int(output.audioBufferList.pointee.mBuffers.mDataByteSize) >= byteCount else { return nil }
        let floats = audio.assumingMemoryBound(to: Float.self)
        for i in 0..<(frames * channels) where !floats[i].isFinite { return nil }
        // All supported iOS architectures are little endian; Float32 interleaving is explicit above.
        return MirrorPacket(header: MirrorHeader(kind: .audio, token: token, ptsMicros: pts,
            sampleRate: format.sampleRate, channels: channels, frames: frames),
            payload: Data(bytes: audio, count: byteCount))
    }

    /// This process's `phys_footprint` (the figure the ~50 MB extension limit applies to); 0 if unknown.
    static func currentFootprintBytes() -> Int64 {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let result = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        guard result == KERN_SUCCESS else { return 0 }
        return Int64(clamping: info.phys_footprint)
    }

    // These helpers require lock. Network callbacks never capture a media sample.
    /// Every 5 s, a numbers-only status packet with the extension footprint. Never delays a
    /// lifecycle status: it only goes out when nothing is outstanding or pending.
    private func sendMetricsLocked(now: TimeInterval) {
        guard active, ready, !outstanding, !finishing, pendingStatus == nil,
              lastMetrics.map({ now - $0 >= Self.metricsInterval }) ?? true else { return }
        lastMetrics = now
        var header = MirrorHeader(kind: .status, token: token, message: "metrics")
        header.footprintBytes = Self.currentFootprintBytes()
        sendLocked(MirrorPacket(header: header, payload: Data()))
    }

    private func flushStatusLocked() {
        guard active, ready, !outstanding, let message = pendingStatus else { return }
        pendingStatus = nil
        sendLocked(MirrorPacket(header: MirrorHeader(kind: .status, token: token, message: message), payload: Data()))
    }

    private func sendLocked(_ packet: MirrorPacket) {
        guard active, ready, !outstanding, let c = connection else { return }
        do {
            let bytes = try MirrorWire.encode(packet)
            outstanding = true; outstandingStatus = packet.header.message
            if packet.header.kind == .hello || finishing {
                deadline = ProcessInfo.processInfo.systemUptime + 3
            } else {
                deadline = nil
            }
            c.send(content: bytes, completion: .contentProcessed { [weak self, weak c] error in
                guard let self, let c, error != nil else { return }
                self.lock.lock(); defer { self.lock.unlock() }
                guard self.connection === c else { return }
                self.logger.error("Broadcast send failed: \(String(describing: error), privacy: .public)")
                self.failLocked(Self.stoppedMessage)
            })
        } catch { failLocked("The mirroring sample could not be sent.") }
    }

    private func receiveLocked(_ c: NWConnection) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 8192) { [weak self, weak c] bytes, _, complete, error in
            guard let self, let c else { return }
            self.lock.lock(); defer { self.lock.unlock() }
            guard self.connection === c, self.active else { return }
            do {
                let packets = try self.parser.append(bytes ?? Data())
                guard packets.count <= 1 else { throw MirrorWire.Failure.malformed }
                for packet in packets {
                    guard self.outstanding, packet.header.kind == .ack,
                          packet.header.token == self.token, packet.payload.isEmpty else { throw MirrorWire.Failure.malformed }
                    self.outstanding = false
                    if !self.finishing { self.deadline = nil }
                    if self.outstandingStatus == "finished" { self.closeLocked(); return }
                    self.outstandingStatus = nil
                    self.flushStatusLocked()
                }
                if complete || error != nil {
                    self.logger.error("Broadcast receive ended: eof=\(complete), error=\(String(describing: error), privacy: .public)")
                    self.failLocked(Self.stoppedMessage); return
                }
                self.receiveLocked(c)
            } catch { self.failLocked(Self.stoppedMessage) }
        }
    }

    private func closeLocked() {
        active = false; ready = false; outstanding = false; pendingStatus = nil; deadline = nil
        timer?.cancel(); timer = nil
        connection?.stateUpdateHandler = nil
        connection?.cancel(); connection = nil
        converter = nil; audioInputEnd = nil; token = ""; parser = MirrorParser()
    }

    private func failLocked(_ message: String) {
        logger.error("\(message, privacy: .public)")
        let wasFinishing = finishing
        closeLocked()
        // Do not call ReplayKit while holding the callback lock; it may invoke broadcastFinished.
        guard !wasFinishing else { return }
        finishing = true
        networkQueue.async { [weak self] in
            self?.finishBroadcastWithError(NSError(domain: "com.alicious.streambox.mirroring", code: 1,
                userInfo: [NSLocalizedDescriptionKey: message]))
        }
    }
}
