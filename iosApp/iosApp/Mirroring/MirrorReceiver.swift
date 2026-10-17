import Foundation

/// Transport-independent validation, also exercised by the standalone policy probe.
struct MirrorReceivePolicy {
    enum Action { case hello, video, audio, paused, resumed, finished, dropped }
    enum Invalid: Error { case packet }
    private var authenticated = false
    private var paused = false
    private var finished = false
    private var origin: Int64?
    private var originWall: TimeInterval = 0
    private var lastVideo: Int64?
    private var lastAudio: Int64?
    private var audioEnd: Double?

    mutating func resetTiming() {
        origin = nil; lastVideo = nil; lastAudio = nil; audioEnd = nil
    }

    mutating func consume(_ packet: MirrorPacket, token: String, now: TimeInterval) throws -> Action {
        let h = packet.header
        guard h.token == token, !finished, packet.payload.count <= 1_048_576,
              h.ptsMicros >= 0, h.ptsMicros <= Int64.max / 2 else { throw Invalid.packet }
        if !authenticated {
            guard h.kind == .hello, packet.payload.isEmpty else { throw Invalid.packet }
            authenticated = true
            return .hello
        }
        switch h.kind {
        case .hello, .ack: throw Invalid.packet
        case .status:
            guard packet.payload.isEmpty else { throw Invalid.packet }
            switch h.message {
            case "pause": paused = true; return .paused
            case "resume":
                paused = false
                // ReplayKit timestamps continue through pauses. Establish a new wall-clock anchor.
                origin = nil; lastVideo = nil; lastAudio = nil; audioEnd = nil
                return .resumed
            case "finished": finished = true; return .finished
            default: throw Invalid.packet
            }
        case .video, .audio:
            guard !paused else { throw Invalid.packet }
        }
        if h.kind == .video {
            guard (1...640).contains(h.width), (1...640).contains(h.height),
                  packet.payload.count >= 4,
                  packet.payload[packet.payload.startIndex] == 0xff,
                  packet.payload[packet.payload.startIndex + 1] == 0xd8 else { throw Invalid.packet }
        } else {
            guard h.sampleRate.isFinite, (8_000...48_000).contains(h.sampleRate),
                  (1...2).contains(h.channels), (1...8192).contains(h.frames),
                  packet.payload.count == h.frames * h.channels * 4 else { throw Invalid.packet }
        }
        if origin == nil { origin = h.ptsMicros; originWall = now }
        let seconds = Double(h.ptsMicros - origin!) / 1_000_000
        // A/V may arrive in either order, but never build a future backlog or replay old media.
        guard seconds >= -0.25 else { return .dropped }
        let drift = seconds - (now - originWall)
        if drift < -1 { return .dropped }
        if drift > 1 {
            // Recover a discontinuous source clock without accepting a queued future buffer.
            origin = h.ptsMicros; originWall = now
            return .dropped
        }
        if h.kind == .video {
            guard (1...640).contains(h.width), (1...640).contains(h.height),
                  packet.payload.count >= 4,
                  packet.payload[packet.payload.startIndex] == 0xff,
                  packet.payload[packet.payload.startIndex + 1] == 0xd8,
                  lastVideo.map({ h.ptsMicros - $0 >= 125_000 }) ?? true else { throw Invalid.packet }
            lastVideo = h.ptsMicros
            return .video
        }
        guard h.sampleRate.isFinite, (8_000...48_000).contains(h.sampleRate),
              (1...2).contains(h.channels), (1...8192).contains(h.frames),
              packet.payload.count == h.frames * h.channels * 4,
              lastAudio.map({ h.ptsMicros > $0 }) ?? true,
              audioEnd.map({ Double(h.ptsMicros) >= $0 - 2_000 }) ?? true else { throw Invalid.packet }
        lastAudio = h.ptsMicros
        audioEnd = Double(h.ptsMicros) + Double(h.frames) / h.sampleRate * 1_000_000
        return .audio
    }
}

#if canImport(UIKit)
import Combine
import Network
import os
import Darwin

@MainActor
final class MirrorReceiver: ObservableObject {
    static let shared = MirrorReceiver()
    @Published private(set) var status = "Stopped"
    @Published private(set) var videoFrames = 0
    @Published private(set) var audioPackets = 0
    @Published private(set) var droppedPackets = 0
    @Published private(set) var running = false
    @Published private(set) var audioEnabled = false
    let renderer = MirrorRenderer()
    var floatingPreviewActive = false

    private var session = UUID()
    private var client: UUID?
    private var transport: MirrorHostTransport?
    private var policy = MirrorReceivePolicy()
    private var timer: Timer?
    private var lastVideo: TimeInterval?
    private var awaitingVideoSince: TimeInterval?
    private var stale = false
    private var paused = false
    private var backgrounded = false
    private var wanted = false
    private var endpointRefreshed: TimeInterval = 0
    private var discardNextMedia = false
    private var recoveringForegroundClock = false

