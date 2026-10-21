import AVFoundation
import Foundation
@main struct CaptionHostProbe {
    static func main() throws {
        let item = AVPlayerItem(url: URL(fileURLWithPath: "build/live-captions-media/spoken-video.mov"))
        let tap = CaptionAudioTap(); try tap.attach(to: item)
        let player = AVPlayer(playerItem: item); player.play()
        var count = 0
        let end = Date(timeIntervalSinceNow: 8)
        while Date() < end {
            RunLoop.current.run(until: Date(timeIntervalSinceNow: 0.05))
            while let buffer = tap.pop() { count += Int(buffer.frameLength) }
        }
        let position = player.currentTime().seconds
        tap.stop(); player.pause()
        print("PCM frames: \(count), position: \(position), mix detached: \(item.audioMix == nil)")
        guard count > 0, position > 3, item.audioMix == nil else { exit(1) }
    }
}
