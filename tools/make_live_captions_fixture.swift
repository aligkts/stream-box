import AVFoundation
import Foundation
let root = URL(fileURLWithPath: CommandLine.arguments.dropFirst().first ?? "build/live-captions-media", isDirectory: true)
let video = AVURLAsset(url: URL(fileURLWithPath: "build/subtitle-media/subtitle-clip.mov"))
let audio = AVURLAsset(url: root.appendingPathComponent("speech.aiff"))
let composition = AVMutableComposition()
let duration = CMTimeMinimum(video.duration, audio.duration)
try composition.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid)!.insertTimeRange(CMTimeRange(start: .zero, duration: duration), of: video.tracks(withMediaType: .video)[0], at: .zero)
try composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid)!.insertTimeRange(CMTimeRange(start: .zero, duration: duration), of: audio.tracks(withMediaType: .audio)[0], at: .zero)
let output = root.appendingPathComponent("spoken-video.mov")
try? FileManager.default.removeItem(at: output)
let exporter = AVAssetExportSession(asset: composition, presetName: AVAssetExportPresetHighestQuality)!
exporter.outputURL = output; exporter.outputFileType = .mov
var done = false
exporter.exportAsynchronously { done = true }
while !done { RunLoop.current.run(until: Date(timeIntervalSinceNow: 0.05)) }
guard exporter.status == .completed else { fatalError("Owned fixture export failed") }
print("Owned spoken video generated")
