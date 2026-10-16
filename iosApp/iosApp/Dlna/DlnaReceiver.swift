import Foundation
import Shared

/// Lifecycle of the DLNA receiver. Runs only while something explicitly starts it
/// (the car Cast tab, or the debug row in Settings); never in the background.
final class DlnaReceiver {
    static let shared = DlnaReceiver()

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

    func start() {
        guard !isRunning else { return }
        guard let address = Self.localIPv4() else {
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
            self.baseURL = "http://\(address):\(port)"
            DlnaBridge.shared.configure(baseUrl: "http://\(address):\(port)") { [weak self] in
                guard let self, self.isRunning else { return }
                self.statusSubscription = DlnaBridge.shared.observeStatus { [weak self] kind, title in
                    // The title is shown on the car's Cast tab only; it is never logged.
                    self?.publish(kind == "receiving" && title != nil ? "receiving:\(title ?? "")" : kind)
                }
                self.ssdp.start { [weak self] in self?.fail("could not join the local network") }
            }
        }
    }

    func stop() {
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

    /// First non-loopback IPv4 address on a Wi-Fi, Ethernet, or hotspot interface.
    private static func localIPv4() -> String? {
        var first: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&first) == 0, let start = first else { return nil }
        defer { freeifaddrs(first) }
        for pointer in sequence(first: start, next: { $0.pointee.ifa_next }) {
            let interface = pointer.pointee
            guard let address = interface.ifa_addr, address.pointee.sa_family == UInt8(AF_INET) else { continue }
            let flags = Int32(interface.ifa_flags)
            guard flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0 else { continue }
            let name = String(cString: interface.ifa_name)
            guard name.hasPrefix("en") || name.hasPrefix("bridge") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            let length = socklen_t(address.pointee.sa_len)
            if getnameinfo(address, length, &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                return String(cString: host)
            }
        }
        return nil
    }
}
