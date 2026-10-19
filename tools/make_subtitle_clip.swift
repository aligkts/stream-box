// Generates the owned subtitle test media (P2.1). Content is generated, not captured.
//   subtitle-clip.mov       12 s, 640x360 H.264 + two tx3g subtitle tracks (eng, tur) in one alternate group.
//                           A cue starts every 2 s and lasts 1.5 s: "EN cue N" / "TR çğış N" (N = 1...6).
//   subtitle-clip.srt       UTF-8 SubRip, 6 cues "External N ğş" at the same times.
//   subtitle-clip-1254.srt  The same cues as Windows-1254 bytes (no BOM).
//   subtitle-clip.vtt       The same cues as WebVTT.
// It then re-opens the .mov and checks its legible media selection group, the cue samples and the text files.
// The movie's tx3g sample description is written as big-endian bytes: CMFormatDescriptionCreate with the
// kCMTextFormatDescriptionExtension_* dictionary makes AVAssetWriter fail (-11800/-12715, "invalid size").
//
// Usage: swift tools/make_subtitle_clip.swift [outDir]   (default build/subtitle-media)
import AVFoundation
import Foundation

let width = 640, height = 360, fps = 10, seconds = 12
let cueCount = 6, cueEvery = 2.0, cueLength = 1.5
let outDir = URL(fileURLWithPath: CommandLine.arguments.dropFirst().first ?? "build/subtitle-media", isDirectory: true)
let movie = outDir.appendingPathComponent("subtitle-clip.mov")

func fail(_ message: String) -> Never { FileHandle.standardError.write(Data("FAIL: \(message)\n".utf8)); exit(1) }

func cueStart(_ n: Int) -> Double { Double(n - 1) * cueEvery }
func englishCue(_ n: Int) -> String { "EN cue \(n)" }
func turkishCue(_ n: Int) -> String { "TR çğış \(n)" }
func externalCue(_ n: Int) -> String { "External \(n) ğş" }

try? FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)

// MARK: External text files

func timestamp(_ seconds: Double, separator: Character) -> String {
    let millis = Int((seconds * 1000).rounded())
    return String(format: "%02d:%02d:%02d%@%03d", millis / 3_600_000, millis / 60_000 % 60, millis / 1000 % 60,
                  String(separator), millis % 1000)
}
var srt = "", vtt = "WEBVTT\n\n"
for n in 1...cueCount {
    let start = cueStart(n), end = start + cueLength
    srt += "\(n)\n\(timestamp(start, separator: ",")) --> \(timestamp(end, separator: ","))\n\(externalCue(n))\n\n"
    vtt += "\(timestamp(start, separator: ".")) --> \(timestamp(end, separator: "."))\n\(externalCue(n))\n\n"
}
guard let srt1254 = srt.data(using: .windowsCP1254) else { fail("Windows-1254 encoding") }
for (name, data) in [("subtitle-clip.srt", Data(srt.utf8)), ("subtitle-clip-1254.srt", srt1254), ("subtitle-clip.vtt", Data(vtt.utf8))] {
    do { try data.write(to: outDir.appendingPathComponent(name)) } catch { fail("write \(name): \(error)") }
}

// MARK: Movie

try? FileManager.default.removeItem(at: movie)
guard let writer = try? AVAssetWriter(outputURL: movie, fileType: .mov) else { fail("cannot create writer") }
let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
    AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: width, AVVideoHeightKey: height,
    AVVideoCompressionPropertiesKey: [AVVideoMaxKeyFrameIntervalKey: fps, AVVideoAverageBitRateKey: 500_000]])
video.expectsMediaDataInRealTime = false
let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [
    kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
    kCVPixelBufferWidthKey as String: width, kCVPixelBufferHeightKey as String: height])

/// A QuickTime 'tx3g' sample description, big-endian: white 24 pt sans-serif, bottom-centred, transparent background.
func tx3gFormat() -> CMFormatDescription {
    var d = Data()
    func u8(_ v: UInt8) { d.append(v) }
    func u16(_ v: UInt16) { d.append(UInt8(v >> 8)); d.append(UInt8(v & 0xff)) }
    func u32(_ v: UInt32) { u16(UInt16(v >> 16)); u16(UInt16(v & 0xffff)) }
    let font = Array("Sans-Serif".utf8)
    u32(0); d.append(contentsOf: Array("tx3g".utf8))  // size patched below, type
    d.append(contentsOf: [UInt8](repeating: 0, count: 6)); u16(1)  // reserved, data reference index
    u32(0)                                    // display flags
    u8(1); u8(0xff)                           // horizontal centre, vertical bottom
    d.append(contentsOf: [0, 0, 0, 0])        // background RGBA
    u16(0); u16(0); u16(UInt16(height)); u16(UInt16(width)) // default text box top, left, bottom, right
    u16(0); u16(0); u16(1); u8(0); u8(24)     // style: start, end, font id, face, size
    d.append(contentsOf: [0xff, 0xff, 0xff, 0xff]) // text RGBA
    u32(UInt32(8 + 2 + 2 + 1 + font.count)); d.append(contentsOf: Array("ftab".utf8))
    u16(1); u16(1); u8(UInt8(font.count)); d.append(contentsOf: font)
    let size = UInt32(d.count)
    d.replaceSubrange(0..<4, with: [UInt8(size >> 24), UInt8(size >> 16 & 0xff), UInt8(size >> 8 & 0xff), UInt8(size & 0xff)])
    var format: CMFormatDescription?
    let status = d.withUnsafeBytes { raw in
        CMTextFormatDescriptionCreateFromBigEndianTextDescriptionData(allocator: kCFAllocatorDefault,
            bigEndianTextDescriptionData: raw.bindMemory(to: UInt8.self).baseAddress!, size: d.count,
            flavor: nil, mediaType: kCMMediaType_Subtitle, formatDescriptionOut: &format)
    }
    guard status == noErr, let format else { fail("tx3g format description (\(status))") }
    return format
}
let textFormat = tx3gFormat()

