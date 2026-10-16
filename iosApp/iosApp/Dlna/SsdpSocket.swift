import Foundation
import Shared

/// SSDP over a plain UDP socket. It joins the multicast group once per local network address,
/// which also covers the Personal Hotspot bridge (Network.framework does not expose that
/// interface), answers each search with the address the sender can reach, and announces the
/// device on every network.
final class SsdpSocket {
    private static let group = "239.255.255.250"
    private static let port: UInt16 = 1900

    private var descriptor: Int32 = -1
    private var readSource: DispatchSourceRead?
    private var announceTimer: Timer?
    private var interfaces: [LocalInterface] = []
    private var httpPort: UInt16 = 0

    func start(httpPort: UInt16, onFailure: @escaping () -> Void) {
        self.httpPort = httpPort
        interfaces = LocalInterfaces.ipv4()
        guard openSocket() else {
            closeSocket()
            onFailure()
            return
        }
        let source = DispatchSource.makeReadSource(fileDescriptor: descriptor, queue: .main)
        source.setEventHandler { [weak self] in self?.drain() }
        source.resume()
        readSource = source

        announce()
        announceTimer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            self?.announce()
        }
    }

    func stop() {
        announceTimer?.invalidate()
        announceTimer = nil
        if descriptor >= 0 {
            let goodbyes = DlnaBridge.shared.byeByeMessages()
            interfaces.forEach { sendToGroup(goodbyes, via: $0) }
        }
        closeSocket()
    }

    // MARK: Socket

    private func openSocket() -> Bool {
        descriptor = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard descriptor >= 0 else { return false }
        var yes: Int32 = 1
        setsockopt(descriptor, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        setsockopt(descriptor, SOL_SOCKET, SO_REUSEPORT, &yes, socklen_t(MemoryLayout<Int32>.size))

        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = Self.port.bigEndian
        address.sin_addr.s_addr = INADDR_ANY
        let bound = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                bind(descriptor, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bound == 0 else { return false }

        // Join on each network; one success is enough to be discoverable somewhere.
        var joined = 0
        for interface in interfaces {
            var request = ip_mreq()
            request.imr_multiaddr.s_addr = inet_addr(Self.group)
            request.imr_interface.s_addr = interface.addressBits
            if setsockopt(descriptor, IPPROTO_IP, IP_ADD_MEMBERSHIP, &request, socklen_t(MemoryLayout<ip_mreq>.size)) == 0 {
                joined += 1
            }
        }
        #if DEBUG
        dlnaDiagnostic("ssdp socket bound, joined \(joined)/\(interfaces.count): \(interfaces.map { "\($0.name)=\($0.address)" })")
        #endif
        guard joined > 0 else { return false }

        let flags = fcntl(descriptor, F_GETFL)
        _ = fcntl(descriptor, F_SETFL, flags | O_NONBLOCK)
        return true
    }

    private func closeSocket() {
        readSource?.cancel()
        readSource = nil
        if descriptor >= 0 {
            close(descriptor)
            descriptor = -1
        }
    }

    // MARK: Traffic

    private func drain() {
        var buffer = [UInt8](repeating: 0, count: 4096)
        while true {
            var sender = sockaddr_in()
            var senderLength = socklen_t(MemoryLayout<sockaddr_in>.size)
            let count = withUnsafeMutablePointer(to: &sender) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    recvfrom(descriptor, &buffer, buffer.count, 0, $0, &senderLength)
                }
            }
            guard count > 0 else { return }
            guard let datagram = String(bytes: buffer[0..<count], encoding: .utf8) else { continue }
            guard let interface = LocalInterfaces.interface(reaching: sender.sin_addr.s_addr, among: interfaces)
                ?? interfaces.first else { continue }
            let responses = DlnaBridge.shared.handleSearch(datagram: datagram, baseUrl: baseURL(interface))
            #if DEBUG
            if datagram.hasPrefix("M-SEARCH") {
                dlnaDiagnostic("search via \(interface.name), \(responses.count) responses")
            }
            #endif
            for response in responses {
                var target = sender
                let bytes = Array(response.utf8)
                _ = withUnsafePointer(to: &target) {
                    $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                        sendto(descriptor, bytes, bytes.count, 0, $0, senderLength)
                    }
                }
            }
        }
    }

    private func announce() {
        interfaces.forEach { sendToGroup(DlnaBridge.shared.aliveMessages(baseUrl: baseURL($0)), via: $0) }
    }

    private func sendToGroup(_ messages: [String], via interface: LocalInterface) {
        guard descriptor >= 0, !messages.isEmpty else { return }
        var outgoing = in_addr(s_addr: interface.addressBits)
        setsockopt(descriptor, IPPROTO_IP, IP_MULTICAST_IF, &outgoing, socklen_t(MemoryLayout<in_addr>.size))
        var destination = sockaddr_in()
        destination.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        destination.sin_family = sa_family_t(AF_INET)
        destination.sin_port = Self.port.bigEndian
        destination.sin_addr.s_addr = inet_addr(Self.group)
        for message in messages {
            let bytes = Array(message.utf8)
            _ = withUnsafePointer(to: &destination) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    sendto(descriptor, bytes, bytes.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
        }
    }

    private func baseURL(_ interface: LocalInterface) -> String {
        "http://\(interface.address):\(httpPort)"
    }
}

#if DEBUG
/// TEMPORARY debug trail for in-car DLNA checks (tmp/dlna-diagnostics.txt in the app container).
func dlnaDiagnostic(_ text: String) {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent("dlna-diagnostics.txt")
    let line = "\(ISO8601DateFormatter().string(from: Date())) \(text)\n"
    if let handle = try? FileHandle(forWritingTo: url) {
        handle.seekToEndOfFile()
        handle.write(Data(line.utf8))
        try? handle.close()
    } else {
        try? Data(line.utf8).write(to: url)
    }
}
#endif