    private init() {}

    func start() {
        guard !running, !backgrounded else { return }
        wanted = true
        guard MirrorGroup.directory() != nil, let endpoint = MirrorGroup.endpointURL() else {
            status = "Error: mirroring App Group is unavailable"
            wanted = false
            return
        }
        session = UUID()
        let epoch = session
        let token = UUID().uuidString
        policy = MirrorReceivePolicy()
        client = nil; lastVideo = nil; awaitingVideoSince = nil; stale = false; paused = false
        videoFrames = 0; audioPackets = 0; droppedPackets = 0
        discardNextMedia = false; recoveringForegroundClock = false
        audioEnabled = false
        renderer.flush()
        renderer.setAudioEnabled(false)
        running = true
        status = "Starting preview"
        let host = MirrorHostTransport(endpoint: endpoint, token: token,
            event: { [weak self] event in
                guard let self, self.running, self.session == epoch else { return }
                switch event {
                case .ready: self.status = "Waiting for broadcast"
                case .connected(let id):
                    self.client = id
                    self.policy = MirrorReceivePolicy()
                    self.lastVideo = nil
                    self.awaitingVideoSince = ProcessInfo.processInfo.systemUptime
                    self.stale = false; self.paused = false
                    self.renderer.flush()
                    self.status = "Authenticating broadcast"
                case .disconnected(let id, let invalid):
                    guard self.client == id else { return }
                    self.client = nil
                    self.renderer.flush()
                    self.lastVideo = nil; self.awaitingVideoSince = nil
                    if invalid { self.droppedPackets += 1 }
                    if self.status != "Broadcast finished" {
                        self.status = invalid ? "Rejected invalid broadcast" : "Broadcast disconnected"
                    }
                case .failed:
                    self.teardown()
                    self.wanted = false
                    self.status = "Error: could not start mirroring receiver"
                }
            }, consume: { [weak self] packet, id in
                guard let self, self.running, self.session == epoch, self.client == id else { return false }
                return self.consume(packet, token: token)
            })
        transport = host
        host.start()
        timer = Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.checkStaleVideo() }
        }
    }

    func stop() {
        wanted = false
        teardown()
        status = "Stopped"
    }

    func setAudioEnabled(_ enabled: Bool) {
        audioEnabled = enabled
        renderer.setAudioEnabled(enabled)
    }

    func clearForBackground() {
        backgrounded = true
        transport?.setSuspended(true)
        guard !floatingPreviewActive else { return }
        renderer.flush()
        lastVideo = nil
        status = wanted ? "Preview suspended in background" : "Stopped"
    }

    func resumeFromBackground() {
        guard backgrounded else { return }
        backgrounded = false
        if !floatingPreviewActive {
            renderer.flush()
            lastVideo = nil
            awaitingVideoSince = ProcessInfo.processInfo.systemUptime
            stale = false
            policy.resetTiming()
            discardNextMedia = true
            recoveringForegroundClock = true
        }
        transport?.setSuspended(false)
        transport?.refreshEndpoint()
        if wanted && !running { start() }
        else if running { status = "Waiting for video" }
    }

    func floatingPreviewDidStop() {
        floatingPreviewActive = false
        if backgrounded { clearForBackground() }
    }

    private func teardown() {
        session = UUID()
        running = false
        timer?.invalidate(); timer = nil
        transport?.stop(); transport = nil
        client = nil; lastVideo = nil; awaitingVideoSince = nil
        renderer.flush()
    }

    private func consume(_ packet: MirrorPacket, token: String) -> Bool {
        do {
            let now = ProcessInfo.processInfo.systemUptime
            let media = packet.header.kind == .video || packet.header.kind == .audio
            let action = try policy.consume(packet, token: token, now: now)
            if discardNextMedia && media {
                discardNextMedia = false
                policy.resetTiming() // Preserve hello authentication while discarding the old clock.
                droppedPackets += 1
                return true
            }
            if backgrounded && !floatingPreviewActive && media {
                droppedPackets += 1
                return true
            }
            if recoveringForegroundClock && media {
                // If the first post-suspension packet was old, a forward discontinuity must
                // also reset the renderer before the next fresh packet re-anchors it.
                if case .dropped = action { renderer.flush() }
                else { recoveringForegroundClock = false }
            }
            switch action {
            case .dropped: droppedPackets += 1
            case .hello: status = "Waiting for video"
            case .paused:
                paused = true; renderer.flush(); lastVideo = nil; awaitingVideoSince = nil
                status = "Broadcast paused"
            case .resumed:
                paused = false; renderer.flush(); lastVideo = nil; awaitingVideoSince = now
                stale = false; status = "Waiting for video"
            case .finished:
                // Keep this one consumption alive long enough to ACK, then transport closes it.
                renderer.flush(); lastVideo = nil; awaitingVideoSince = nil
                status = "Broadcast finished"
            case .video:
                if stale { renderer.flush() }
                guard renderer.consume(packet) else { droppedPackets += 1; return true }
                videoFrames += 1; lastVideo = now; stale = false
                status = "Receiving preview"
            case .audio:
                guard !stale, !paused, lastVideo != nil else { droppedPackets += 1; return true }
                if renderer.consume(packet) { audioPackets += 1 } else { droppedPackets += 1 }
            }
            return true
        } catch {
            renderer.flush()
            status = "Rejected invalid broadcast"
            return false
        }
    }

    private func checkStaleVideo() {
        guard running, !backgrounded || floatingPreviewActive else { return }
        let now = ProcessInfo.processInfo.systemUptime
        if now - endpointRefreshed >= 15 {
            endpointRefreshed = now
            transport?.refreshEndpoint()
        }
        guard client != nil, !paused, !stale,
              let previous = lastVideo ?? awaitingVideoSince,
              ProcessInfo.processInfo.systemUptime - previous >= 1 else { return }
        stale = true
        renderer.flush()
        status = "Waiting for video — preview cleared"
    }
}

