import CarPlay
import Shared
import UIKit

/// Shows the playback error alert on the car display. Now Playing metadata and the remote
/// commands are handled app-wide by `NowPlayingCenter`.
@available(iOS 26.4, *)
final class CarPlayNowPlaying {
    private let interfaceController: CPInterfaceController
    private var subscription: Cancellable?
    private var lastState = "idle"
    private var alertVisible = false

    init(interfaceController: CPInterfaceController) {
        self.interfaceController = interfaceController
    }

    func start() {
        subscription = CarPlayBridge.shared.playback.observe { [weak self] snapshot in
            guard let self else { return }
            if snapshot.state == "error", self.lastState != "error" {
                self.presentError()
            }
            self.lastState = snapshot.state
        }
    }

    func stop() {
        subscription?.cancel()
        subscription = nil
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
