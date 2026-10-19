// Generated callback integration test. No system recording, renderer, audio output or acoustic sync claim.
import Foundation
import AVFoundation
import CoreImage
import ImageIO
#if !os(macOS)
import UIKit
import ReplayKit
import Network
#endif

private struct ProbeFailure: Error { let reason: String }

#if !os(macOS)
@main
@MainActor
final class MirroringOrientationProbe: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var listener: NWListener?
    private var connection: NWConnection?
    private var parser = MirrorParser()
    private var packets: [MirrorPacket] = []
    private var metricsPackets = 0
    private var lastMetricsAt: TimeInterval = 0
    private var received = 0
    private var networkFailure: String?
    private var rows: [[String: Any]] = []
    private let token = UUID().uuidString
    private let handler = SampleHandler()
    private let runID = CommandLine.arguments.dropFirst().first ?? UUID().uuidString
    private var ownsEndpoint = false
    private var closed = false
    private var documents: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let controller = UIViewController()
        controller.view.backgroundColor = .black
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = controller
        window?.makeKeyAndVisible()
        Task { await run() }
        return true
    }

    private func require(_ condition: Bool, _ reason: String) throws {
        if !condition { throw ProbeFailure(reason: reason) }
    }
    private func delay(_ seconds: Double) async throws {
        try await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
        if let networkFailure { throw ProbeFailure(reason: networkFailure) }
    }
    private func start() throws {
        guard let url = MirrorGroup.endpointURL() else { throw ProbeFailure(reason: "App Group unavailable") }
        // Refuse to replace another probe/host endpoint, even a stale one. Parent coordinates simulator ownership.
        try require(!FileManager.default.fileExists(atPath: url.path), "App Group endpoint already exists; stop its owner first")
        let parameters = NWParameters.tcp
        parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        let listener = try NWListener(using: parameters)
        self.listener = listener
        listener.stateUpdateHandler = { [weak self] state in
            MainActor.assumeIsolated {
                guard let self else { return }
                switch state {
                case .ready:
                    guard let port = listener.port else { self.networkFailure = "listener port unavailable"; return }
                    do {
                        let endpoint = MirrorEndpoint(port: port.rawValue, token: self.token, createdAt: Date())
                        try JSONEncoder().encode(endpoint).write(to: url, options: .atomic)
                        self.ownsEndpoint = true
                        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
                        self.handler.broadcastStarted(withSetupInfo: nil)
                    } catch { self.networkFailure = "endpoint publication failed" }
                case .failed: self.networkFailure = "listener failed"
                default: break
                }
            }
        }
        listener.newConnectionHandler = { [weak self] connection in
            MainActor.assumeIsolated {
                guard let self, self.connection == nil else { connection.cancel(); return }
                self.connection = connection
                connection.start(queue: .main)
                self.receive(connection)
            }
        }
        listener.start(queue: .main)
    }
    private func receive(_ connection: NWConnection) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] bytes, _, complete, error in
            MainActor.assumeIsolated {
                guard let self else { return }
                do {
                    for packet in try self.parser.append(bytes ?? Data()) {
                        try self.require(packet.header.token == self.token, "packet authentication failed")
                        // Periodic content-free sender metrics are ACKed but are not lifecycle or media packets.
                        let metrics = packet.header.kind == .status && packet.header.message == "metrics"
                        if metrics {
                            try self.require(packet.payload.isEmpty && packet.header.footprintBytes > 0, "metrics packet carried content")
                            self.metricsPackets += 1
                            self.lastMetricsAt = ProcessInfo.processInfo.systemUptime
                            try self.require(self.metricsPackets <= 64, "metrics budget exceeded")
                        } else {
                            self.received += 1
                            try self.require(self.received <= 24 && self.packets.count < 4, "packet budget exceeded")
                            self.packets.append(packet)
                        }
                        let ack = try MirrorWire.encode(MirrorPacket(header: MirrorHeader(kind: .ack, token: self.token), payload: Data()))
                        connection.send(content: ack, completion: .contentProcessed { [weak self] error in
                            MainActor.assumeIsolated { if error != nil { self?.networkFailure = "ACK send failed" } }
                        })
                    }
                    if complete { self.closed = true }
                    else if error != nil { self.networkFailure = "receive failed" }
                    else { self.receive(connection) }
                } catch { self.networkFailure = (error as? ProbeFailure)?.reason ?? "wire parse failed" }
            }
        }
    }
    private func next(_ kind: MirrorKind) async throws -> MirrorPacket {
        let deadline = ProcessInfo.processInfo.systemUptime + 5
        while packets.isEmpty && ProcessInfo.processInfo.systemUptime < deadline { try await delay(0.02) }
        try require(!packets.isEmpty, "timed out awaiting \(kind.rawValue)")
        let packet = packets.removeFirst()
        try require(packet.header.kind == kind, "unexpected packet kind awaiting \(kind.rawValue)")
        // Give the actual sender time to process its ACK before invoking the next callback.
        try await delay(0.2)
        return packet
    }
    private func status(_ message: String) async throws {
        let packet = try await next(.status)
        try require(packet.header.message == message && packet.payload.isEmpty, "incorrect lifecycle status: \(message)")
    }
    /// The sender is stop-and-wait: a callback that lands while its periodic metrics packet awaits
    /// an ACK is dropped. Let any metrics exchange finish before invoking a one-shot callback.
    private func settle() async throws {
        while ProcessInfo.processInfo.systemUptime - lastMetricsAt < 0.1 { try await delay(0.02) }
    }
    /// Invokes a media callback; retried (same sample) only if a metrics exchange raced it.
    private func media(_ kind: MirrorKind, _ callback: () throws -> Void) async throws -> MirrorPacket {
        for _ in 0..<3 {
            try await settle()
            let metricsBefore = metricsPackets
            try callback()
            let deadline = ProcessInfo.processInfo.systemUptime + 0.6
            while packets.isEmpty && ProcessInfo.processInfo.systemUptime < deadline { try await delay(0.02) }
            if packets.isEmpty && metricsPackets != metricsBefore { continue }
            break
        }
        return try await next(kind)
    }
    private func silent(_ name: String, action: () throws -> Void) async throws {
        try require(packets.isEmpty, "unexpected pending packet before \(name)")
        let count = received
        // Repeat if a metrics exchange overlapped: silence must not come from a busy sender slot.
        for attempt in 0..<3 {
            try await settle()
            let metricsBefore = metricsPackets
            try action()
            try await delay(0.4)
            try require(received == count && packets.isEmpty, "\(name) emitted media")
            if metricsPackets == metricsBefore { break }
            try require(attempt < 2, "\(name) never observed without a metrics exchange")
        }
        rows.append(["case": name, "passed": true])
    }

    private func run() async {
        var failure: String?
        do {
            try start()
            let hello = try await next(.hello)
            try require(hello.payload.isEmpty, "hello payload must be empty")
            let omit = CommandLine.arguments.contains("--omit-orientation")
            // TL, TR, BL, BR: independently specified EXIF rotation oracle.
            let expected = [(1, [0, 1, 2, 3]), (3, [3, 2, 1, 0]), (6, [2, 0, 3, 1]), (8, [1, 3, 0, 2])]
            for (index, entry) in expected.enumerated() {
                let pts = Int64(1_000_000 + index * 250_000)
                let sample = try video(pts: pts, orientation: omit ? nil : entry.0)
                let packet = try await media(.video) { handler.processSampleBuffer(sample, with: .video) }
                try checkVideo(packet, orientation: entry.0, corners: entry.1, pts: pts)
                rows.append(["case": "EXIF\(entry.0)", "passed": true, "width": packet.header.width, "height": packet.header.height])
            }
            let audio = try pcm(pts: 2_125_000)
            try await silent("microphoneIgnored") { handler.processSampleBuffer(audio, with: .audioMic) }
            try checkAudio(try await media(.audio) { handler.processSampleBuffer(audio, with: .audioApp) }, pts: 2_125_000)
            rows.append(["case": "appPCM", "passed": true])
            try await settle()
            handler.broadcastPaused()
            try await status("pause")
            try await silent("pausedCallbacksIgnored") {
                handler.processSampleBuffer(try video(pts: 3_000_000, orientation: 6), with: .video)
                handler.processSampleBuffer(try pcm(pts: 3_000_000), with: .audioApp)
            }
            handler.broadcastResumed()
            try await status("resume")
            // Rewind proves resume resets the video PTS throttle and audio history.
            let rewound = try video(pts: 125_000, orientation: 8)
            try checkVideo(try await media(.video) { handler.processSampleBuffer(rewound, with: .video) }, orientation: 8, corners: [1, 3, 0, 2], pts: 125_000)
            let rewoundAudio = try pcm(pts: 250_000)
            try checkAudio(try await media(.audio) { handler.processSampleBuffer(rewoundAudio, with: .audioApp) }, pts: 250_000)
            rows.append(["case": "resumeVideoAndPCMWithRewoundPTS", "passed": true])
            handler.broadcastFinished()
            try await status("finished")
            let deadline = ProcessInfo.processInfo.systemUptime + 4
            while !closed && ProcessInfo.processInfo.systemUptime < deadline { try await delay(0.02) }
            try require(closed, "finished ACK did not close sender")
            try await silent("finishedCallbacksIgnored") { handler.processSampleBuffer(audio, with: .audioApp) }
            rows.append(["case": "finishedClosesTransport", "passed": true])
            try require(rows.count == 10, "case budget mismatch")
        } catch { failure = (error as? ProbeFailure)?.reason ?? "generated fixture setup failed" }
        handler.broadcastFinished()
        connection?.cancel(); listener?.cancel()
        if ownsEndpoint, let url = MirrorGroup.endpointURL(),
           let data = try? Data(contentsOf: url),
           let endpoint = try? JSONDecoder().decode(MirrorEndpoint.self, from: data), endpoint.token == token {
            do { try FileManager.default.removeItem(at: url) }
            catch { failure = failure ?? "endpoint cleanup failed" }
        }
        var result: [String: Any] = ["runID": runID, "allPassed": failure == nil, "results": rows,
            "scope": "generated samples via actual SampleHandler callbacks and loopback ACK receiver; no system capture, rendering or acoustic synchronization evidence"]
        if let failure { result["failure"] = failure }
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: documents.appendingPathComponent("results.json"), options: .atomic)
        }
    }

    private let colors: [[UInt8]] = [[240, 20, 20], [20, 230, 20], [20, 20, 240], [235, 225, 20]]
    private func video(pts: Int64, orientation: Int?) throws -> CMSampleBuffer {
        var pixel: CVPixelBuffer?
        try require(CVPixelBufferCreate(kCFAllocatorDefault, 160, 96, kCVPixelFormatType_32BGRA,
            [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pixel) == kCVReturnSuccess, "pixel allocation failed")
        guard let pixel else { throw ProbeFailure(reason: "pixel missing") }
        try require(CVPixelBufferLockBaseAddress(pixel, []) == kCVReturnSuccess, "pixel lock failed")
        guard let base = CVPixelBufferGetBaseAddress(pixel) else {
            CVPixelBufferUnlockBaseAddress(pixel, []); throw ProbeFailure(reason: "pixel address missing")
        }
        for y in 0..<96 { for x in 0..<160 {
            let rgb = colors[(y < 48 ? 0 : 2) + (x < 80 ? 0 : 1)]
            let ptr = base.advanced(by: y * CVPixelBufferGetBytesPerRow(pixel) + x * 4).assumingMemoryBound(to: UInt8.self)
            ptr[0] = rgb[2]; ptr[1] = rgb[1]; ptr[2] = rgb[0]; ptr[3] = 255
        } }
        CVPixelBufferUnlockBaseAddress(pixel, [])
        var format: CMVideoFormatDescription?
        try require(CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixel, formatDescriptionOut: &format) == noErr, "video format failed")
        guard let format else { throw ProbeFailure(reason: "video format missing") }
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 8), presentationTimeStamp: CMTime(value: pts, timescale: 1_000_000), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        try require(CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: pixel, formatDescription: format, sampleTiming: &timing, sampleBufferOut: &sample) == noErr, "video sample failed")
        guard let sample else { throw ProbeFailure(reason: "video sample missing") }
        if let orientation { CMSetAttachment(sample, key: RPVideoSampleOrientationKey as CFString, value: NSNumber(value: orientation), attachmentMode: kCMAttachmentMode_ShouldPropagate) }
        return sample
    }
    private func checkVideo(_ packet: MirrorPacket, orientation: Int, corners: [Int], pts: Int64) throws {
        let w = orientation >= 6 ? 96 : 160, h = orientation >= 6 ? 160 : 96
        try require(packet.header.width == w && packet.header.height == h && packet.header.ptsMicros == pts, "EXIF\(orientation) header dimensions/PTS mismatch")
        guard let source = CGImageSourceCreateWithData(packet.payload as CFData, nil),
              CGImageSourceGetCount(source) == 1,
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { throw ProbeFailure(reason: "JPEG decode failed") }
        try require(image.width == w && image.height == h, "EXIF\(orientation) JPEG dimensions mismatch")
        try OrientationPixelAudit.verifyReconstruction(packet.payload, orientation: orientation, expected: corners, width: w, height: h)
        var rgba = [UInt8](repeating: 0, count: w * h * 4)
        try rgba.withUnsafeMutableBytes { bytes in
            guard let context = CGContext(data: bytes.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue) else { throw ProbeFailure(reason: "JPEG bitmap context failed") }
            context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        let points = [(w / 4, h / 4), (3 * w / 4, h / 4), (w / 4, 3 * h / 4), (3 * w / 4, 3 * h / 4)]
        for (index, point) in points.enumerated() {
            let offset = (point.1 * w + point.0) * 4
            for channel in 0..<3 {
                try require(abs(Int(rgba[offset + channel]) - Int(colors[corners[index]][channel])) <= 45,
                    "EXIF\(orientation) corner \(index) color mismatch")
            }
        }
    }
    private func pcm(pts: Int64) throws -> CMSampleBuffer {
        var asbd = AudioStreamBasicDescription(mSampleRate: 48_000, mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked, mBytesPerPacket: 8,
            mFramesPerPacket: 1, mBytesPerFrame: 8, mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0)
        var format: CMAudioFormatDescription?
        try require(CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: &asbd, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &format) == noErr, "PCM format failed")
        var block: CMBlockBuffer?
        let values: [Float] = (0..<480).flatMap { _ in [Float(0.25), Float(-0.5)] }
        try require(CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: values.count * 4, blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0, dataLength: values.count * 4, flags: 0, blockBufferOut: &block) == noErr, "PCM allocation failed")
        guard let block, let format else { throw ProbeFailure(reason: "PCM format/block missing") }
        let copy = values.withUnsafeBytes { CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0, dataLength: $0.count) }
        try require(copy == noErr, "PCM copy failed")
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 48_000), presentationTimeStamp: CMTime(value: pts, timescale: 1_000_000), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        try require(CMSampleBufferCreateReady(allocator: kCFAllocatorDefault, dataBuffer: block, formatDescription: format, sampleCount: 480, sampleTimingEntryCount: 1, sampleTimingArray: &timing, sampleSizeEntryCount: 0, sampleSizeArray: nil, sampleBufferOut: &sample) == noErr, "PCM sample failed")
        guard let sample else { throw ProbeFailure(reason: "PCM sample missing") }
        return sample
    }
    private func checkAudio(_ packet: MirrorPacket, pts: Int64) throws {
        let h = packet.header
        try require(h.ptsMicros == pts && h.sampleRate == 48_000 && h.channels == 2 && h.frames == 480 && packet.payload.count == 3840, "PCM format/PTS/length mismatch")
        for index in 0..<960 {
            let offset = index * 4
            let bits = packet.payload[offset..<(offset + 4)].enumerated().reduce(UInt32(0)) { $0 | UInt32($1.element) << (8 * $1.offset) }
            let value = Float(bitPattern: bits)
            try require(value.isFinite && abs(value - (index % 2 == 0 ? 0.25 : -0.5)) < 0.0001, "PCM interleaved Float32 payload mismatch")
        }
    }
}