/// All transport state and descriptor operations are confined to one serial queue, including
/// across receiver restarts. No receive is issued while a main-actor consumption/ACK is pending.
private final class MirrorHostTransport: @unchecked Sendable {
    enum Event { case ready, connected(UUID), disconnected(UUID, Bool), failed }
    private static let queue = DispatchQueue(label: "com.alicious.streambox.mirror.receiver")
    private let logger = Logger(subsystem: "com.alicious.streambox.mirroring", category: "receiver")
    private let endpoint: URL
    private let token: String
    private let event: @MainActor (Event) -> Void
    private let consume: @MainActor (MirrorPacket, UUID) -> Bool
    private var listener: NWListener?
    private var connection: NWConnection?
    private var client: UUID?
    private var parser = MirrorParser()
    private var stopped = false
    private var deadline: DispatchSourceTimer?
    private var authenticated = false
    private var suspended = false
    private var partialPacket = false
    private var disconnectPending = false

    init(endpoint: URL, token: String, event: @escaping @MainActor (Event) -> Void,
         consume: @escaping @MainActor (MirrorPacket, UUID) -> Bool) {
        self.endpoint = endpoint; self.token = token; self.event = event; self.consume = consume
    }

    func start() { Self.queue.async { self.open() } }
    func stop() { Self.queue.async { self.close() } }

    func setSuspended(_ value: Bool) {
        Self.queue.async {
            self.suspended = value
            self.deadline?.cancel(); self.deadline = nil
            if !value, let id = self.client, !self.authenticated || self.partialPacket { self.armDeadline(id) }
        }
    }

    func refreshEndpoint() {
        Self.queue.async {
            guard !self.stopped, let port = self.listener?.port else { return }
            do { try self.publish(port.rawValue) } catch { self.fail() }
        }
    }

    private func emit(_ value: Event) {
        DispatchQueue.main.async { self.event(value) }
    }

    private func open() {
        guard !stopped else { return }
        do {
            try? FileManager.default.removeItem(at: endpoint)
            let parameters = NWParameters.tcp
            parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
            let listener = try NWListener(using: parameters)
            self.listener = listener
            listener.stateUpdateHandler = { [weak self] state in
                guard let self, !self.stopped else { return }
                switch state {
                case .ready:
                    self.logger.notice("Mirror listener ready")
                    guard let port = self.listener?.port else { self.fail(); return }
                    do {
                        try self.publish(port.rawValue)
                        self.emit(.ready)
                    } catch { self.fail() }
                case .failed: self.fail()
                default: break
                }
            }
            listener.newConnectionHandler = { [weak self] connection in
                guard let self, !self.stopped, self.client == nil else { connection.cancel(); return }
                self.logger.notice("Mirror client accepted")
                let id = UUID()
                self.connection = connection; self.client = id; self.parser = MirrorParser()
                self.authenticated = false; self.partialPacket = false; self.disconnectPending = false
                self.emit(.connected(id))
                connection.stateUpdateHandler = { [weak self] state in
                    guard let self, self.client == id, !self.stopped else { return }
                    switch state {
                    case .ready: self.armDeadline(id); self.receive(id)
                    case .failed, .cancelled: self.disconnect(id, invalid: false)
                    default: break
                    }
                }
                connection.start(queue: Self.queue)
            }
            listener.start(queue: Self.queue)
        } catch { fail() }
    }

