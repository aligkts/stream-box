import MediaPlayer
import Shared
import UIKit

/// Publishes what is playing to the system (lock screen, Control Center, the car's Now Playing
/// screen) and handles the system's playback buttons, including steering-wheel controls.
/// This runs whenever the app plays something, with or without the StreamBox car interface.
final class NowPlayingCenter {
    static let shared = NowPlayingCenter()

    private let logos = LogoLoader(targetSize: CGSize(width: 600, height: 600))
    private var subscription: Cancellable?
    private var artworkKey: String?

    private init() {}

    func start() {
        guard subscription == nil else { return }
        let commands = MPRemoteCommandCenter.shared()
        register(commands.playCommand) { CarPlayBridge.shared.session.resume() }
        register(commands.pauseCommand) { CarPlayBridge.shared.session.pause() }
        register(commands.togglePlayPauseCommand) { CarPlayBridge.shared.session.togglePlayPause() }
        register(commands.nextTrackCommand) { CarPlayBridge.shared.session.next() }
        register(commands.previousTrackCommand) { CarPlayBridge.shared.session.previous() }

        subscription = CarPlayBridge.shared.playback.observe { [weak self] snapshot in
            self?.render(snapshot)
        }
    }

    private func register(_ command: MPRemoteCommand, _ action: @escaping () -> Void) {
        command.addTarget { _ in
            action()
            return .success
        }
    }

    private func render(_ snapshot: CarNowPlaying) {
        let active = snapshot.state != "idle"
        let commands = MPRemoteCommandCenter.shared()
        commands.playCommand.isEnabled = active
        commands.pauseCommand.isEnabled = active
        commands.togglePlayPauseCommand.isEnabled = active
        commands.nextTrackCommand.isEnabled = snapshot.hasNext
        commands.previousTrackCommand.isEnabled = snapshot.hasPrevious

        let center = MPNowPlayingInfoCenter.default()
        guard active else {
            center.nowPlayingInfo = nil
            center.playbackState = .stopped
            artworkKey = nil
            return
        }

        var info = center.nowPlayingInfo ?? [:]
        info[MPMediaItemPropertyTitle] = snapshot.title ?? "StreamBox"
        info[MPMediaItemPropertyArtist] = snapshot.subtitle ?? ""
        info[MPNowPlayingInfoPropertyIsLiveStream] = true
        info[MPNowPlayingInfoPropertyPlaybackRate] = snapshot.state == "playing" ? 1.0 : 0.0

        let key = snapshot.channelId ?? snapshot.title ?? ""
        if key != artworkKey {
            artworkKey = key
            info[MPMediaItemPropertyArtwork] = nil
            logos.image(for: snapshot.logoUrl) { [weak self] image in
                guard let self, self.artworkKey == key, let image else { return }
                var current = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
                current[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                MPNowPlayingInfoCenter.default().nowPlayingInfo = current
            }
        }
        center.nowPlayingInfo = info
        center.playbackState = snapshot.state == "playing" ? .playing : .paused
    }
}
