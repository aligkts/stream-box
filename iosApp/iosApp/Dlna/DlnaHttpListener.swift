import Foundation
import Network
import Shared

/// Tiny HTTP/1.1 server for the DLNA description and control endpoints.
/// One request per connection; all protocol decisions are made by `DlnaBridge`.
final class DlnaHttpListener {
    private static let maxHeaderBytes = 16 * 1024
    private static let maxBodyBytes = 64 * 1024
    private static let headerEnd = Data("\r\n\r\n".utf8)

    private var listener: NWListener?
    private var connections: [ObjectIdentifier: NWConnection] = [:]

    /// Calls `onReady` once with the bound port, or nil if the listener could not start.
    func start(onReady: @escaping (UInt16?) -> Void) {
        var reported = false
        let report: (UInt16?) -> Void = { port in
            guard !reported else { return }
            reported = true
            onReady(port)
        }
        // Local network only: never accept control requests over the cellular interface.
        let parameters = NWParameters.tcp
        parameters.prohibitedInterfaceTypes = [.cellular]
        guard let listener = try? NWListener(using: parameters, on: .any) else {
            report(nil)
            return
        }
        self.listener = listener
        listener.stateUpdateHandler = { [weak listener] state in
            switch state {
            case .ready: report(listener?.port?.rawValue)
            case .failed, .cancelled: report(nil)
            default: break
            }
        }
        listener.newConnectionHandler = { [weak self] connection in self?.accept(connection) }
        listener.start(queue: .main)
    }

    func stop() {
        listener?.cancel()
        listener = nil
        connections.values.forEach { $0.cancel() }
        connections.removeAll()
    }

    private func accept(_ connection: NWConnection) {
        let id = ObjectIdentifier(connection)
        connections[id] = connection
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .failed, .cancelled: self?.connections[id] = nil
            default: break
            }
        }
        connection.start(queue: .main)
        read(connection, buffer: Data())
    }

    private func read(_ connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 8192) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            var buffer = buffer
            if let data { buffer.append(data) }

            guard let headerRange = buffer.range(of: Self.headerEnd) else {
                if error != nil || isComplete || buffer.count > Self.maxHeaderBytes {
                    self.respond(connection, status: 400)
                } else {
                    self.read(connection, buffer: buffer)
                }
                return
            }
            guard let head = String(data: buffer[..<headerRange.lowerBound], encoding: .utf8),
                  let request = Self.parseHead(head) else {
                self.respond(connection, status: 400)
                return
            }
            let expected = Int(request.headers["content-length"] ?? "0") ?? -1
            guard expected >= 0, expected <= Self.maxBodyBytes else {
                self.respond(connection, status: 400)
                return
            }
            let received = buffer.count - headerRange.upperBound
            if received < expected {
                if error != nil || isComplete {
                    self.respond(connection, status: 400)
                } else {
                    self.read(connection, buffer: buffer)
                }
                return
            }
            let bodyData = buffer[headerRange.upperBound..<(headerRange.upperBound + expected)]
            let body = String(data: bodyData, encoding: .utf8) ?? ""
            DlnaBridge.shared.handleHttp(
                method: request.method,
                path: request.path,
                headers: request.headers,
                body: body
            ) { [weak self] status, headers, responseBody in
                self?.respond(connection, status: status.intValue, headers: headers, body: responseBody)
            }
        }
    }

    private static func parseHead(_ head: String) -> (method: String, path: String, headers: [String: String])? {
        let lines = head.components(separatedBy: "\r\n")
        let parts = (lines.first ?? "").split(separator: " ")
        guard parts.count >= 2 else { return nil }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let name = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
            headers[name] = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
        }
        return (String(parts[0]), String(parts[1]), headers)
    }

    private func respond(_ connection: NWConnection, status: Int, headers: [String: String] = [:], body: String = "") {
        let payload = Data(body.utf8)
        var head = "HTTP/1.1 \(status) \(Self.reason(status))\r\n"
        for (name, value) in headers { head += "\(name): \(value)\r\n" }
        head += "Server: iOS/1.0 UPnP/1.0 StreamBox/1.0\r\n"
        head += "Content-Length: \(payload.count)\r\nConnection: close\r\n\r\n"
        connection.send(content: Data(head.utf8) + payload, completion: .contentProcessed { _ in
            connection.cancel()
        })
    }

    private static func reason(_ status: Int) -> String {
        switch status {
        case 200: return "OK"
        case 400: return "Bad Request"
        case 404: return "Not Found"
        case 405: return "Method Not Allowed"
        case 500: return "Internal Server Error"
        case 503: return "Service Unavailable"
        default: return "Status"
        }
    }
}
