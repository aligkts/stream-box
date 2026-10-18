import Combine
import Foundation
import UIKit
#if canImport(Shared)
import Shared
#endif

/// Production controller for mirroring the phone screen to the car window. It owns arming,
/// app lifecycle and the content-free status; capture and the car gate stay in `MirrorReceiver`.
/// Production never plays captured audio: the mirrored app keeps its own sound.
@MainActor
final class MirrorSession: ObservableObject {
    static let shared = MirrorSession()
    /// Without an authenticated broadcast within this time (e.g. the system sheet was cancelled),
    /// ownership is released so DLNA and the car window do not stay stuck waiting.
    static let armingTimeout: TimeInterval = 30
    /// A connected broadcast without a decoded frame for this long reports `noPicture`.
    static let noPictureTimeout: TimeInterval = 5

    @Published private(set) var status: MirrorStatus = .unavailable
    var onStatus: ((MirrorStatus) -> Void)?

    private struct Inputs: Equatable {
        var carConnected = false, running = false, failed = false, hasClient = false
        var paused = false, hasVideo = false, carOutputAllowed = false
    }

    private let receiver = MirrorReceiver.shared
    private var inputs = Inputs()
    private var armingInterval = MirrorSession.armingTimeout
    private var armingTimer: Timer?
    private var noPictureTimer: Timer?
    private var pictureOverdue = false
    private var subscription: AnyCancellable?
    private var lifecycleObservers: [NSObjectProtocol] = []

    private init() {
        // @Published emits before the property changes, so combine the emitted values
        // rather than reading the receiver back.
        subscription = Publishers.CombineLatest(
            Publishers.CombineLatest4(receiver.$carConnected, receiver.$running, receiver.$failed, receiver.$hasClient),
            Publishers.CombineLatest3(receiver.$paused, receiver.$hasVideo, receiver.$carOutputAllowed)
        ).sink { [weak self] first, second in
            MainActor.assumeIsolated {
                self?.update(Inputs(carConnected: first.0, running: first.1, failed: first.2, hasClient: first.3,
                                    paused: second.0, hasVideo: second.1, carOutputAllowed: second.2))
            }
        }
        lifecycleObservers = [
            NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification,
                object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.sceneDidBecomeActive() }
            },
            NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification,
                object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.sceneDidEnterBackground() }
            },
        ]
    }

    /// Called just before the system broadcast sheet opens. Takes car playback ownership and
    /// waits for the broadcast; releases it again after `armingTimeout` without one.
    func prepareForCar() {
        guard receiver.carConnected || receiver.running else { return }
        #if canImport(Shared)
        // A URL cast or channel and a screen broadcast must not compete for the car.
        CarPlayBridge.shared.session.stop()
        #endif
        receiver.selectCarOutput(true)
        receiver.start()
        receiver.setAudioEnabled(false)
        // A failed start must not keep the car (and DLNA suspension); `failed` stays reported.
        guard receiver.running else { receiver.selectCarOutput(false); return }
        if !receiver.hasClient { arm() }
    }

    func stop() {
        cancelArming()
        receiver.stop()
    }

    /// Ordinary playback (a channel, video or URL cast) started: it owns the car, so mirroring to
    /// the car stops. A receiver the car does not own is left alone.
    func ordinaryPlaybackStarted() {
        guard receiver.carSelected else { return }
        stop()
    }

    func sceneDidBecomeActive() { receiver.resumeFromBackground() }
    func sceneDidEnterBackground() { receiver.clearForBackground() }

    #if DEBUG
    func setArmingTimeoutForProbe(_ interval: TimeInterval) { armingInterval = interval }
    #endif

    private func arm() {
        armingTimer?.invalidate()
        armingTimer = Timer.scheduledTimer(withTimeInterval: armingInterval, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.armingTimer = nil
                if self.receiver.running && !self.receiver.hasClient { self.stop() }
            }
        }
    }

    private func cancelArming() {
        armingTimer?.invalidate(); armingTimer = nil
    }

    private func update(_ next: Inputs) {
        let previous = inputs
        inputs = next
        if next.failed && !previous.failed {
            // Transport failure after start. Deferred: publishing from inside this sink re-enters
            // the receiver's publishers.
            DispatchQueue.main.async { [weak self] in
                guard let self, self.inputs.failed, self.receiver.carSelected else { return }
                self.receiver.selectCarOutput(false)
            }
        }
        if next.hasClient || !next.running { cancelArming() }
        // A finished or dropped broadcast re-arms, so the car is not left waiting indefinitely.
        if previous.hasClient && !next.hasClient && next.running && receiver.carSelected { arm() }
        let awaitingPicture = next.running && next.hasClient && !next.hasVideo
        if !awaitingPicture {
            noPictureTimer?.invalidate(); noPictureTimer = nil
            pictureOverdue = false
        } else if noPictureTimer == nil && !pictureOverdue {
            noPictureTimer = Timer.scheduledTimer(withTimeInterval: Self.noPictureTimeout, repeats: false) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self else { return }
                    self.noPictureTimer = nil
                    self.pictureOverdue = true
                    self.publish()
                }
            }
        }
        publish()
    }

    private func publish() {
        let next = MirrorStatus.derive(
            carConnected: inputs.carConnected, running: inputs.running, failed: inputs.failed,
            hasClient: inputs.hasClient, paused: inputs.paused && inputs.hasClient,
            hasVideo: inputs.hasVideo, pictureOverdue: pictureOverdue, carOutputAllowed: inputs.carOutputAllowed)
        guard next != status else { return }
        status = next
        onStatus?(next)
    }
}
