#if DEBUG
import AVFoundation
import AVKit
import Combine
import UIKit

@MainActor
final class MirrorFloatingPreview: NSObject, ObservableObject,
    AVPictureInPictureControllerDelegate, AVPictureInPictureSampleBufferPlaybackDelegate {
    @Published private(set) var canStart = false
    @Published private(set) var message: String? = "Floating preview needs a received video frame."
    private var controller: AVPictureInPictureController?
    private var observation: NSKeyValueObservation?
    private var returningToInline = false
    private nonisolated let playbackState = MirrorPiPPlaybackState()
    private var stateSubscription: AnyCancellable?

    func configure() {
        guard controller == nil, AVPictureInPictureController.isPictureInPictureSupported() else { return }
        let source = AVPictureInPictureController.ContentSource(
            sampleBufferDisplayLayer: MirrorReceiver.shared.renderer.displayLayer, playbackDelegate: self)
        let controller = AVPictureInPictureController(contentSource: source)
        controller.delegate = self
        controller.requiresLinearPlayback = true
        controller.canStartPictureInPictureAutomaticallyFromInline = false
        self.controller = controller
        stateSubscription = MirrorReceiver.shared.$running.sink { [weak self] running in
            if !running { self?.controller?.stopPictureInPicture() }
            self?.playbackState.setRunning(running)
            self?.controller?.invalidatePlaybackState()
        }
        observation = controller.observe(\.isPictureInPicturePossible, options: [.initial, .new]) { [weak self] value, _ in
            let possible = value.isPictureInPicturePossible
            Task { @MainActor in self?.canStart = possible }
        }
    }

    func start() {
        guard let controller, controller.isPictureInPicturePossible else { return }
        returningToInline = false
        MirrorReceiver.shared.floatingPreviewActive = true
        message = "Starting floating preview"
        controller.startPictureInPicture()
    }

    func stop() {
        MirrorReceiver.shared.floatingPreviewActive = false
        controller?.stopPictureInPicture()
    }

    nonisolated func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        Task { @MainActor [weak self] in
            self?.message = "Floating preview is active. You can switch to a nonprotected app."
        }
    }

    nonisolated func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController,
                                    failedToStartPictureInPictureWithError error: Error) {
        Task { @MainActor [weak self] in
            MirrorReceiver.shared.floatingPreviewDidStop()
            self?.message = "Floating preview could not start. Keep the preview open and try again."
        }
    }

    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            MirrorReceiver.shared.floatingPreviewActive = false
            self.message = "Floating preview stopped"
            if UIApplication.shared.applicationState != .active && !self.returningToInline {
                MirrorReceiver.shared.stop()
            }
            self.returningToInline = false
        }
    }

    nonisolated func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController,
                                    restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completionHandler: @escaping (Bool) -> Void) {
        Task { @MainActor [weak self] in
            self?.returningToInline = true
            completionHandler(self != nil)
        }
    }

    nonisolated func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, setPlaying playing: Bool) {
        if !playing { Task { @MainActor in MirrorReceiver.shared.stop() } }
    }
    nonisolated func pictureInPictureControllerTimeRangeForPlayback(_ pictureInPictureController: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .zero, duration: .positiveInfinity)
    }
    nonisolated func pictureInPictureControllerIsPlaybackPaused(_ pictureInPictureController: AVPictureInPictureController) -> Bool {
        !playbackState.running
    }
    nonisolated func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}
    nonisolated func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController,
                                    skipByInterval skipInterval: CMTime, completion: @escaping () -> Void) { completion() }
}

/// AVKit can query its nonisolated playback delegate without accessing main-actor UI state.
private final class MirrorPiPPlaybackState: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false
    var running: Bool { lock.lock(); defer { lock.unlock() }; return value }
    func setRunning(_ running: Bool) { lock.lock(); value = running; lock.unlock() }
}
#endif
