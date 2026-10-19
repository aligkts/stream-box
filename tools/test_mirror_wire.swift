import Foundation

@main struct MirrorWireTests {
    static var checks = 0
    static func check(_ value: @autoclosure () -> Bool, _ label: String) {
        checks += 1
        guard value() else { fatalError("FAIL: \(label)") }
    }
    static func rejects(_ label: String, _ action: () throws -> Void) {
        do { try action(); fatalError("FAIL: \(label) accepted") } catch { checks += 1 }
    }
    static func prefix(_ h: UInt32, _ p: UInt32) -> Data {
        var a = h.bigEndian; var b = p.bigEndian
        var d = withUnsafeBytes(of: &a) { Data($0) }
        d.append(withUnsafeBytes(of: &b) { Data($0) }); return d
    }
    static func main() throws {
        let sparse = Data("{\"kind\":\"hello\"}".utf8)
        var sparseParser = MirrorParser()
        do {
            let result = try sparseParser.append(prefix(UInt32(sparse.count), 0) + sparse)
            check(result.first?.header.ptsMicros == 0 && result.first?.header.frames == 0, "missing defaulted JSON fields")
        } catch { print("FAIL: missing defaulted JSON fields: \(error)"); exit(1) }
        let packet = MirrorPacket(header: MirrorHeader(kind: .video, token: "secret", ptsMicros: 1234, width: 640, height: 360), payload: Data([0, 1, 255]))
        let encoded = try MirrorWire.encode(packet)
        var parser = MirrorParser(); var packets: [MirrorPacket] = []
        for byte in encoded { packets += try parser.append(Data([byte])) }
        check(packets.count == 1, "byte fragmentation")
        check(packets[0].payload == packet.payload && packets[0].header.ptsMicros == 1234 && packets[0].header.token == "secret", "round trip")
        var joined = encoded; joined.append(encoded); joined.append(encoded.prefix(9))
        var coalesced = MirrorParser()
        let two = try coalesced.append(joined); check(two.count == 2, "coalesced frames")
        let tail = try coalesced.append(Data(encoded.dropFirst(9))); check(tail.count == 1, "partial tail")
        check(Array(encoded.prefix(4)) == [0, 0, 0, UInt8(encoded.count - 11)], "big endian")
        let defaults = MirrorHeader(kind: .hello)
        rejects("payload encode limit") { _ = try MirrorWire.encode(MirrorPacket(header: defaults, payload: Data(count: 1_048_577))) }
        rejects("header encode limit") { _ = try MirrorWire.encode(MirrorPacket(header: MirrorHeader(kind: .status, message: String(repeating: "x", count: 5000)), payload: Data())) }
        for (name, bytes) in [("oversized header", prefix(4097, 0)), ("oversized body", prefix(1, 1_048_577)), ("zero header", prefix(0, 0)), ("overflow lengths", prefix(.max, .max)), ("invalid JSON", prefix(1, 0) + Data([255]))] {
            var bad = MirrorParser()
            rejects(name) { _ = try bad.append(bytes) }
            rejects("poisoned parser \(name)") { _ = try bad.append(encoded) }
        }
        let unknown = Data("{\"kind\":\"unexpected\"}".utf8)
        var badKind = MirrorParser()
        rejects("unknown kind") { _ = try badKind.append(prefix(UInt32(unknown.count), 0) + unknown) }
        let maximum = MirrorPacket(header: MirrorHeader(kind: .audio), payload: Data(repeating: 17, count: 1_048_576))
        var maximumParser = MirrorParser()
        let maximumOutput = try maximumParser.append(MirrorWire.encode(maximum))
        check(maximumOutput.first?.payload == maximum.payload, "maximum payload")
        var manyParser = MirrorParser()
        let many = try manyParser.append(Data(repeating: 0, count: 0) + (0..<100).reduce(into: Data()) { d, _ in d.append(encoded) })
        check(many.count == 100, "many bounded frames in one append")
        var partial = MirrorParser()
        let incomplete = try partial.append(Data(encoded.dropLast()))
        check(incomplete.isEmpty, "no premature sample delivery")
        let completed = try partial.append(Data(encoded.suffix(1)))
        check(completed.count == 1, "final payload byte completes frame")
        var offsetParser = MirrorParser()
        let storage = Data([99, 98]) + encoded
        let offsetOutput = try offsetParser.append(storage.dropFirst(2))
        check(offsetOutput.first?.payload == packet.payload, "nonzero Data indices")
        let paddedHeader = sparse + Data(repeating: 32, count: 4096 - sparse.count)
        var boundaryParser = MirrorParser()
        let boundary = try boundaryParser.append(prefix(4096, 1_048_576) + paddedHeader + maximum.payload)
        check(boundary.first?.payload.count == 1_048_576, "simultaneous exact size limits")
        for malformed in ["{}", "{\"kind\":\"audio\",\"frames\":\"bad\"}", "{\"kind\":\"video\",\"width\":1.5}"] {
            let json = Data(malformed.utf8)
            var parser = MirrorParser()
            rejects("invalid header types") { _ = try parser.append(prefix(UInt32(json.count), 0) + json) }
            rejects("invalid header poisons parser") { _ = try parser.append(encoded) }
        }
        rejects("UTF8 header limit") {
            _ = try MirrorWire.encode(MirrorPacket(header: MirrorHeader(kind: .status,
                message: String(repeating: "😀", count: 1100)), payload: Data()))
        }
        // legacyHeaderDecodesWithoutCaptureTime
        let legacy = try JSONDecoder().decode(MirrorHeader.self, from: Data("{\"kind\":\"video\",\"ptsMicros\":5}".utf8))
        check(legacy.ptsMicros == 5 && legacy.captureUptimeMicros == 0 && legacy.footprintBytes == 0, "legacy header decodes without capture time")
        var stamped = MirrorHeader(kind: .video, ptsMicros: 7)
        stamped.captureUptimeMicros = 123; stamped.footprintBytes = 456
        var stampedParser = MirrorParser()
        let stampedOut = try stampedParser.append(MirrorWire.encode(MirrorPacket(header: stamped, payload: Data())))
        check(stampedOut.first?.header.captureUptimeMicros == 123 && stampedOut.first?.header.footprintBytes == 456, "capture time round trip")
        let endpoint = MirrorEndpoint(port: 4321, token: "secret", createdAt: Date(timeIntervalSince1970: 100))
        let decoded = try JSONDecoder().decode(MirrorEndpoint.self, from: JSONEncoder().encode(endpoint))
        check(decoded.port == endpoint.port && decoded.createdAt == endpoint.createdAt, "endpoint round trip")
        check(MirrorGroup.identifier == "group.com.alicious.streambox.mirroring", "app group")
        print("PASS: \(checks) mirror wire checks")
    }
}
