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
        orientationObserver = NotificationCenter.default.addObserver(
            forName: NSNotification.Name("StreamBoxOrientationLockChanged"),
            object: nil,
            queue: .main
        ) { _ in
            guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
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