#endif

// This reproduces MirrorRenderer.makeVideo's JPEG -> BGRA CVPixelBuffer boundary without
// changing/accessing its private method. It does not prove AVSampleBufferDisplayLayer output.
private enum OrientationPixelAudit {
    static let colors: [[UInt8]] = [[240, 20, 20], [20, 230, 20], [20, 20, 240], [235, 225, 20]]
    static func check(_ value: Bool, _ reason: String) throws {
        if !value { throw ProbeFailure(reason: reason) }
    }
    static func pixel() throws -> CVPixelBuffer {
        var result: CVPixelBuffer?
        try check(CVPixelBufferCreate(kCFAllocatorDefault, 160, 96, kCVPixelFormatType_32BGRA,
            [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &result) == kCVReturnSuccess, "audit pixel allocation failed")
        guard let result else { throw ProbeFailure(reason: "audit pixel missing") }
        try check(CVPixelBufferLockBaseAddress(result, []) == kCVReturnSuccess, "audit pixel lock failed")
        defer { CVPixelBufferUnlockBaseAddress(result, []) }
        guard let base = CVPixelBufferGetBaseAddress(result) else { throw ProbeFailure(reason: "audit pixel address missing") }
        for y in 0..<96 { for x in 0..<160 {
            let rgb = colors[(y < 48 ? 0 : 2) + (x < 80 ? 0 : 1)]
            let p = base.advanced(by: y * CVPixelBufferGetBytesPerRow(result) + x * 4).assumingMemoryBound(to: UInt8.self)
            p[0] = rgb[2]; p[1] = rgb[1]; p[2] = rgb[0]; p[3] = 255
        } }
        return result
    }
    static func corners(_ image: CGImage) throws -> [Int] {
        let w = image.width, h = image.height
        var rgba = [UInt8](repeating: 0, count: w * h * 4)
        try rgba.withUnsafeMutableBytes { bytes in
            guard let context = CGContext(data: bytes.baseAddress, width: w, height: h, bitsPerComponent: 8,
                bytesPerRow: w * 4, space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue) else {
                throw ProbeFailure(reason: "audit RGBA context failed")
            }
            context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        return try [(w/4, h/4), (3*w/4, h/4), (w/4, 3*h/4), (3*w/4, 3*h/4)].map { x, y in
            let offset = (y * w + x) * 4
            guard let match = colors.firstIndex(where: { rgb in (0..<3).allSatisfy { abs(Int(rgba[offset + $0]) - Int(rgb[$0])) <= 45 } }) else {
                throw ProbeFailure(reason: "audit corner outside JPEG color tolerance")
            }
            return match
        }
    }
    /// Audit failures name the case, e.g. "EXIF3 audit JPEG corner oracle mismatch".
    static func verifyReconstruction(_ jpeg: Data, orientation: Int, expected: [Int], width: Int, height: Int) throws {
        do { try verifyReconstruction(jpeg, expected: expected, width: width, height: height) }
        catch let failure as ProbeFailure { throw ProbeFailure(reason: "EXIF\(orientation) \(failure.reason)") }
    }
    private static func verifyReconstruction(_ jpeg: Data, expected: [Int], width: Int, height: Int) throws {
        guard let source = CGImageSourceCreateWithData(jpeg as CFData, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { throw ProbeFailure(reason: "audit JPEG decode failed") }
        try check(image.width == width && image.height == height, "audit JPEG dimensions mismatch")
        let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
        try check((props?[kCGImagePropertyOrientation] as? Int ?? 1) == 1, "JPEG retains non-upright orientation metadata")
        try check(try corners(image) == expected, "audit JPEG corner oracle mismatch")
        var pixel: CVPixelBuffer?
        try check(CVPixelBufferCreate(kCFAllocatorDefault, width, height, kCVPixelFormatType_32BGRA,
            [kCVPixelBufferCGImageCompatibilityKey: true, kCVPixelBufferCGBitmapContextCompatibilityKey: true,
             kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pixel) == kCVReturnSuccess, "audit reconstruction allocation failed")
        guard let pixel else { throw ProbeFailure(reason: "audit reconstruction pixel missing") }
        try check(CVPixelBufferLockBaseAddress(pixel, []) == kCVReturnSuccess, "audit reconstruction lock failed")
        guard let context = CGContext(data: CVPixelBufferGetBaseAddress(pixel), width: width, height: height,
            bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(pixel), space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue) else {
            CVPixelBufferUnlockBaseAddress(pixel, []); throw ProbeFailure(reason: "audit BGRA context failed")
        }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        let base = CVPixelBufferGetBaseAddress(pixel)!.assumingMemoryBound(to: UInt8.self)
        for (i, point) in [(width/4, height/4), (3*width/4, height/4), (width/4, 3*height/4), (3*width/4, 3*height/4)].enumerated() {
            let offset = point.1 * CVPixelBufferGetBytesPerRow(pixel) + point.0 * 4
            for channel in 0..<3 {
                if abs(Int(base[offset + (2-channel)]) - Int(colors[expected[i]][channel])) > 45 {
                    CVPixelBufferUnlockBaseAddress(pixel, []); throw ProbeFailure(reason: "audit BGRA row/color mismatch")
                }
            }
        }
        CVPixelBufferUnlockBaseAddress(pixel, [])
        // Independently interpret the reconstructed memory as Core Video input once more.
        let reconstructed = CIImage(cvPixelBuffer: pixel)
        guard let roundtrip = CIContext(options: [.cacheIntermediates: false]).createCGImage(reconstructed, from: reconstructed.extent) else {
            throw ProbeFailure(reason: "audit CVPixelBuffer roundtrip failed")
        }
        try check(try corners(roundtrip) == expected, "audit CVPixelBuffer roundtrip changed orientation")
    }
}

#if os(macOS)
@main
private enum HostOrientationAudit {
    static func main() {
        do {
            let context = CIContext(options: [.cacheIntermediates: false])
            let pixels = try OrientationPixelAudit.pixel()
            var rows: [[String: Any]] = []
            let swap = CommandLine.arguments.contains("--swap-orientation")
            for (orientation, oracle) in [(1, [0, 1, 2, 3]), (3, [3, 2, 1, 0]), (6, [2, 0, 3, 1]), (8, [1, 3, 0, 2])] {
                let applied = swap && orientation == 6 ? 8 : swap && orientation == 8 ? 6 : orientation
                let image = CIImage(cvPixelBuffer: pixels).oriented(forExifOrientation: Int32(applied))
                let extent = image.extent
                let normalized = image.transformed(by: CGAffineTransform(translationX: -extent.minX, y: -extent.minY))
                guard let jpeg = context.jpegRepresentation(of: normalized, colorSpace: CGColorSpaceCreateDeviceRGB(),
                    options: [kCGImageDestinationLossyCompressionQuality as CIImageRepresentationOption: 0.55]) else {
                    throw ProbeFailure(reason: "audit JPEG encoding failed")
                }
                let w = orientation >= 6 ? 96 : 160, h = orientation >= 6 ? 160 : 96
                try OrientationPixelAudit.verifyReconstruction(jpeg, orientation: orientation, expected: oracle, width: w, height: h)
                if orientation == 6 || orientation == 8 {
                    let swapped = CIImage(cvPixelBuffer: pixels).oriented(forExifOrientation: Int32(orientation == 6 ? 8 : 6))
                    guard let cg = context.createCGImage(swapped, from: swapped.extent) else { throw ProbeFailure(reason: "swapped image failed") }
                    try OrientationPixelAudit.check(try OrientationPixelAudit.corners(cg) == Array(oracle.reversed()), "6/8 swap was not exactly 180 degrees")
                }
                rows.append(["EXIF": orientation, "passed": true, "JPEGAndReconstructedCVPixelBuffer": true,
                             "swap6And8Produces180Degrees": orientation == 6 || orientation == 8])
            }
            emit(["allPassed": true, "results": rows,
                  "scope": "Mac CoreImage/JPEG/BGRA reconstruction audit; generated pixels only; no ReplayKit callbacks, simulator, display layer or physical metadata evidence"])
        } catch {
            emit(["allPassed": false, "failure": (error as? ProbeFailure)?.reason ?? "host orientation audit failed"])
            exit(1)
        }
    }
    private static func emit(_ result: [String: Any]) {
        if let data = try? JSONSerialization.data(withJSONObject: result, options: [.sortedKeys]), let text = String(data: data, encoding: .utf8) { print(text) }
    }
}
#endif
