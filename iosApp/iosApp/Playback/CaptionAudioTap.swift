import AVFoundation
import MediaToolbox
import Foundation

/// Eight preallocated slots. The render callback never waits for the consumer.
final class CaptionPCMQueue {
    private let lock = NSLock()
    private var slots: [AVAudioPCMBuffer]
    private var read = 0, write = 0, count = 0
    private var closed = false
    init(format: AVAudioFormat, maxFrames: AVAudioFrameCount) {
        slots = (0..<8).compactMap { _ in AVAudioPCMBuffer(pcmFormat: format, frameCapacity: maxFrames) }
    }
    @discardableResult func offer(_ source: UnsafeMutablePointer<AudioBufferList>, frames: AVAudioFrameCount) -> Bool {
        guard lock.try() else { return false }
        defer { lock.unlock() }
        guard !closed, slots.count == 8, count < slots.count, frames > 0,
              frames <= slots[write].frameCapacity else { return false }
        let buffer = slots[write]
        buffer.frameLength = frames
        let from = UnsafeMutableAudioBufferListPointer(source)
        let to = UnsafeMutableAudioBufferListPointer(buffer.mutableAudioBufferList)
        guard from.count == to.count else { return false }
        for index in 0..<from.count {
            guard from[index].mDataByteSize >= to[index].mDataByteSize,
                  let src = from[index].mData, let dst = to[index].mData else { return false }
            memcpy(dst, src, Int(to[index].mDataByteSize))
        }
        count += 1; write = (write + 1) % slots.count
        return true
    }
    func pop() -> AVAudioPCMBuffer? {
        lock.lock(); defer { lock.unlock() }
        guard !closed, count > 0 else { return nil }
        let source = slots[read]
        guard let copy = AVAudioPCMBuffer(pcmFormat: source.format, frameCapacity: source.frameLength) else { return nil }
        copy.frameLength = source.frameLength
        let from = UnsafeMutableAudioBufferListPointer(source.mutableAudioBufferList)
        let to = UnsafeMutableAudioBufferListPointer(copy.mutableAudioBufferList)
        for index in 0..<from.count { memcpy(to[index].mData!, from[index].mData!, Int(from[index].mDataByteSize)) }
        read = (read + 1) % slots.count; count -= 1
        return copy
    }
    func close() { lock.lock(); closed = true; count = 0; lock.unlock() }
}

private final class CaptionTapContext {
    let lock = NSLock()
    var queue: CaptionPCMQueue?
    var closed = false
    func prepare(_ description: UnsafePointer<AudioStreamBasicDescription>, frames: CMItemCount) {
        guard let format = AVAudioFormat(streamDescription: description), frames > 0, frames <= 65536 else { return }
        let next = CaptionPCMQueue(format: format, maxFrames: AVAudioFrameCount(frames))
        lock.lock(); defer { lock.unlock() }
        guard !closed else { next.close(); return }
        queue?.close(); queue = next
    }
    func process(_ list: UnsafeMutablePointer<AudioBufferList>, frames: CMItemCount) {
        guard frames > 0, frames <= 65536, lock.try() else { return }
        defer { lock.unlock() }
        guard !closed else { return }
        queue?.offer(list, frames: AVAudioFrameCount(frames))
    }
    func pop() -> AVAudioPCMBuffer? {
        lock.lock(); let current = closed ? nil : queue; lock.unlock()
        return current?.pop()
    }
    func close() {
        lock.lock(); closed = true; let current = queue; queue = nil; lock.unlock()
        current?.close()
    }
}

/// Owns only its own mix. The audio system owns the retained context until tap finalization.
final class CaptionAudioTap {
    enum Failure: Error { case unsupported, setup }
    private weak var item: AVPlayerItem?
    private let context = CaptionTapContext()
    private var mix: AVAudioMix?
    private var ownedTap: MTAudioProcessingTap?
    func attach(to item: AVPlayerItem) throws {
        guard mix == nil, let asset = item.asset as? AVURLAsset, asset.url.isFileURL,
              !asset.hasProtectedContent, item.audioMix == nil,
              let track = asset.tracks(withMediaType: .audio).first,
              asset.tracks(withMediaType: .audio).count == 1 else { throw Failure.unsupported }
        let retained = Unmanaged.passRetained(context)
        var callbacks = MTAudioProcessingTapCallbacks(version: kMTAudioProcessingTapCallbacksVersion_0,
            clientInfo: retained.toOpaque(), init: { _, info, storage in storage.pointee = info },
            finalize: { tap in Unmanaged<CaptionTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).release() },
            prepare: { tap, frames, format in
                Unmanaged<CaptionTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().prepare(format, frames: frames)
            }, unprepare: { _ in }, process: { tap, frames, flags, buffers, outputFrames, outputFlags in
                var range = CMTimeRange.invalid
                let status = MTAudioProcessingTapGetSourceAudio(tap, frames, buffers, outputFlags, &range, outputFrames)
                guard status == noErr else { outputFrames.pointee = 0; return }
                Unmanaged<CaptionTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().process(buffers, frames: outputFrames.pointee)
            })
        var tap: MTAudioProcessingTap?
        let status = MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks, kMTAudioProcessingTapCreationFlag_PostEffects, &tap)
        guard status == noErr, let tap else { retained.release(); throw Failure.setup }
        let parameters = AVMutableAudioMixInputParameters(track: track)
        parameters.audioTapProcessor = tap
        let mix = AVMutableAudioMix(); mix.inputParameters = [parameters]
        self.item = item; self.mix = mix; self.ownedTap = tap; item.audioMix = mix
    }
    func pop() -> AVAudioPCMBuffer? { context.pop() }
    func stop() {
        context.close()
        // audioMix is a copy property; identify our unique tap, not the copied mix object.
        if let ownedTap, let current = item?.audioMix, current.inputParameters.count == 1,
           current.inputParameters.first?.audioTapProcessor === ownedTap { item?.audioMix = nil }
        mix = nil; ownedTap = nil; item = nil
    }
    deinit { stop() }
}
