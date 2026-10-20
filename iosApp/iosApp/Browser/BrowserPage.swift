import Foundation

/// These values may contain signed URLs. Diagnostic descriptions must never expose their contents.
struct BrowserCandidate: CustomStringConvertible {
    let url: URL
    var description: String { "BrowserCandidate(<redacted>)" }
}

final class BrowserLifetime {
    private(set) var token = 0
    private var alive = true
    private(set) var handoffInProgress = false
    func beginHandoff(_ value: Int) -> Bool {
        guard accepts(value), !handoffInProgress else { return false }
        handoffInProgress = true
        return true
    }
    func cancelHandoff() { handoffInProgress = false }
    func invalidate() { token &+= 1; cancelHandoff() }
    func accepts(_ value: Int) -> Bool { alive && value == token }
    func close() { invalidate(); alive = false }
}

enum BrowserPage {
    static func url(_ input: String) -> URL? {
        guard input.utf8.count <= 4096,
              !input.unicodeScalars.contains(where: { $0.value < 32 || $0.value == 127 }),
              !input.contains("\\") else { return nil }
        let value = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, !value.hasPrefix("//"), !value.contains(where: { $0.isWhitespace }) else { return nil }
        let candidate: String
        if value.contains("://") { candidate = value }
        else {
            if value.range(of: "^[A-Za-z][A-Za-z0-9+.-]*:", options: .regularExpression) != nil,
               value.range(of: "^[^/:?#]+:[0-9]+(?:[/?#].*)?$", options: .regularExpression) == nil { return nil }
            candidate = "https://" + value
        }
        guard candidate.utf8.count <= 4096, let parts = URLComponents(string: candidate),
              let scheme = parts.scheme?.lowercased(), ["http", "https"].contains(scheme),
              let host = parts.host, !host.isEmpty, parts.user == nil, parts.password == nil,
              let authority = candidate.range(of: "^https?://[^/?#]+", options: [.regularExpression, .caseInsensitive]),
              !candidate[authority].contains("@"), let url = parts.url else { return nil }
        return url
    }

    static func candidates(_ values: Any?) -> [BrowserCandidate] {
        guard let strings = values as? [String], strings.count <= 128 else { return [] }
        var seen = Set<String>()
        return strings.prefix(128).compactMap { text -> BrowserCandidate? in
            guard let url = url(text), seen.insert(url.absoluteString).inserted else { return nil }
            return BrowserCandidate(url: url)
        }.prefix(16).map { $0 }
    }

    // Installed at document start in the isolated client world; pages cannot reset this WeakSet.
    static let protectionScript = #"""
    // Deny ordinary file-input interactions on older WebKit too; the native open-panel delegate
    // below iOS18.4 is unavailable. This is UI suppression, not an adversarial page sandbox.
    document.addEventListener('click', function(e) {
        if (e.target && e.target.closest && e.target.closest('input[type="file"]')) {
            e.preventDefault(); e.stopImmediatePropagation();
        }
    }, true);
    document.addEventListener('change', function(e) {
        if (e.target && e.target.type === 'file') {
            e.target.value = ''; e.stopImmediatePropagation();
        }
    }, true);
    window.__streamboxEncrypted = new WeakSet();
    document.addEventListener('encrypted', function(e) {
        if (e.target) window.__streamboxEncrypted.add(e.target);
    }, true);
    """#

    // Function body for WKWebView.callAsyncJavaScript, in WKContentWorld.defaultClient.
    static let scanScript = #"""
    const found = [], seen = new Set();
    let documents = 0;
    function add(value, base) {
        if (typeof value !== 'string' || value.length > 4096 || found.length >= 16) return;
        try {
            const u = new URL(value, base);
            if (!['http:', 'https:'].includes(u.protocol) || u.username || u.password || seen.has(u.href)) return;
            seen.add(u.href); found.push(u.href);
        } catch (_) {}
    }
    function scan(doc, depth) {
        if (!doc || depth > 3 || documents++ >= 16) return;
        const win = doc.defaultView;
        for (const video of Array.from(doc.querySelectorAll('video')).slice(0, 128)) {
            if (video.mediaKeys || (win.__streamboxEncrypted && win.__streamboxEncrypted.has(video))) continue;
            if (video.currentSrc) add(video.currentSrc, doc.baseURI);
            if (video.getAttribute('src')) add(video.getAttribute('src'), doc.baseURI);
            for (const source of Array.from(video.querySelectorAll('source')).slice(0, 16)) {
                if (source.getAttribute('src')) add(source.getAttribute('src'), doc.baseURI);
            }
        }
        for (const frame of Array.from(doc.querySelectorAll('iframe')).slice(0, 16)) {
            try {
                if (frame.contentWindow.location.origin === window.location.origin) scan(frame.contentDocument, depth + 1);
            } catch (_) {}
        }
    }
    scan(document, 0);
    return found;
    """#
}