func subtitleInput(language: String) -> AVAssetWriterInput {
    let input = AVAssetWriterInput(mediaType: .subtitle, outputSettings: nil, sourceFormatHint: textFormat)
    input.languageCode = language
    input.expectsMediaDataInRealTime = false
    return input
}
let english = subtitleInput(language: "eng"), turkish = subtitleInput(language: "tur")
guard writer.canAdd(video), writer.canAdd(english), writer.canAdd(turkish) else { fail("cannot add inputs") }
writer.add(video); writer.add(english); writer.add(turkish)
let group = AVAssetWriterInputGroup(inputs: [english, turkish], defaultInput: nil)
guard writer.canAdd(group) else { fail("cannot add subtitle input group") }
writer.add(group)

/// A tx3g sample is a big-endian UInt16 byte count followed by the UTF-8 text; an empty sample clears the screen.
func textSample(_ text: String, start: Double, duration: Double) -> CMSampleBuffer {
    let utf8 = Array(text.utf8)
    var bytes = [UInt8(utf8.count >> 8), UInt8(utf8.count & 0xff)] + utf8
    var block: CMBlockBuffer?
    guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: bytes.count,
            blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0, dataLength: bytes.count,
            flags: 0, blockBufferOut: &block) == noErr, let block,
          CMBlockBufferReplaceDataBytes(with: &bytes, blockBuffer: block, offsetIntoDestination: 0, dataLength: bytes.count) == noErr
    else { fail("text block") }
    var timing = CMSampleTimingInfo(duration: CMTime(seconds: duration, preferredTimescale: 600),
                                    presentationTimeStamp: CMTime(seconds: start, preferredTimescale: 600), decodeTimeStamp: .invalid)
    var size = bytes.count
    var sample: CMSampleBuffer?
    guard CMSampleBufferCreate(allocator: kCFAllocatorDefault, dataBuffer: block, dataReady: true, makeDataReadyCallback: nil,
            refcon: nil, formatDescription: textFormat, sampleCount: 1, sampleTimingEntryCount: 1, sampleTimingArray: &timing,
            sampleSizeEntryCount: 1, sampleSizeArray: &size, sampleBufferOut: &sample) == noErr, let sample else { fail("text sample") }
    return sample
}

/// Cue, gap, cue, gap ... covering the whole clip.
func textSamples(_ cue: (Int) -> String) -> [CMSampleBuffer] {
    (1...cueCount).flatMap { n -> [CMSampleBuffer] in
        let start = cueStart(n)
        return [textSample(cue(n), start: start, duration: cueLength),
                textSample("", start: start + cueLength, duration: cueEvery - cueLength)]
    }
}

func videoFrame(_ frame: Int) -> CVPixelBuffer {
    guard let pool = adaptor.pixelBufferPool else { fail("pixel buffer pool") }
    var pixel: CVPixelBuffer?
    guard CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, pool, &pixel) == kCVReturnSuccess, let pixel else { fail("pixel buffer") }
    CVPixelBufferLockBaseAddress(pixel, [])
    // Dark blue-grey picture whose top band brightens once per second, so motion is visible.
    let rowBytes = CVPixelBufferGetBytesPerRow(pixel)
    let base = CVPixelBufferGetBaseAddress(pixel)!
    var background: [UInt8] = [0x40, 0x30, 0x28, 0xff]
    memset_pattern4(base, &background, rowBytes * height)
    let level = UInt8(0x40 + (frame % fps) * 0x14)
    var band: [UInt8] = [level, level, level, 0xff]
    memset_pattern4(base, &band, rowBytes * 24)
    CVPixelBufferUnlockBaseAddress(pixel, [])
    return pixel
}

guard writer.startWriting() else { fail("startWriting: \(String(describing: writer.error))") }
writer.startSession(atSourceTime: .zero)

