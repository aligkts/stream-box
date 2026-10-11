import Foundation
import Network
import Shared

/// Joins the SSDP multicast group, answers discovery searches, and announces the device.
final class SsdpSocket {
    private var group: NWConnectionGroup?
    private var announceTimer: Timer?

    func start(onFailure: @escaping () -> Void) {
        guard let multicast = try? NWMulticastGroup(for: [.hostPort(host: "239.255.255.250", port: 1900)]) else {
            onFailure()
            return
        }
        let parameters = NWParameters.udp
        parameters.allowLocalEndpointReuse = true
        parameters.prohibitedInterfaceTypes = [.cellular]
        let group = NWConnectionGroup(with: multicast, using: parameters)
        self.group = group

        group.setReceiveHandler(maximumMessageSize: 4096, rejectOversizedMessages: true) { message, content, _ in
            guard let content, let datagram = String(data: content, encoding: .utf8) else { return }
            for response in DlnaBridge.shared.handleSearch(datagram: datagram) {
                message.reply(content: Data(response.utf8))
            }
        }
        group.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                self?.announce()
            case .failed:
                onFailure()
            default:
                break
            }
        }
        group.start(queue: .main)

        announceTimer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            self?.announce()
        }
    }

    func stop() {
        announceTimer?.invalidate()
        announceTimer = nil
        guard let group else { return }
        self.group = nil
        let goodbyes = DlnaBridge.shared.byeByeMessages()
        guard !goodbyes.isEmpty else {
            group.cancel()
            return
        }
        var remaining = goodbyes.count
        for message in goodbyes {
            group.send(content: Data(message.utf8)) { _ in
                remaining -= 1
                if remaining == 0 { group.cancel() }
            }
        }
    }

    private func announce() {
        guard let group else { return }
        for message in DlnaBridge.shared.aliveMessages() {
            group.send(content: Data(message.utf8)) { _ in }
        }
    }
}
