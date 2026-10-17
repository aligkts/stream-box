import AVFoundation
import CoreGraphics
import CoreMedia
import CoreVideo
import ImageIO

/// Main-actor renderer with one shared presentation clock and no application-owned media queue.
/// Encoded payloads and reconstructed buffers live only for the duration of consumption/enqueue.
@MainActor
final class MirrorRenderer {
    let displayLayer = AVSampleBufferDisplayLayer()
    private(set) var hasVideo = false
    private(set) var videoDimensions = CGSize.zero
    /// Counts only media whose presentation interval has not elapsed; no samples are retained here.
    var queuedVideoCount: Int { let t = CMTimeGetSeconds(synchronizer.currentTime()); return videoEnds.filter { $0 > t }.count }
    var queuedAudioCount: Int { let t = CMTimeGetSeconds(synchronizer.currentTime()); return audioEnds.filter { $0 > t }.count }
    private let audioRenderer = AVSampleBufferAudioRenderer()
    private let synchronizer = AVSampleBufferRenderSynchronizer()
    private var origin: Int64?
    private var videoEnds: [Double] = []
    private var audioEnds: [Double] = []
    private let allowsAudio: Bool
    private var audioEnabled = false
    var audioOutputEnabled: Bool { audioEnabled }
    private let latency = 0.15
    private let maximumLead = 0.35

    init(allowsAudio: Bool = true) {
        self.allowsAudio = allowsAudio
        displayLayer.videoGravity = .resizeAspect
        audioRenderer.isMuted = true
        synchronizer.delaysRateChangeUntilHasSufficientMediaData = false
        synchronizer.addRenderer(displayLayer)
        synchronizer.addRenderer(audioRenderer)
    }

    func setAudioEnabled(_ enabled: Bool) {
        audioEnabled = enabled && allowsAudio
        audioRenderer.isMuted = !audioEnabled
        // Discard any queued sound when changing the user's audio choice.
        audioRenderer.flush()
        audioEnds.removeAll(keepingCapacity: true)
    }

    func flush() {
        synchronizer.setRate(0, time: .zero)
        displayLayer.flushAndRemoveImage()
        audioRenderer.flush()
        origin = nil
        hasVideo = false
        videoDimensions = .zero
        videoEnds.removeAll(keepingCapacity: true)
        audioEnds.removeAll(keepingCapacity: true)
        audioRenderer.isMuted = !audioEnabled
    }

    /// False means the bounded renderer discarded the packet, never that it queued a retry.
    @discardableResult
    func consume(_ packet: MirrorPacket) -> Bool {
        let header = packet.header
        guard header.kind == .video || header.kind == .audio,
              header.ptsMicros >= 0, header.ptsMicros <= Int64.max / 2 else { return false }
        if displayLayer.status == .failed || audioRenderer.status == .failed ||
            (origin != nil && synchronizer.rate == 0) { flush() }
        let first = origin == nil
        let base = origin ?? header.ptsMicros
        let seconds = Double(header.ptsMicros - base) / 1_000_000 + latency
        let current = first ? 0 : CMTimeGetSeconds(synchronizer.currentTime())
        guard current.isFinite, seconds >= max(0, current - 0.125),
              seconds <= current + maximumLead else { return false }
        videoEnds.removeAll { $0 <= current }
        audioEnds.removeAll { $0 <= current }
        let pts = CMTime(seconds: seconds, preferredTimescale: 1_000_000)
        let sample: CMSampleBuffer
        if header.kind == .video {
            guard videoEnds.count < 3, displayLayer.isReadyForMoreMediaData,
                  let video = makeVideo(packet, pts: pts) else { return false }
            sample = video
        } else {
            guard audioEnds.count < 12, audioRenderer.isReadyForMoreMediaData,
                  header.sampleRate.isFinite, header.sampleRate >= 8_000,
                  seconds + Double(header.frames) / header.sampleRate <= current + maximumLead,
                  let audio = makeAudio(packet, pts: pts) else { return false }
            sample = audio
        }
        if first {
            origin = base
            synchronizer.setRate(1, time: .zero)
        }
        if header.kind == .video {
            displayLayer.enqueue(sample)
            hasVideo = true
            videoDimensions = CGSize(width: header.width, height: header.height)
            videoEnds.append(seconds + 0.125)
        } else {
            audioRenderer.enqueue(sample)
            audioEnds.append(seconds + Double(header.frames) / header.sampleRate)
        }
        return true
    }

