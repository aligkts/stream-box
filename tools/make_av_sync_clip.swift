// Generates the owned A/V sync clip for the physical mirroring test (P1.9):
// 60 s, 1280x720, 30 fps H.264 + 48 kHz mono AAC MP4. Black picture; exactly one full-white frame
// and a 1 kHz, 50 ms beep starting at each whole second. Play it in the mirrored app, film the car
// screen and speaker together and read the flash-to-beep offset. Content is generated, not captured.
//
// Usage: swift tools/make_av_sync_clip.swift [output.mp4]   (default build/av-sync-clip.mp4)
import AVFoundation
import Foundation

let width = 1280, height = 720, fps = 30, seconds = 60
let sampleRate = 48_000, beepHz = 1_000.0, beepSamples = 2_400 // 50 ms
let output = URL(fileURLWithPath: CommandLine.arguments.dropFirst().first ?? "build/av-sync-clip.mp4")

func fail(_ message: String) -> Never { FileHandle.standardError.write(Data("FAIL: \(message)\n".utf8)); exit(1) }

try? FileManager.default.createDirectory(at: output.deletingLastPathComponent(), withIntermediateDirectories: true)
try? FileManager.default.removeItem(at: output)
guard let writer = try? AVAssetWriter(outputURL: output, fileType: .mp4) else { fail("cannot create writer") }
let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
    AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: width, AVVideoHeightKey: height,
    AVVideoCompressionPropertiesKey: [AVVideoMaxKeyFrameIntervalKey: fps, AVVideoAverageBitRateKey: 2_000_000,
                                      AVVideoAllowFrameReorderingKey: false]])
let audio = AVAssetWriterInput(mediaType: .audio, outputSettings: [
    AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: sampleRate, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 128_000])
video.expectsMediaDataInRealTime = false; audio.expectsMediaDataInRealTime = false
let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [
    kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
    kCVPixelBufferWidthKey as String: width, kCVPixelBufferHeightKey as String: height])
guard writer.canAdd(video), writer.canAdd(audio) else { fail("cannot add inputs") }
writer.add(video); writer.add(audio)
guard writer.startWriting() else { fail("startWriting: \(String(describing: writer.error))") }
writer.startSession(atSourceTime: .zero)

func waitReady(_ input: AVAssetWriterInput) {
    while !input.isReadyForMoreMediaData {
        guard writer.status == .writing else { fail("writer stopped: \(String(describing: writer.error))") }
        usleep(1_000)
    }
}

var asbd = AudioStreamBasicDescription(mSampleRate: Double(sampleRate), mFormatID: kAudioFormatLinearPCM,
    mFormatFlags: kLinearPCMFormatFlagIsSignedInteger | kLinearPCMFormatFlagIsPacked, mBytesPerPacket: 2,
    mFramesPerPacket: 1, mBytesPerFrame: 2, mChannelsPerFrame: 1, mBitsPerChannel: 16, mReserved: 0)
var audioFormat: CMAudioFormatDescription?
guard CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: &asbd, layoutSize: 0, layout: nil,
        magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &audioFormat) == noErr,
      let audioFormat else { fail("audio format") }

func audioChunk(start: Int, count: Int) -> CMSampleBuffer {
    var pcm = [Int16](repeating: 0, count: count)
    for i in 0..<count {
        let n = start + i, inSecond = n % sampleRate
        if inSecond < beepSamples {
            pcm[i] = Int16(sin(2 * Double.pi * beepHz * Double(inSecond) / Double(sampleRate)) * 0.6 * Double(Int16.max))
        }
    }
    var block: CMBlockBuffer?
    guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: count * 2,
            blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0, dataLength: count * 2,
            flags: 0, blockBufferOut: &block) == noErr, let block else { fail("audio block") }
    _ = pcm.withUnsafeBytes { CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0, dataLength: count * 2) }
    var sample: CMSampleBuffer?
    guard CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: kCFAllocatorDefault, dataBuffer: block,
            formatDescription: audioFormat, sampleCount: count,
            presentationTimeStamp: CMTime(value: CMTimeValue(start), timescale: CMTimeScale(sampleRate)),
            packetDescriptions: nil, sampleBufferOut: &sample) == noErr, let sample else { fail("audio sample") }
    return sample
}