    private func receive(_ id: UUID) {
        guard !stopped, client == id, let connection else { return }
        connection.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] bytes, _, complete, error in
            guard let self, !self.stopped, self.client == id else { return }
            do {
                let packets = try self.parser.append(bytes ?? Data())
                // Sender uses stop-and-wait. Pipelining is invalid and cannot queue main work.
                guard packets.count <= 1 else { self.disconnect(id, invalid: true); return }
                if let packet = packets.first {
                    self.partialPacket = false
                    self.deadline?.cancel(); self.deadline = nil
                    // Cheap authentication before crossing to main or decoding any media.
                    guard packet.header.token == self.token else { self.disconnect(id, invalid: true); return }
                    self.deliver(packet, id: id, eof: complete || error != nil)
                } else if complete || error != nil {
                    self.disconnect(id, invalid: false)
                } else {
                    if !self.partialPacket { self.partialPacket = true; self.armDeadline(id) }
                    self.receive(id)
                }
            } catch { self.disconnect(id, invalid: true) }
        }
    }

    private func deliver(_ packet: MirrorPacket, id: UUID, eof: Bool) {
        DispatchQueue.main.async {
            let accepted = self.consume(packet, id)
            Self.queue.async {
                guard !self.stopped, self.client == id else { return }
                guard accepted else { self.disconnect(id, invalid: true); return }
                if packet.header.kind == .hello { self.authenticated = true }
                do {
                    var header = MirrorHeader(kind: .ack)
                    header.token = self.token
                    let ack = try MirrorWire.encode(MirrorPacket(header: header, payload: Data()))
                    self.connection?.send(content: ack, completion: .contentProcessed { [weak self] error in
                        guard let self, !self.stopped, self.client == id else { return }
                        if error != nil || eof || (packet.header.kind == .status && packet.header.message == "finished") {
                            self.disconnect(id, invalid: false)
                        } else {
                            self.receive(id)
                        }
                    })
                } catch { self.disconnect(id, invalid: true) }
            }
        }
    }

    private func armDeadline(_ id: UUID) {
        deadline?.cancel()
        guard !suspended else { deadline = nil; return }
        let timer = DispatchSource.makeTimerSource(queue: Self.queue)
        timer.schedule(deadline: .now() + 3)
        timer.setEventHandler { [weak self] in self?.disconnect(id, invalid: false) }
        deadline = timer
        timer.resume()
    }

    private func disconnect(_ id: UUID, invalid: Bool) {
        guard client == id, !disconnectPending else { return }
        disconnectPending = true
        logger.notice("Mirror client disconnected, invalid=\(invalid)")
        deadline?.cancel(); deadline = nil
        connection?.stateUpdateHandler = nil
        connection?.cancel(); connection = nil
        parser = MirrorParser()
        // Hold the sole client slot until main has observed the disconnect. Repeated failed
        // connections cannot accumulate an unbounded queue of main-actor event callbacks.
        DispatchQueue.main.async {
            self.event(.disconnected(id, invalid))
            Self.queue.async {
                if self.client == id { self.client = nil; self.disconnectPending = false }
            }
        }
    }

    private func fail() { close(); emit(.failed) }
    private func close() {
        guard !stopped else { return }
        stopped = true
        deadline?.cancel(); deadline = nil
        listener?.stateUpdateHandler = nil; listener?.newConnectionHandler = nil
        listener?.cancel(); listener = nil
        connection?.stateUpdateHandler = nil; connection?.cancel(); connection = nil
        client = nil; parser = MirrorParser()
        // A retired transport must never remove a replacement transport's descriptor.
        if let data = try? Data(contentsOf: endpoint),
           let stored = try? JSONDecoder().decode(MirrorEndpoint.self, from: data), stored.token == token {
            try? FileManager.default.removeItem(at: endpoint)
        }
    }

    private func publish(_ port: UInt16) throws {
        let data = try JSONEncoder().encode(MirrorEndpoint(port: port, token: token, createdAt: Date()))
        let temporary = endpoint.deletingLastPathComponent().appendingPathComponent(".mirror-\(UUID().uuidString)")
        let fd = Darwin.open(temporary.path, O_CREAT | O_EXCL | O_WRONLY | O_NOFOLLOW, S_IRUSR | S_IWUSR)
        guard fd >= 0 else { throw MirrorReceivePolicy.Invalid.packet }
        defer { Darwin.close(fd); try? FileManager.default.removeItem(at: temporary) }
        try data.withUnsafeBytes { bytes in
            var offset = 0
            while offset < bytes.count {
                let count = Darwin.write(fd, bytes.baseAddress!.advanced(by: offset), bytes.count - offset)
                if count < 0 && errno == EINTR { continue }
                guard count > 0 else { throw MirrorReceivePolicy.Invalid.packet }
                offset += count
            }
        }
        guard Darwin.rename(temporary.path, endpoint.path) == 0 else { throw MirrorReceivePolicy.Invalid.packet }
    }
}
#endif