    private func makeVideo(_ packet: MirrorPacket, pts: CMTime) -> CMSampleBuffer? {
        let h = packet.header
        guard (1...640).contains(h.width), (1...640).contains(h.height),
              !packet.payload.isEmpty, packet.payload.count <= 1_048_576,
              let source = CGImageSourceCreateWithData(packet.payload as CFData,
                  [kCGImageSourceShouldCache: false] as CFDictionary),
              CGImageSourceGetType(source) as String? == "public.jpeg",
              CGImageSourceGetCount(source) == 1,
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int,
              let height = properties[kCGImagePropertyPixelHeight] as? Int,
              width == h.width, height == h.height,
              (properties[kCGImagePropertyOrientation] as? Int ?? 1) == 1,
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { return nil }
        // Inspect dimensions before allocating or decompressing: hostile JPEG metadata cannot
        // turn a <=1 MiB wire payload into an unbounded bitmap allocation.
        var pixel: CVPixelBuffer?
        guard CVPixelBufferCreate(kCFAllocatorDefault, width, height, kCVPixelFormatType_32BGRA,
                [kCVPixelBufferCGImageCompatibilityKey: true,
                 kCVPixelBufferCGBitmapContextCompatibilityKey: true,
                 kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pixel) == kCVReturnSuccess,
              let pixel else { return nil }
        guard CVPixelBufferLockBaseAddress(pixel, []) == kCVReturnSuccess else { return nil }
        let rendered: Bool
        if let context = CGContext(data: CVPixelBufferGetBaseAddress(pixel), width: width, height: height,
            bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(pixel),
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue) {
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            rendered = true
        } else { rendered = false }
        CVPixelBufferUnlockBaseAddress(pixel, [])
        guard rendered else { return nil }
        var format: CMVideoFormatDescription?
        guard CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault,
            imageBuffer: pixel, formatDescriptionOut: &format) == noErr, let format else { return nil }
        var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 8),
            presentationTimeStamp: pts, decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreateReadyWithImageBuffer(allocator: kCFAllocatorDefault,
            imageBuffer: pixel, formatDescription: format, sampleTiming: &timing,
            sampleBufferOut: &sample) == noErr else { return nil }
        return sample
    }

    private func makeAudio(_ packet: MirrorPacket, pts: CMTime) -> CMSampleBuffer? {
        let h = packet.header
        guard h.sampleRate.isFinite, (8_000...48_000).contains(h.sampleRate),
              (1...2).contains(h.channels), (1...8192).contains(h.frames),
              packet.payload.count == h.frames * h.channels * 4 else { return nil }
        let finite = packet.payload.withUnsafeBytes { raw in
            stride(from: 0, to: raw.count, by: 4).allSatisfy { offset in
                Float(bitPattern: UInt32(littleEndian: raw.loadUnaligned(fromByteOffset: offset, as: UInt32.self))).isFinite
            }
        }
        guard finite else { return nil }
        var description = AudioStreamBasicDescription(mSampleRate: h.sampleRate,
            mFormatID: kAudioFormatLinearPCM, mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked,
            mBytesPerPacket: UInt32(h.channels * 4), mFramesPerPacket: 1,
            mBytesPerFrame: UInt32(h.channels * 4), mChannelsPerFrame: UInt32(h.channels),
            mBitsPerChannel: 32, mReserved: 0)
        var format: CMAudioFormatDescription?
        guard CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: &description,
            layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil,
            formatDescriptionOut: &format) == noErr, let format else { return nil }
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil,
            blockLength: packet.payload.count, blockAllocator: kCFAllocatorDefault,
            customBlockSource: nil, offsetToData: 0, dataLength: packet.payload.count,
            flags: 0, blockBufferOut: &block) == kCMBlockBufferNoErr, let block else { return nil }
        let copied = packet.payload.withUnsafeBytes { raw in
            CMBlockBufferReplaceDataBytes(with: raw.baseAddress!, blockBuffer: block,
                offsetIntoDestination: 0, dataLength: raw.count)
        }
        guard copied == kCMBlockBufferNoErr else { return nil }
        var timing = CMSampleTimingInfo(duration: CMTime(seconds: 1 / h.sampleRate, preferredTimescale: 1_000_000_000),
            presentationTimeStamp: pts, decodeTimeStamp: .invalid)
        var size = h.channels * 4
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreateReady(allocator: kCFAllocatorDefault, dataBuffer: block,
            formatDescription: format, sampleCount: h.frames, sampleTimingEntryCount: 1,
            sampleTimingArray: &timing, sampleSizeEntryCount: 1, sampleSizeArray: &size,
            sampleBufferOut: &sample) == noErr else { return nil }
        return sample
    }
}
