import Foundation

enum MirrorKind: String, Codable { case video, audio, status, hello, ack }

struct MirrorHeader: Codable {
    var kind: MirrorKind
    var token: String?
    var ptsMicros: Int64 = 0
    var width: Int = 0
    var height: Int = 0
    var sampleRate: Double = 0
    var channels: Int = 0
    var frames: Int = 0
    var message: String?
    /// Sender `systemUptime` (µs) when ReplayKit delivered a video sample; 0 = unstamped/legacy.
    var captureUptimeMicros: Int64 = 0
    /// Sender `phys_footprint` in bytes, carried only by "metrics" status packets; 0 = absent.
    var footprintBytes: Int64 = 0

    private enum CodingKeys: String, CodingKey {
        case kind, token, ptsMicros, width, height, sampleRate, channels, frames, message
        case captureUptimeMicros, footprintBytes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decode(MirrorKind.self, forKey: .kind)
        token = try c.decodeIfPresent(String.self, forKey: .token)
        ptsMicros = try c.decodeIfPresent(Int64.self, forKey: .ptsMicros) ?? 0
        width = try c.decodeIfPresent(Int.self, forKey: .width) ?? 0
        height = try c.decodeIfPresent(Int.self, forKey: .height) ?? 0
        sampleRate = try c.decodeIfPresent(Double.self, forKey: .sampleRate) ?? 0
        channels = try c.decodeIfPresent(Int.self, forKey: .channels) ?? 0
        frames = try c.decodeIfPresent(Int.self, forKey: .frames) ?? 0
        message = try c.decodeIfPresent(String.self, forKey: .message)
        captureUptimeMicros = try c.decodeIfPresent(Int64.self, forKey: .captureUptimeMicros) ?? 0
        footprintBytes = try c.decodeIfPresent(Int64.self, forKey: .footprintBytes) ?? 0
    }

    init(kind: MirrorKind, token: String? = nil, ptsMicros: Int64 = 0,
         width: Int = 0, height: Int = 0, sampleRate: Double = 0,
         channels: Int = 0, frames: Int = 0, message: String? = nil) {
        self.kind = kind; self.token = token; self.ptsMicros = ptsMicros
        self.width = width; self.height = height; self.sampleRate = sampleRate
        self.channels = channels; self.frames = frames; self.message = message
    }
}

struct MirrorPacket {
    var header: MirrorHeader
    var payload: Data
}

enum MirrorWire {
    static let maximumHeaderBytes = 4096
    static let maximumPayloadBytes = 1_048_576
    enum Failure: Error { case malformed, oversized, closed }

    static func encode(_ packet: MirrorPacket) throws -> Data {
        guard packet.payload.count <= maximumPayloadBytes else { throw Failure.oversized }
        let header = try JSONEncoder().encode(packet.header)
        guard !header.isEmpty, header.count <= maximumHeaderBytes else { throw Failure.oversized }
        var headerLength = UInt32(header.count).bigEndian
        var payloadLength = UInt32(packet.payload.count).bigEndian
        var data = withUnsafeBytes(of: &headerLength) { Data($0) }
        data.append(withUnsafeBytes(of: &payloadLength) { Data($0) })
        data.append(header); data.append(packet.payload)
        return data
    }
}

/// Holds at most one bounded frame. Any malformed input permanently closes this parser.
struct MirrorParser {
    private var buffer = Data()
    private var expectedBytes = 8
    private var headerBytes = 0
    private var closed = false

    mutating func append(_ data: Data) throws -> [MirrorPacket] {
        guard !closed else { throw MirrorWire.Failure.closed }
        var packets: [MirrorPacket] = []
        var cursor = data.startIndex
        do {
            while cursor < data.endIndex {
                let count = min(expectedBytes - buffer.count, data.distance(from: cursor, to: data.endIndex))
                let end = data.index(cursor, offsetBy: count)
                buffer.append(contentsOf: data[cursor..<end]); cursor = end
                guard buffer.count == expectedBytes else { continue }
                if headerBytes == 0 {
                    let header = buffer.prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
                    let payload = buffer.dropFirst(4).prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
                    guard header > 0 else { throw MirrorWire.Failure.malformed }
                    guard header <= MirrorWire.maximumHeaderBytes,
                          payload <= MirrorWire.maximumPayloadBytes else { throw MirrorWire.Failure.oversized }
                    headerBytes = Int(header)
                    expectedBytes = 8 + headerBytes + Int(payload)
                    continue
                }
                let header = try JSONDecoder().decode(MirrorHeader.self, from: buffer.subdata(in: 8..<(8 + headerBytes)))
                packets.append(MirrorPacket(header: header, payload: buffer.subdata(in: (8 + headerBytes)..<expectedBytes)))
                buffer.removeAll(keepingCapacity: false)
                expectedBytes = 8; headerBytes = 0
            }
            return packets
        } catch {
            closed = true; buffer.removeAll(keepingCapacity: false)
            throw error
        }
    }
}

struct MirrorEndpoint: Codable {
    var port: UInt16
    var token: String
    var createdAt: Date
}

enum MirrorGroup {
    static let identifier = "group.com.alicious.streambox.mirroring"
    static func directory() -> URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier)
    }
    static func endpointURL() -> URL? { directory()?.appendingPathComponent("endpoint.json") }
}
