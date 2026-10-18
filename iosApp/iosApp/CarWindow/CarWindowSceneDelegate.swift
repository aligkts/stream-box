import Combine
import Shared
import SwiftUI
import UIKit

/// The car display as a plain window scene (role "UIWindowSceneSessionRoleCarPlay", not in the
/// public SDK). StreamBox draws its own interface here, and video only while the car is parked.
/// If iOS stops offering this role, the CarPlay template scene in Info.plist takes over.
final class CarWindowSceneDelegate: UIResponder, UIWindowSceneDelegate {
    static let role = UISceneSession.Role(rawValue: "UIWindowSceneSessionRoleCarPlay")

    var window: UIWindow?
    private let model = CarWindowModel()
    private let gate = CarGate()
    private var mirrorGate: AnyCancellable?
    private var mirrorDemand: AnyCancellable?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        CarPlayBridge.shared.ensureStarted()
        CarPlayBridge.shared.carConnected(videoSupported: false)
        MirrorSession.shared.stop()
        MirrorReceiver.shared.setCarConnection(true)
        mirrorDemand = MirrorReceiver.shared.$carSelected.sink { DlnaReceiver.shared.setMirroringSuspended($0) }
        mirrorGate = gate.$videoAllowed.sink { MirrorReceiver.shared.setCarVideoAllowed($0) }
        model.start()
        gate.start()
        if #available(iOS 16.2, *) { CarLiveActivity.shared.start() }

        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = UIHostingController(rootView: CarRootView(model: model, gate: gate))
        window.makeKeyAndVisible()
        self.window = window
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        MirrorReceiver.shared.setCarSceneActive(true)
    }

    func sceneWillResignActive(_ scene: UIScene) {
        MirrorReceiver.shared.setCarSceneActive(false)
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        MirrorReceiver.shared.setCarSceneActive(false)
    }

    func sceneDidDisconnect(_ scene: UIScene) {
        mirrorGate = nil
        MirrorReceiver.shared.setCarConnection(false)
        mirrorDemand = nil
        model.stop()
        gate.stop()
        if #available(iOS 16.2, *) { CarLiveActivity.shared.stop() }
        window = nil
        CarPlayBridge.shared.carDisconnected()
    }
}
