import Foundation
import Shared

/// Lifecycle of the DLNA receiver. Runs only while some screen asks for it (the car Cast tab or
/// the phone Cast screen) and stops when none does; never on its own in the background.
final class DlnaReceiver {
    typealias Owner = DlnaReceiverDemand.Owner

    static let shared = DlnaReceiver()
    private var demand = DlnaReceiverDemand()

    private let http = DlnaHttpListener()
    private let ssdp = SsdpSocket()
    private var statusSubscription: Cancellable?
    private(set) var isRunning = false
    /// "http://<ip>:<port>" while running; shown on the Cast tab in debug builds for manual tests.
    private(set) var baseURL: String?

    private var observers: [UUID: (String) -> Void] = [:]
    private var lastStatus = "stopped"

    /// Observers receive "stopped", "waiting", "receiving", "receiving:<title>", "quotaExceeded"
    /// or "failed: <reason>".
    /// The current status is delivered immediately.
    @discardableResult
    func addObserver(_ observer: @escaping (String) -> Void) -> UUID {
        let id = UUID()
        observers[id] = observer
        observer(lastStatus)
        return id
    }

    func removeObserver(_ id: UUID) {
        observers[id] = nil
    }

    private func publish(_ status: String) {
        lastStatus = status
        observers.values.forEach { $0(status) }
    }

    private init() {}

    func start(for owner: Owner) {
        demand.owners.insert(owner)
        reconcileDemand()
    }

    func stop(for owner: Owner) {
        demand.owners.remove(owner)
        reconcileDemand()
    }

    func setMirroringSuspended(_ suspended: Bool) {
        demand.suspended = suspended
        reconcileDemand()
    }

    private func reconcileDemand() {
        if demand.shouldRun { start() } else { stop() }
    }

    private func start() {
        guard !isRunning else { return }
        let interfaces = LocalInterfaces.ipv4()
        guard let primary = interfaces.first else {
            publish("failed: no local network")
            return
        }
        isRunning = true
        http.start { [weak self] port in
            guard let self, self.isRunning else { return }
            guard let port else {
                self.fail("could not open a port")
                return
            }
            // Every local network this phone is on, e.g. "http://172.20.10.1:5000 http://192.168.0.2:5000".
            self.baseURL = interfaces.map { "http://\($0.address):\(port)" }.joined(separator: " ")
            DlnaBridge.shared.configure(baseUrl: "http://\(primary.address):\(port)") { [weak self] in
                guard let self, self.isRunning else { return }
                self.statusSubscription = DlnaBridge.shared.observeStatus { [weak self] kind, title in
                    // The title is shown on the car's Cast tab only; it is never logged.
                    self?.publish(kind == "receiving" && title != nil ? "receiving:\(title ?? "")" : kind)
                }
                self.ssdp.start(httpPort: port) { [weak self] in self?.fail("could not join the local network") }
            }
        }
    }

    private func stop() {
        guard isRunning else { return }
        teardown()
        publish("stopped")
    }

    private func fail(_ reason: String) {
        guard isRunning else { return }
        teardown()
        publish("failed: \(reason)")
    }

    private func teardown() {
        isRunning = false
        baseURL = nil
        statusSubscription?.cancel()
        statusSubscription = nil
        ssdp.stop()
        http.stop()
        DlnaBridge.shared.reset()
    }
}
