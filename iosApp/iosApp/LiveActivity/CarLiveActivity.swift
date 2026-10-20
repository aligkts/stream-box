import ActivityKit
import CarPlay
import Foundation
import UIKit
import Shared

/// Keeps a Live Activity up while something plays on the car, so the passenger can switch apps
/// and still see what is on the car screen. Ends when playback stops or the car disconnects.
@available(iOS 16.2, *)
final class CarLiveActivity {
    static let shared = CarLiveActivity()

    private var activity: Activity<CarPlaybackAttributes>?
    private var subscription: Cancellable?
    private var lastState: CarPlaybackAttributes.ContentState?

    func start() {
        guard subscription == nil else { return }
        subscription = CarPlayBridge.shared.playback.observe { [weak self] snapshot in
            self?.update(with: snapshot)
        }
    }

    func stop() {
        subscription?.cancel()
        subscription = nil
        end()
    }

    private func update(with snapshot: CarNowPlaying) {
        guard snapshot.state != "idle", let title = snapshot.title, !title.isEmpty else {
            end()
            return
        }
        let state = CarPlaybackAttributes.ContentState(
            title: title,
            kind: (snapshot.isLocalVideo || snapshot.isBrowser) ? "video" : (snapshot.isExternal ? "cast" : "channel"),
            isPlaying: snapshot.state == "playing" || snapshot.state == "buffering"
        )
        guard state != lastState else { return }
        lastState = state
        let content = ActivityContent(state: state, staleDate: nil)
        if let activity {
            Task { await activity.update(content) }
        } else if ActivityAuthorizationInfo().areActivitiesEnabled {
            activity = try? Activity.request(attributes: CarPlaybackAttributes(), content: content, pushType: nil)
        }
    }

    /// Ends every StreamBox Live Activity at once, including cards left over from an earlier process,
    /// whose buttons would otherwise do nothing.
    func endAll() {
        end()
        for leftover in Activity<CarPlaybackAttributes>.activities {
            Task { await leftover.end(nil, dismissalPolicy: .immediate) }
        }
    }

    /// At launch: with no car scene connected nothing can drive a card, so any leftover is ended.
    func endLeftoversIfNoCar() {
        let carConnected = UIApplication.shared.connectedScenes.contains { scene in
            scene.session.role == CarWindowSceneDelegate.role || scene is CPTemplateApplicationScene
        }
        if !carConnected { endAll() }
    }

    private func end() {
        lastState = nil
        guard let ending = activity else { return }
        activity = nil
        Task { await ending.end(nil, dismissalPolicy: .immediate) }
    }
}
