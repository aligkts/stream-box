import CoreLocation
import Shared
import UIKit

/// Phone-side permission requests for the car setup screen. The car itself never asks: it only
/// reads the results (CarGate for location, CarSetupBridge for local network).
final class CarSetupHooks: NSObject, CLLocationManagerDelegate {
    static let shared = CarSetupHooks()

    /// How long the receiver runs for the local network prompt; long enough for iOS to show it.
    private static let localNetworkRunSeconds: TimeInterval = 5

    private let manager = CLLocationManager()
    private var pendingStop: DispatchWorkItem?
    private var foregroundObserver: NSObjectProtocol?

    static func install() {
        let hooks = CarSetupHooks.shared
        hooks.manager.delegate = hooks
        hooks.report()
        hooks.foregroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main
        ) { _ in hooks.report() }
        let control = CarSetupControl.shared
        control.requestLocationHook = { hooks.requestLocation() }
        control.openAppSettingsHook = { hooks.openAppSettings() }
        control.askLocalNetworkHook = { hooks.askLocalNetwork() }
    }

    private func requestLocation() {
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else {
            report()
        }
    }

    private func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    /// iOS shows its local network prompt the first time the app uses the local network, so run the
    /// receiver briefly. The stop is owned here, not by the screen, so closing the screen cannot skip it.
    private func askLocalNetwork() {
        pendingStop?.cancel()
        DlnaReceiver.shared.start(for: .setup)
        let stop = DispatchWorkItem { DlnaReceiver.shared.stop(for: .setup) }
        pendingStop = stop
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.localNetworkRunSeconds, execute: stop)
    }

    private func report() {
        let status: LocationStatus
        switch manager.authorizationStatus {
        case .notDetermined: status = .notDetermined
        case .authorizedWhenInUse, .authorizedAlways: status = .granted
        default: status = .denied
        }
        CarSetupControl.shared.reportLocationStatus(status: status)
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        report()
    }
}

/// The car Cast tabs start the receiver only after the phone has asked for local network access,
/// so iOS never shows that prompt while the user is in the car.
enum CarCastGate {
    static let needsLocalNetwork = "needs-local-network"
    /// English only (no table entry), so no locale can show a raw key.
    static let message = "Open StreamBox on your iPhone → Car setup to allow Local Network"
    static var mayStartReceiver: Bool { CarSetupBridge.shared.localNetworkAsked }
}
