import Foundation

/// Content-free mirroring measurements: capture→enqueue latencies and sender memory footprint.
/// Holds only numbers — never frame bytes, per-frame dimensions, app names or titles.
struct MirrorMetrics {
    struct Summary: Equatable {
        let samples: Int
        let p50Millis: Double
        let p95Millis: Double
        let maxMillis: Double
        let peakFootprintBytes: Int64
    }

    static let capacity = 512
    private static let maximumLatencyMicros: Int64 = 10_000_000

    private var latencies: [Double] = []
    private var next = 0
    private var peakFootprint: Int64 = 0

    init() { latencies.reserveCapacity(Self.capacity) }

    /// Both clocks are the device-wide `systemUptime` in microseconds. Unstamped (0), negative and
    /// implausible (> 10 s) deltas are ignored.
    mutating func recordLatency(captureMicros: Int64, enqueueMicros: Int64) {
        guard captureMicros > 0, enqueueMicros >= captureMicros else { return }
        let delta = enqueueMicros - captureMicros
        guard delta <= Self.maximumLatencyMicros else { return }
        let millis = Double(delta) / 1000
        if latencies.count < Self.capacity {
            latencies.append(millis)
        } else {
            latencies[next] = millis
        }
        next = (next + 1) % Self.capacity
    }

    mutating func recordFootprint(_ bytes: Int64) {
        guard bytes > 0 else { return }
        peakFootprint = max(peakFootprint, bytes)
    }

    func summary() -> Summary? {
        guard !latencies.isEmpty || peakFootprint > 0 else { return nil }
        let sorted = latencies.sorted()
        return Summary(samples: sorted.count,
                       p50Millis: Self.percentile(sorted, 0.50),
                       p95Millis: Self.percentile(sorted, 0.95),
                       maxMillis: sorted.last ?? 0,
                       peakFootprintBytes: peakFootprint)
    }

    /// Linear interpolation between closest ranks on a sorted copy.
    private static func percentile(_ sorted: [Double], _ p: Double) -> Double {
        guard !sorted.isEmpty else { return 0 }
        let rank = p * Double(sorted.count - 1)
        let lower = Int(rank.rounded(.down))
        let upper = min(lower + 1, sorted.count - 1)
        return sorted[lower] + (sorted[upper] - sorted[lower]) * (rank - Double(lower))
    }
}
