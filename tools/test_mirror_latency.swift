import Foundation

/// Content-free metrics ring: only timings and byte counts.
@main struct MirrorLatencyChecks {
    static func near(_ a: Double, _ b: Double, _ tolerance: Double) -> Bool { abs(a - b) <= tolerance }
    static func main() {
        var metrics = MirrorMetrics()
        precondition(metrics.summary() == nil, "empty ring has no summary")
        for ms in 10...109 { metrics.recordLatency(captureMicros: 1_000_000, enqueueMicros: 1_000_000 + Int64(ms) * 1000) }
        guard let s = metrics.summary() else { fatalError("FAIL: no summary") }
        precondition(s.samples == 100, "samples \(s.samples)")
        precondition(near(s.p50Millis, 59.5, 0.5), "p50 \(s.p50Millis)")
        precondition(near(s.p95Millis, 104, 0.5), "p95 \(s.p95Millis)")
        precondition(s.maxMillis == 109, "max \(s.maxMillis)")
        // Unstamped (legacy) headers, negative and implausible deltas are ignored.
        metrics.recordLatency(captureMicros: 0, enqueueMicros: 5_000_000)
        metrics.recordLatency(captureMicros: 5_000_000, enqueueMicros: 4_000_000)
        metrics.recordLatency(captureMicros: 1_000_000, enqueueMicros: 12_000_000)
        precondition(metrics.summary()!.samples == 100, "ignored samples changed count")
        var ring = MirrorMetrics()
        for i in 0..<600 { ring.recordLatency(captureMicros: 1_000_000, enqueueMicros: 1_000_000 + Int64(i % 50) * 1000) }
        precondition(ring.summary()!.samples == MirrorMetrics.capacity && MirrorMetrics.capacity == 512, "ring capacity")
        ring.recordFootprint(30 * 1_048_576); ring.recordFootprint(20 * 1_048_576)
        precondition(ring.summary()!.peakFootprintBytes == 30 * 1_048_576, "peak footprint")
        var footprintOnly = MirrorMetrics()
        footprintOnly.recordFootprint(-1)
        precondition(footprintOnly.summary() == nil, "negative footprint ignored")
        footprintOnly.recordFootprint(1_048_576)
        precondition(footprintOnly.summary()?.samples == 0 && footprintOnly.summary()?.peakFootprintBytes == 1_048_576, "footprint without latency")
        print("PASS: mirror latency checks")
    }
}
