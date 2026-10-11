import CarPlay
import Shared
import UIKit

@available(iOS 26.4, *)
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, CPSessionConfigurationDelegate {
    var interfaceController: CPInterfaceController?

    private var sessionConfiguration: CPSessionConfiguration?
    private var browser: CarPlayBrowser?
    private var nowPlaying: CarPlayNowPlaying?

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didConnect interfaceController: CPInterfaceController
    ) {
        self.interfaceController = interfaceController
        // The app can be launched straight onto the car display, before any phone UI exists.
        CarPlayBridge.shared.ensureStarted()

        let configuration = CPSessionConfiguration(delegate: self)
        sessionConfiguration = configuration
        let videoSupported = configuration.supportsVideoPlayback
        CarPlayBridge.shared.carConnected(videoSupported: videoSupported)

        let browser = CarPlayBrowser(interfaceController: interfaceController, videoSupported: videoSupported)
        browser.start()
        self.browser = browser

        let nowPlaying = CarPlayNowPlaying(interfaceController: interfaceController)
        nowPlaying.start()
        self.nowPlaying = nowPlaying
    }

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didDisconnectInterfaceController interfaceController: CPInterfaceController
    ) {
        browser?.stop()
        browser = nil
        nowPlaying?.stop()
        nowPlaying = nil
        sessionConfiguration = nil
        self.interfaceController = nil
        CarPlayBridge.shared.carDisconnected()
    }
}
