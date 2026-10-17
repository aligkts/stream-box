// Standalone simulator probe of real AVPlayer failures. No StreamBox production modules are imported.
// Records only case names, error domains/codes and HTTP status; never URLs or error descriptions.
import UIKit
import AVFoundation

@main
final class ProbeApp: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    // (case name, path below the loopback base URL, expected kinds)
    private let cases: [(String, String, [String])] = [
        ("mkv", "/owned.mkv", ["Container", "Codec"]),
        ("progressiveTsNoRange", "/norange/owned.ts", ["Transport", "Container"]),
        ("hls403", "/status/403/owned.m3u8", ["Auth"]),
        ("hls404", "/status/404/owned.m3u8", ["Missing"]),
        ("closedPort", "/unreachable/owned.m3u8", ["Network"]),
    ]
    private let player = AVPlayer()
    private let label = UILabel()
    private var timer: Timer?
    private var index = 0
    private var since = ProcessInfo.processInfo.systemUptime
    private var rows: [[String: Any]] = []
    private var baseURL = ""
    private var runID = ""
    private var documents: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }
    private var now: Double { ProcessInfo.processInfo.systemUptime }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let args = ProcessInfo.processInfo.arguments
        guard args.count == 3, let url = URL(string: args[1]), url.scheme == "http", url.host == "127.0.0.1", url.user == nil, url.password == nil else { return false }
        baseURL = args[1]; runID = args[2]
        let controller = UIViewController()
        controller.view.backgroundColor = .black
        label.translatesAutoresizingMaskIntoConstraints = false
        label.textColor = .white; label.numberOfLines = 0
        controller.view.addSubview(label)
        NSLayoutConstraint.activate([
            label.centerYAnchor.constraint(equalTo: controller.view.centerYAnchor),
            label.leadingAnchor.constraint(equalTo: controller.view.leadingAnchor, constant: 20),
            label.trailingAnchor.constraint(equalTo: controller.view.trailingAnchor, constant: -20)
        ])
        window = UIWindow(frame: UIScreen.main.bounds); window?.rootViewController = controller; window?.makeKeyAndVisible()
        player.isMuted = true
        begin()
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }
        return true
    }

    private func begin() {
        since = now
        player.replaceCurrentItem(with: AVPlayerItem(url: URL(string: baseURL + cases[index].1)!))
        player.play()
    }

    private static func chain(_ error: NSError) -> [[String: Any]] {
        var codes: [[String: Any]] = []
        var current = error.userInfo[NSUnderlyingErrorKey] as? NSError
        while let e = current, codes.count < 5 {
            codes.append(["domain": e.domain, "code": e.code])
            current = e.userInfo[NSUnderlyingErrorKey] as? NSError
        }
        return codes
    }

    private func tick() {
        guard let item = player.currentItem else { return }
        let (name, _, expected) = cases[index]
        label.text = "Native error probe\n\(name) · \(Int(now - since)) s"
        var row: [String: Any] = ["case": name, "expected": expected]
        if item.status == .failed, let error = item.error as NSError? {
            row["domain"] = error.domain; row["code"] = error.code
            row["underlying"] = Self.chain(error)
            let status = item.errorLog()?.events.last?.errorStatusCode ?? 0
            row["httpStatus"] = (400...599).contains(status) ? status : NSNull()
            row["errorLogEvents"] = item.errorLog()?.events.count ?? 0; row["errorLogLastStatus"] = status
            row["failed"] = true
        } else if item.status == .readyToPlay && player.currentTime().seconds > 0.5 {
            row["failed"] = false; row["failure"] = "fixture played; no native error"
        } else if now - since > 20 {
            row["failed"] = false; row["failure"] = "no failure within 20 s (status \(item.status.rawValue))"
        } else { return }
        rows.append(row)
        player.replaceCurrentItem(with: nil)
        index += 1
        if index == cases.count { finish() } else { begin() }
    }

    private func finish() {
        timer?.invalidate(); timer = nil
        let result: [String: Any] = ["runID": runID, "scope": "standalone AVPlayer simulator error-chain probe", "results": rows,
            "allPassed": rows.count == cases.count && rows.allSatisfy { $0["failed"] as? Bool == true }]
        do {
            let data = try JSONSerialization.data(withJSONObject: result, options: [.prettyPrinted, .sortedKeys])
            try data.write(to: documents.appendingPathComponent("results.json"), options: .atomic)
            label.text = "Native error probe finished. Runner will terminate this app."
        } catch { label.text = "Result write failed" }
    }
}
