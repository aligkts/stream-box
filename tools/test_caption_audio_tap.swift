import AVFoundation
import Foundation

@main struct CaptionTapTests {
    static func main() {
        let format = AVAudioFormat(standardFormatWithSampleRate: 16000, channels: 1)!
        let queue = CaptionPCMQueue(format: format, maxFrames: 32)
        let source = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 64)!
        source.frameLength = 32
        for index in 0..<8 {
            source.floatChannelData![0][0] = Float(index + 1)
            assert(queue.offer(source.mutableAudioBufferList, frames: 32))
            assert(source.floatChannelData![0][0] == Float(index + 1))
        }
        assert(!queue.offer(source.mutableAudioBufferList, frames: 32))
        for index in 0..<8 {
            let buffer = queue.pop()!
            withExtendedLifetime(buffer) { assert(buffer.floatChannelData![0][0] == Float(index + 1)) }
        }
        assert(queue.pop() == nil)
        assert(!queue.offer(source.mutableAudioBufferList, frames: 64))
        queue.close()
        assert(!queue.offer(source.mutableAudioBufferList, frames: 32))
        assert(queue.pop() == nil)
        print("PASS: capacity, FIFO, overflow, frame bound, source preservation, close")
    }
}
