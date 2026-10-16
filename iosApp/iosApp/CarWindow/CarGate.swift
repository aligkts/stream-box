import CarPlay
import CoreLocation
import Shared

/// Feeds location speed and the car's interface limits into the shared `ParkGate`, and
/// publishes whether video may be shown on the car display.
final class CarGate: NSObject, ObservableObject, CLLocationManagerDelegate, CPSessionConfigurationDelegate {
    @Published private(set) var videoAllowed = false

    private let gate = ParkGate(movingSpeed: 3.0, parkedSamplesRequired: 3, staleAfterMillis: 15_000)
    private let manager = CLLocationManager()
    private var sessionConfiguration: CPSessionConfiguration?
    private var timer: Timer?

    func start() {
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.pausesLocationUpdatesAutomatically = false
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        }
        updateAuthorization()
        manager.startUpdatingLocation()

        let configuration = CPSessionConfiguration(delegate: self)
        sessionConfiguration = configuration
        gate.onLimitedUserInterface(limited: !configuration.limitedUserInterfaces.isEmpty)

        // Re-evaluate even without new readings, so stale data turns video off.
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.evaluate() }
        evaluate()
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        manager.stopUpdatingLocation()
        sessionConfiguration = nil
        videoAllowed = false
    }

    private func updateAuthorization() {
        let status = manager.authorizationStatus
        gate.onAuthorization(granted: status == .authorizedWhenInUse || status == .authorizedAlways)
    }

    private func evaluate() {
        let allowed = gate.videoAllowed(nowMillis: Self.nowMillis())
        if allowed != videoAllowed { videoAllowed = allowed }
    }

    private static func nowMillis() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        for location in locations {
            gate.onSpeed(metersPerSecond: location.speed, atMillis: Int64(location.timestamp.timeIntervalSince1970 * 1000))
        }
        evaluate()
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        updateAuthorization()
        evaluate()
    }

    func sessionConfiguration(_ sessionConfiguration: CPSessionConfiguration,
                              limitedUserInterfacesChanged limitedUserInterfaces: CPLimitableUserInterface) {
        gate.onLimitedUserInterface(limited: !limitedUserInterfaces.isEmpty)
        evaluate()
    }
}
