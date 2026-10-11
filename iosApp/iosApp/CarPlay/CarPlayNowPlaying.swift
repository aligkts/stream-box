import CarPlay
import MediaPlayer
import Shared
import UIKit

/// Keeps the system Now Playing surface, the remote commands, and the playback error alert
/// in step with the shared playback session while a car is connected.
@available(iOS 26.4, *)
final class CarPlayNowPlaying {
    private let interfaceController: CPInterfaceController
    private let logos = CarPlayLogoLoader()
    private var subscription: Cancellable?
    private var commandTargets: [(MPRemoteCommand, Any)] = []
    private var lastState = "idle"
    private var artworkKey: String?
    private var alertVisible = false

    init(interfaceController: CPInterfaceController) {
        self.interfaceController = interfaceController
    }

    func start() {
        let session = CarPlayBridge.shared.session
        let center = MPRemoteCommandCenter.shared()
        register(center.playCommand) { session.resume() }
        register(center.pauseCommand) { session.pause() }
        register(center.togglePlayPauseCommand) { session.togglePlayPause() }
        register(center.nextTrackCommand) { session.next() }
        register(center.previousTrackCommand) { session.previous() }

        subscription = CarPlayBridge.shared.playback.observe { [weak self] snapshot in
            self?.render(snapshot)
        }
    }

    func stop() {
        subscription?.cancel()
        subscription = nil
        commandTargets.forEach { command, target in command.removeTarget(target) }
        commandTargets = []
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    private func register(_ command: MPRemoteCommand, _ action: @escaping () -> Void) {
        command.isEnabled = true
        let target = command.addTarget { _ in
            action()
            return .success
        }
        commandTargets.append((command, target))
    }

    private func render(_ snapshot: CarNowPlaying) {
        let center = MPRemoteCommandCenter.shared()
        center.nextTrackCommand.isEnabled = snapshot.hasNext
        center.previousTrackCommand.isEnabled = snapshot.hasPrevious

        if snapshot.state == "idle" {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            artworkKey = nil
        } else {
            var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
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
            MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        }
        MPNowPlayingInfoCenter.default().playbackState = snapshot.state == "playing" ? .playing
            : (snapshot.state == "idle" ? .stopped : .paused)

        if snapshot.state == "error", lastState != "error" {
            presentError()
        }
        lastState = snapshot.state
    }

    private func presentError() {
        guard !alertVisible else { return }
        alertVisible = true
        let dismiss: (_ leaveNowPlaying: Bool) -> Void = { [weak self] leaveNowPlaying in
            self?.interfaceController.dismissTemplate(animated: true) { _, _ in
                guard let self else { return }
                self.alertVisible = false
                // Nothing is playing after a failure, so do not strand the user on Now Playing.
                if leaveNowPlaying, self.interfaceController.topTemplate === CPNowPlayingTemplate.shared {
                    self.interfaceController.popTemplate(animated: true, completion: nil)
                }
            }
        }
        let retry = CPAlertAction(title: carString("error.retry"), style: .default) { _ in
            dismiss(false)
            CarPlayBridge.shared.session.retry()
        }
        let close = CPAlertAction(title: carString("error.close"), style: .cancel) { _ in dismiss(true) }
        // Some cars allow a single alert button; Close is the one that must always be there.
        let actions = CPAlertTemplate.maximumActionCount >= 2 ? [retry, close] : [close]
        let alert = CPAlertTemplate(titleVariants: [carString("error.title")], actions: actions)
        interfaceController.presentTemplate(alert, animated: true) { [weak self] presented, _ in
            if !presented { self?.alertVisible = false }
        }
    }
}