// Each input pulls on its own queue, so the writer can interleave without one input starving another.
final class Feed: @unchecked Sendable {
    let input: AVAssetWriterInput
    let next: () -> Bool // appends one sample; false once finished
    init(_ input: AVAssetWriterInput, _ next: @escaping () -> Bool) { self.input = input; self.next = next }
}
var frame = 0
let englishSamples = textSamples(englishCue), turkishSamples = textSamples(turkishCue)
var englishIndex = 0, turkishIndex = 0
var appendFailed = false
let feeds = [
    Feed(video) {
        guard frame < fps * seconds else { return false }
        if !adaptor.append(videoFrame(frame), withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: CMTimeScale(fps))) { appendFailed = true; return false }
        frame += 1; return true
    },
    Feed(english) {
        guard englishIndex < englishSamples.count else { return false }
        if !english.append(englishSamples[englishIndex]) { appendFailed = true; return false }
        englishIndex += 1; return true
    },
    Feed(turkish) {
        guard turkishIndex < turkishSamples.count else { return false }
        if !turkish.append(turkishSamples[turkishIndex]) { appendFailed = true; return false }
        turkishIndex += 1; return true
    },
]
let done = DispatchGroup()
for (i, feed) in feeds.enumerated() {
    done.enter()
    var finished = false
    feed.input.requestMediaDataWhenReady(on: DispatchQueue(label: "feed\(i)")) {
        while !finished && feed.input.isReadyForMoreMediaData {
            if !feed.next() { finished = true; feed.input.markAsFinished(); done.leave() }
        }
    }
}
await withCheckedContinuation { (resume: CheckedContinuation<Void, Never>) in done.notify(queue: .global()) { resume.resume() } }
guard !appendFailed else { fail("append: \(String(describing: writer.error))") }
writer.endSession(atSourceTime: CMTime(value: CMTimeValue(seconds), timescale: 1))
await writer.finishWriting()
guard writer.status == .completed else { fail("finishWriting: \(String(describing: writer.error))") }

// MARK: Self-check

let asset = AVURLAsset(url: movie)
guard let duration = try? await asset.load(.duration), abs(CMTimeGetSeconds(duration) - Double(seconds)) < 0.2 else { fail("duration") }
guard let videoTrack = try? await asset.loadTracks(withMediaType: .video).first,
      let naturalSize = try? await videoTrack.load(.naturalSize), naturalSize == CGSize(width: width, height: height) else { fail("video track") }
guard let legible = try? await asset.loadMediaSelectionGroup(for: .legible) else { fail("no legible media selection group") }
// AVFoundation adds a synthesized "Forced" option per subtitle track; the app drops those, so the check does too.
let languages = legible.options.filter { !$0.hasMediaCharacteristic(.containsOnlyForcedSubtitles) }.map { option in
    option.extendedLanguageTag ?? option.locale?.language.languageCode?.identifier ?? "?"
}
guard languages.sorted() == ["en", "tr"] else { fail("legible options \(languages)") }

// Read the cue samples back and compare them with what was written.
guard let subtitleTracks = try? await asset.loadTracks(withMediaType: .subtitle), subtitleTracks.count == 2 else { fail("subtitle tracks") }
for track in subtitleTracks {
    guard let language = try? await track.load(.languageCode) else { fail("subtitle track language") }
    let expected = (1...cueCount).map(language == "tur" ? turkishCue : englishCue)
    guard let reader = try? AVAssetReader(asset: asset) else { fail("reader") }
    let output = AVAssetReaderTrackOutput(track: track, outputSettings: nil)
    reader.add(output)
    guard reader.startReading() else { fail("startReading \(String(describing: reader.error))") }
    var cues: [(Double, String)] = []
    while let sample = output.copyNextSampleBuffer() {
        guard let block = CMSampleBufferGetDataBuffer(sample) else { continue }
        var bytes = [UInt8](repeating: 0, count: CMBlockBufferGetDataLength(block))
        guard CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: bytes.count, destination: &bytes) == noErr, bytes.count >= 2 else { continue }
        let length = Int(bytes[0]) << 8 | Int(bytes[1])
        guard length > 0, bytes.count >= 2 + length else { continue }
        cues.append((CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample)), String(decoding: bytes[2..<(2 + length)], as: UTF8.self)))
    }
    guard cues.map(\.1) == expected else { fail("\(language) cue text mismatch (\(cues.count) cues)") }
    guard cues.enumerated().allSatisfy({ abs($0.element.0 - cueStart($0.offset + 1)) < 0.01 }) else { fail("\(language) cue times") }
}

// The Windows-1254 file must not be valid UTF-8, and must decode to the same text as the UTF-8 file.
guard String(data: srt1254, encoding: .utf8) == nil, String(data: srt1254, encoding: .windowsCP1254) == srt,
      srt1254.contains(0xF0), srt1254.contains(0xFE) else { fail("Windows-1254 file") }
guard vtt.hasPrefix("WEBVTT\n"), srt.components(separatedBy: " --> ").count == cueCount + 1 else { fail("text files") }

print("PASS legible options: \(languages.sorted().joined(separator: ", "))")
