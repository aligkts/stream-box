// Foundation-only policy probe: compile alongside MirrorWire.swift and MirrorReceiver.swift.
// With an iOS harness, also call MirrorReceiverProbe.rendererChecks() on the main actor.
import Foundation
#if canImport(UIKit) || MIRROR_RENDERER_PROBE
import AVFoundation
import CoreGraphics
import ImageIO
#endif

@main
struct MirrorReceiverProbe {
    static func packet(_ kind: MirrorKind, pts: Int64 = 0, payload: Data = Data(),
                       width: Int = 0, height: Int = 0, frames: Int = 0,
                       channels: Int = 0, rate: Double = 0, message: String? = nil,
                       token: String = "test-token") -> MirrorPacket {
        var header = MirrorHeader(kind: kind)
        header.token = token
        header.ptsMicros = pts
        header.width = width
        header.height = height
        header.frames = frames
        header.channels = channels
        header.sampleRate = rate
        header.message = message
        return MirrorPacket(header: header, payload: payload)
    }

    @MainActor static func main() throws {
        var checks = 0
        func rejects(_ packet: MirrorPacket, policy: MirrorReceivePolicy = MirrorReceivePolicy()) {
            var copy = policy
            do {
                _ = try copy.consume(packet, token: "test-token", now: 10)
                fatalError("Invalid packet accepted")
            } catch { checks += 1 }
        }
        let video = packet(.video, pts: 1_000_000, payload: Data([0xff, 0xd8, 0xff, 0xd9]), width: 2, height: 2)
        rejects(video)
        rejects(packet(.hello, token: "wrong"))
        rejects(packet(.hello, payload: Data([1])))
        var policy = MirrorReceivePolicy()
        _ = try policy.consume(packet(.hello), token: "test-token", now: 10)
        rejects(packet(.hello), policy: policy)
        _ = try policy.consume(video, token: "test-token", now: 10)
        rejects(video, policy: policy) // Replayed timestamp.
        rejects(packet(.video, pts: 1_010_000, payload: video.payload, width: 2, height: 2), policy: policy)
        rejects(packet(.video, pts: 1_125_000, payload: video.payload, width: 641, height: 2), policy: policy)
        rejects(packet(.video, pts: Int64.max, payload: video.payload, width: 2, height: 2), policy: policy)
        rejects(packet(.audio, pts: 1_000_000, payload: Data(count: 4), frames: 8193, channels: 1, rate: 48000), policy: policy)
        rejects(packet(.audio, pts: 1_000_000, payload: Data(count: 8), frames: 1, channels: 3, rate: 48000), policy: policy)
        rejects(packet(.audio, pts: 1_000_000, payload: Data(count: 8), frames: 1, channels: 2, rate: .nan), policy: policy)
        rejects(packet(.status, message: "unknown"), policy: policy)
        rejects(packet(.ack), policy: policy)
        // Content-free sender metrics: accepted with a footprint, rejected when negative or with payload.
        var metricsHeader = packet(.status, message: "metrics"); metricsHeader.header.footprintBytes = 20_000_000
        if case .metrics = try policy.consume(metricsHeader, token: "test-token", now: 10) { checks += 1 }
        else { fatalError("Metrics status was not accepted") }
        var negativeFootprint = metricsHeader; negativeFootprint.header.footprintBytes = -1
        rejects(negativeFootprint, policy: policy)
        rejects(packet(.status, payload: Data([1]), message: "metrics"), policy: policy)
        _ = try policy.consume(packet(.audio, pts: 1_000_000, payload: Data(count: 3840), frames: 480, channels: 2, rate: 48000), token: "test-token", now: 10)
        rejects(packet(.audio, pts: 1_001_000, payload: Data(count: 3840), frames: 480, channels: 2, rate: 48000), policy: policy)
        // Host suspension: stale media is discarded with ACK semantics, then current samples recover.
        if case .dropped = try policy.consume(packet(.video, pts: 1_125_000, payload: video.payload, width: 2, height: 2), token: "test-token", now: 20) { checks += 1 }
        else { fatalError("Suspended stale media was accepted") }
        _ = try policy.consume(packet(.video, pts: 11_000_000, payload: video.payload, width: 2, height: 2), token: "test-token", now: 20)
        // Malformed metadata remains invalid even when timestamps would otherwise be stale.
        rejects(packet(.video, pts: 1_125_000, payload: video.payload, width: 9999, height: 2), policy: policy)
        policy.resetTiming()
        _ = try policy.consume(packet(.video, pts: 11_125_000, payload: video.payload, width: 2, height: 2), token: "test-token", now: 20)
        _ = try policy.consume(packet(.status, message: "pause"), token: "test-token", now: 10)
        rejects(video, policy: policy)
        _ = try policy.consume(packet(.status, message: "resume"), token: "test-token", now: 20)
        _ = try policy.consume(packet(.video, pts: 21_000_000, payload: video.payload, width: 2, height: 2), token: "test-token", now: 30)
        _ = try policy.consume(packet(.status, message: "finished"), token: "test-token", now: 20)
        rejects(video, policy: policy)
        print("Mirror receive policy: \(checks) rejection/discard checks and valid hello/video/audio/pause/resume/finished passed")
        #if MIRROR_RENDERER_PROBE
        try rendererChecks()
        #endif
    }

    #if canImport(UIKit) || MIRROR_RENDERER_PROBE
    @MainActor static func rendererChecks() throws {
        let renderer = MirrorRenderer()
        let bitmap = CGContext(data: nil, width: 2, height: 2, bitsPerComponent: 8,
            bytesPerRow: 8, space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        bitmap.setFillColor(CGColor(red: 1, green: 0, blue: 0, alpha: 1))
        bitmap.fill(CGRect(x: 0, y: 0, width: 2, height: 2))
        let encoded = NSMutableData()
        let destination = CGImageDestinationCreateWithData(encoded, "public.jpeg" as CFString, 1, nil)!
        CGImageDestinationAddImage(destination, bitmap.makeImage()!, nil)
        precondition(CGImageDestinationFinalize(destination))
        let jpeg = encoded as Data
        precondition(renderer.consume(packet(.video, pts: 1_000_000, payload: jpeg, width: 2, height: 2)))
        precondition(!renderer.consume(packet(.video, pts: 1_125_000, payload: jpeg, width: 3, height: 2)))
        precondition(renderer.consume(packet(.audio, pts: 1_000_000, payload: Data(count: 3840), frames: 480, channels: 2, rate: 48000)))
        precondition(!renderer.consume(packet(.audio, pts: 1_010_000,
            payload: Data([0, 0, 192, 127]), frames: 1, channels: 1, rate: 48000))) // NaN.
        precondition(!renderer.consume(packet(.video, pts: 10_000_000, payload: jpeg, width: 2, height: 2)))
        renderer.setAudioEnabled(true)
        renderer.setAudioEnabled(false)
        renderer.flush()
        precondition(renderer.consume(packet(.video, pts: 0, payload: jpeg, width: 2, height: 2)))
        renderer.flush()
        print("Mirror renderer: upright JPEG/PCM reconstruction, dimensions, NaN, lead bound, mute and flush/re-anchor passed")
    }
    #endif
}