let totalFrames = fps * seconds, totalSamples = sampleRate * seconds
let samplesPerFrame = sampleRate / fps
var writtenSamples = 0
for frame in 0..<totalFrames {
    // Interleave: audio up to the end of this video frame, then the frame itself.
    let audioTarget = min(totalSamples, (frame + 1) * samplesPerFrame)
    while writtenSamples < audioTarget {
        let count = min(1_024, audioTarget - writtenSamples)
        waitReady(audio)
        guard audio.append(audioChunk(start: writtenSamples, count: count)) else { fail("audio append: \(String(describing: writer.error))") }
        writtenSamples += count
    }
    guard let pool = adaptor.pixelBufferPool else { fail("pixel buffer pool") }
    var pixel: CVPixelBuffer?
    guard CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, pool, &pixel) == kCVReturnSuccess, let pixel else { fail("pixel buffer") }
    CVPixelBufferLockBaseAddress(pixel, [])
    // Opaque BGRA: white on whole seconds, black otherwise.
    var pattern: [UInt8] = frame % fps == 0 ? [0xff, 0xff, 0xff, 0xff] : [0x00, 0x00, 0x00, 0xff]
    memset_pattern4(CVPixelBufferGetBaseAddress(pixel)!, &pattern, CVPixelBufferGetBytesPerRow(pixel) * height)
    CVPixelBufferUnlockBaseAddress(pixel, [])
    waitReady(video)
    guard adaptor.append(pixel, withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: CMTimeScale(fps))) else {
        fail("video append: \(String(describing: writer.error))")
    }
}
video.markAsFinished(); audio.markAsFinished()
writer.endSession(atSourceTime: CMTime(value: CMTimeValue(seconds), timescale: 1))
await writer.finishWriting()
guard writer.status == .completed else { fail("finishWriting: \(String(describing: writer.error))") }

// Self-check: decode the file and confirm the flash frames and beep onsets land on whole seconds.
let asset = AVURLAsset(url: output)
guard let loadedDuration = try? await asset.load(.duration) else { fail("duration load") }
let duration = CMTimeGetSeconds(loadedDuration)
guard abs(duration - Double(seconds)) < 0.1 else { fail("duration \(duration)") }
guard let videoTrack = try? await asset.loadTracks(withMediaType: .video).first,
      let audioTrack = try? await asset.loadTracks(withMediaType: .audio).first,
      let naturalSize = try? await videoTrack.load(.naturalSize),
      naturalSize == CGSize(width: width, height: height) else { fail("tracks") }
guard let reader = try? AVAssetReader(asset: asset) else { fail("reader") }
let videoOut = AVAssetReaderTrackOutput(track: videoTrack, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
let audioOut = AVAssetReaderTrackOutput(track: audioTrack, outputSettings: [AVFormatIDKey: kAudioFormatLinearPCM,
    AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false, AVLinearPCMIsBigEndianKey: false, AVLinearPCMIsNonInterleaved: false])
reader.add(videoOut); reader.add(audioOut)
guard reader.startReading() else { fail("startReading") }
var flashes: [Double] = []
while let sample = videoOut.copyNextSampleBuffer() {
    guard let pixel = CMSampleBufferGetImageBuffer(sample) else { continue }
    CVPixelBufferLockBaseAddress(pixel, .readOnly)
    let base = CVPixelBufferGetBaseAddress(pixel)!.assumingMemoryBound(to: UInt8.self)
    let center = base[(height / 2) * CVPixelBufferGetBytesPerRow(pixel) + (width / 2) * 4]
    CVPixelBufferUnlockBaseAddress(pixel, .readOnly)
    if center > 200 { flashes.append(CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample))) }
}
var onsets: [Double] = []
var lastLoud = -1.0
while let sample = audioOut.copyNextSampleBuffer() {
    guard let block = CMSampleBufferGetDataBuffer(sample) else { continue }
    let start = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample))
    var length = 0; var pointer: UnsafeMutablePointer<CChar>?
    guard CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &length, dataPointerOut: &pointer) == noErr,
          let pointer else { continue }
    pointer.withMemoryRebound(to: Int16.self, capacity: length / 2) { pcm in
        for i in 0..<(length / 2) where abs(Int(pcm[i])) > 3_000 {
            let t = start + Double(i) / Double(sampleRate)
            if t - lastLoud > 0.5 { onsets.append(t) }
            lastLoud = t
        }
    }
}
guard flashes.count == seconds, flashes.enumerated().allSatisfy({ abs($0.element - Double($0.offset)) < 0.001 }) else {
    fail("flash frames \(flashes.prefix(5)) count \(flashes.count)")
}
guard onsets.count == seconds else { fail("beep onsets count \(onsets.count): \(onsets.prefix(5))") }
let worst = onsets.enumerated().map { abs($0.element - Double($0.offset)) }.max() ?? 1
guard worst < 0.002 else { fail("beep onset offset \(worst * 1000) ms: \(onsets.prefix(5))") }
print(String(format: "PASS: %@ — %d s, %dx%d H.264/AAC, %d flashes on whole seconds, %d beeps (worst onset %.2f ms)",
             output.path, seconds, width, height, flashes.count, onsets.count, worst * 1000))
