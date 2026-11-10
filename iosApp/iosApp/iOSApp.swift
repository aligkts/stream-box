import CarPlay
import SwiftUI
import UIKit
import AVFoundation
import Shared

class AppDelegate: NSObject, UIApplicationDelegate {
    private var orientationObserver: NSObjectProtocol?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        configurePlaybackAudioSession()
        VLCBackend.install()
        LiveCaptionsService.install()
        // Dependencies must exist before anything can play, whichever scene launched the app.
        CarPlayBridge.shared.ensureStarted()
        NowPlayingCenter.shared.start()
        // Live Activity buttons (iOS 17+) run in the app process and land here.
        LiveActivityControl.handler = { command in
            switch command {
            case .setPlaying(let playing):
                // Nothing loaded: the card is stale (e.g. left from an earlier process), so it goes away.
                if !CarPlayBridge.shared.liveActivitySetPlaying(playing: playing) {
                    if #available(iOS 16.2, *) { CarLiveActivity.shared.endAll() }
                }
            case .stop:
                CarPlayBridge.shared.liveActivityStop()
                if #available(iOS 16.2, *) { CarLiveActivity.shared.endAll() }
            }
        }
        // Scenes connect after launch returns: check on the next main-queue turn.
        if #available(iOS 16.2, *) {
            DispatchQueue.main.async { CarLiveActivity.shared.endLeftoversIfNoCar() }
        }
        // The phone Cast screen asks for the receiver through this hook; Android leaves it unset.
        DlnaReceiver.shared.addObserver { status in
            CastReceiverControl.shared.reportStatus(text: status)
        }
        CastReceiverControl.shared.start = {
            // Opening the phone Cast screen is in context, so it counts as having asked for local network access.
            CarSetupBridge.shared.markLocalNetworkAsked()
            DlnaReceiver.shared.start(for: .phoneScreen)
        }
        CastReceiverControl.shared.stop = { DlnaReceiver.shared.stop(for: .phoneScreen) }
        // Screen mirroring to the car: the Cast screen reads `ScreenMirrorControl.isSupported` once
        // when it is composed, so these hooks are installed here, before any Compose UI exists.
        // Creating the session also installs its app lifecycle observers. Status is content-free.
        MirrorSession.shared.onStatus = { ScreenMirrorControl.shared.reportStatus(text: $0.rawValue) }
        ScreenMirrorControl.shared.reportStatus(text: MirrorSession.shared.status.rawValue)
        ScreenMirrorControl.shared.stop = { MirrorSession.shared.stop() }
        IosScreenMirrorViews.shared.makeBroadcastButton = { MirrorBroadcastButton() }
        LocalVideoImporter.shared.install()
        QrScannerController.install()
        BrowserController.install()
        CarSetupHooks.install()
        orientationObserver = NotificationCenter.default.addObserver(
            forName: NSNotification.Name("StreamBoxOrientationLockChanged"),
            object: nil,
            queue: .main
        ) { _ in
            guard let scene = UIApplication.shared.connectedScenes.first(where: {
                $0.session.role == .windowApplication && $0.activationState == .foregroundActive
            }) as? UIWindowScene else { return }
            if #available(iOS 16.0, *) {
                scene.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                let mask: UIInterfaceOrientationMask = IosOrientationLock.shared.landscapeLocked ? .landscape : .allButUpsideDown
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { _ in }
            } else {
                UIViewController.attemptRotationToDeviceOrientation()
            }
        }
        return true
    }

    // With the SwiftUI app lifecycle the CarPlay scene is not picked up from Info.plist alone;
    // it has to be routed to its delegate here. Every other scene keeps SwiftUI's default handling.
    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
        if connectingSceneSession.role == CarWindowSceneDelegate.role {
            configuration.delegateClass = CarWindowSceneDelegate.self
            return configuration
        }
        if #available(iOS 26.4, *), connectingSceneSession.role == .carTemplateApplication {
            configuration.sceneClass = CPTemplateApplicationScene.self
            configuration.delegateClass = CarPlaySceneDelegate.self
        }
        return configuration
    }

    private func configurePlaybackAudioSession() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .moviePlayback, options: [])
            try session.setActive(true)
        } catch {
            // Best-effort; playback may still work without explicit session.
        }
    }

    func application(
        _ application: UIApplication,
        supportedInterfaceOrientationsFor window: UIWindow?
    ) -> UIInterfaceOrientationMask {
        if IosOrientationLock.shared.landscapeLocked {
            return .landscape
        }
        return .allButUpsideDown
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
