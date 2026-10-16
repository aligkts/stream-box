import Foundation

/// The phone's IPv4 addresses on local networks (Wi-Fi, the car's wireless CarPlay link, the
/// Personal Hotspot bridge). Cellular, VPN and loopback interfaces are left out.
struct LocalInterface {
    let name: String
    let address: String
    /// Network byte order, as in `in_addr.s_addr`.
    let addressBits: UInt32
    let maskBits: UInt32

    func contains(_ other: UInt32) -> Bool {
        (addressBits & maskBits) == (other & maskBits)
    }
}

enum LocalInterfaces {
    static func ipv4() -> [LocalInterface] {
        var first: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&first) == 0, let start = first else { return [] }
        defer { freeifaddrs(first) }
        var result: [LocalInterface] = []
        for pointer in sequence(first: start, next: { $0.pointee.ifa_next }) {
            let interface = pointer.pointee
            guard let address = interface.ifa_addr, address.pointee.sa_family == UInt8(AF_INET),
                  let mask = interface.ifa_netmask else { continue }
            let flags = Int32(interface.ifa_flags)
            guard flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0 else { continue }
            let name = String(cString: interface.ifa_name)
            guard name.hasPrefix("en") || name.hasPrefix("bridge") else { continue }
            let bits = address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr.s_addr }
            let maskBits = mask.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr.s_addr }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(address.pointee.sa_len), &host, socklen_t(host.count),
                              nil, 0, NI_NUMERICHOST) == 0 else { continue }
            let entry = LocalInterface(name: name, address: String(cString: host), addressBits: bits, maskBits: maskBits)
            // getifaddrs can list an interface more than once.
            if !result.contains(where: { $0.address == entry.address }) { result.append(entry) }
        }
        return result
    }

    /// The local interface on the same subnet as a sender, given as `in_addr.s_addr`.
    static func interface(reaching sender: UInt32, among interfaces: [LocalInterface]) -> LocalInterface? {
        interfaces.first { $0.contains(sender) }
    }
}
