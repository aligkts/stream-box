import UIKit
import WebKit
import Shared

/// One temporary phone browser. Never instantiate or attach it in the car scene.
@MainActor
final class BrowserController: UIViewController, WKNavigationDelegate, WKUIDelegate, UITextFieldDelegate {
    private let lifetime = BrowserLifetime()
    private var web: WKWebView?
    private var observations: [NSKeyValueObservation] = []
    private var notifications: [NSObjectProtocol] = []
    private var interruptions: Cancellable?
    private var directMedia: URL?
    private var handoffInProgress: Bool { lifetime.handoffInProgress }
    private var pageSuspended = false
    private let address = UITextField()
    private let status = UILabel()
    private let toolbar = UIStackView()
    private var backButton: UIButton!
    private var forwardButton: UIButton!
    private var reloadButton: UIButton!
    private var onPlaying: ((Bool) -> Void)?

    init(onPlaying: @escaping (Bool) -> Void) {
        self.onPlaying = onPlaying
        super.init(nibName: nil, bundle: nil)
        modalPresentationStyle = .fullScreen
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is unavailable") }

    static func install() {
        guard UIDevice.current.userInterfaceIdiom == .phone else { return }
        BrowserControl.shared.open = { callback in
            guard let scene = UIApplication.shared.connectedScenes.first(where: {
                $0.session.role == .windowApplication && $0.activationState == .foregroundActive
            }) as? UIWindowScene, var host = scene.keyWindow?.rootViewController else { return }
            while let presented = host.presentedViewController { host = presented }
            guard !(host is BrowserController), !(host is UIAlertController) else { return }
            BrowserBridge.shared.prepare()
            host.present(BrowserController { _ = callback(KotlinBoolean(bool: $0)) }, animated: true)
        }
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 0.05, green: 0.05, blue: 0.06, alpha: 1)
        overrideUserInterfaceStyle = .dark
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true
        config.allowsPictureInPictureMediaPlayback = false
        config.allowsAirPlayForMediaPlayback = false
        config.mediaTypesRequiringUserActionForPlayback = .all
        config.preferences.javaScriptCanOpenWindowsAutomatically = false
        config.userContentController.addUserScript(WKUserScript(
            source: BrowserPage.protectionScript, injectionTime: .atDocumentStart,
            forMainFrameOnly: false, in: .defaultClient
        ))
        let browser = WKWebView(frame: .zero, configuration: config)
        web = browser
        browser.navigationDelegate = self
        browser.uiDelegate = self
        if #available(iOS 16.4, *) { browser.isInspectable = false }
        browser.isOpaque = false
        browser.backgroundColor = .black
        address.placeholder = "Website URL"
        address.accessibilityLabel = "Website URL"
        address.borderStyle = .roundedRect
        address.keyboardType = .URL
        address.autocorrectionType = .no
        address.autocapitalizationType = .none
        address.textContentType = .URL
        address.returnKeyType = .go
        address.delegate = self
        address.clearButtonMode = .whileEditing
        let close = UIButton(type: .system)
        close.setTitle("Close", for: .normal)
        close.addTarget(self, action: #selector(closeBrowser), for: .touchUpInside)
        let go = UIButton(type: .system)
        go.setTitle("Go", for: .normal)
        go.addTarget(self, action: #selector(goToAddress), for: .touchUpInside)
        let header = UIStackView(arrangedSubviews: [close, address, go])
        header.spacing = 8
        close.widthAnchor.constraint(equalToConstant: 56).isActive = true
        go.widthAnchor.constraint(equalToConstant: 44).isActive = true
        status.text = "Compatible videos only · Favorites are saved on this device"
        status.font = .preferredFont(forTextStyle: .caption1)
        status.textColor = .secondaryLabel
        status.numberOfLines = 2
        toolbar.axis = .horizontal
        toolbar.distribution = .fillEqually
        toolbar.spacing = 4
        backButton = control("Back", symbol: "chevron.left", action: #selector(back))
        forwardButton = control("Forward", symbol: "chevron.right", action: #selector(forward))
        reloadButton = control("Reload", symbol: "arrow.clockwise", action: #selector(reload))
        [backButton!, forwardButton!, reloadButton!,
         control("Favorites", symbol: "book", action: #selector(showFavorites)),
         control("Save favorite", symbol: "star", action: #selector(saveFavorite)),
         control("Find video", symbol: "play.rectangle", action: #selector(findVideo))]
            .forEach { toolbar.addArrangedSubview($0) }

        for child in [header, status, browser, toolbar] {
            child.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(child)
        }
        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            header.topAnchor.constraint(equalTo: safe.topAnchor), header.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: 8),
            header.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -8), header.heightAnchor.constraint(equalToConstant: 48),
            status.topAnchor.constraint(equalTo: header.bottomAnchor, constant: 4), status.leadingAnchor.constraint(equalTo: header.leadingAnchor),
            status.trailingAnchor.constraint(equalTo: header.trailingAnchor), status.heightAnchor.constraint(greaterThanOrEqualToConstant: 28),
            toolbar.bottomAnchor.constraint(equalTo: safe.bottomAnchor), toolbar.leadingAnchor.constraint(equalTo: safe.leadingAnchor),
            toolbar.trailingAnchor.constraint(equalTo: safe.trailingAnchor), toolbar.heightAnchor.constraint(equalToConstant: 48),
            browser.topAnchor.constraint(equalTo: status.bottomAnchor, constant: 4), browser.leadingAnchor.constraint(equalTo: safe.leadingAnchor),
            browser.trailingAnchor.constraint(equalTo: safe.trailingAnchor), browser.bottomAnchor.constraint(equalTo: toolbar.topAnchor)
        ])
        observations = [
            browser.observe(\.canGoBack, options: [.initial, .new]) { [weak self] _, _ in Task { @MainActor in self?.updateControls() } },
            browser.observe(\.canGoForward, options: [.initial, .new]) { [weak self] _, _ in Task { @MainActor in self?.updateControls() } },
            browser.observe(\.isLoading, options: [.initial, .new]) { [weak self] _, _ in Task { @MainActor in self?.updateControls() } }
        ]
        interruptions = BrowserBridge.shared.observeInterruptions { [weak self] in self?.suspendForBackground() }
        notifications.append(NotificationCenter.default.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.suspendForBackground() }
        })
        notifications.append(NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, self.pageSuspended else { return }
                self.status.text = "Page paused · Reload to continue"
            }
        })
    }

    private func control(_ title: String, symbol: String, action: Selector) -> UIButton {
        let button = UIButton(type: .system)
        button.setImage(UIImage(systemName: symbol), for: .normal)
        button.accessibilityLabel = title
        button.addTarget(self, action: action, for: .touchUpInside)
        return button
    }

    private func updateControls() {
        backButton?.isEnabled = web?.canGoBack == true
        forwardButton?.isEnabled = web?.canGoForward == true
        reloadButton?.setImage(UIImage(systemName: web?.isLoading == true ? "xmark" : "arrow.clockwise"), for: .normal)
        reloadButton?.accessibilityLabel = web?.isLoading == true ? "Stop loading" : "Reload"
    }

    @objc private func goToAddress() {
        guard let url = BrowserPage.url(address.text ?? ""), !handoffInProgress else {
            status.text = "Enter an HTTP or HTTPS website URL without a username or password."
            return
        }
        view.endEditing(true)
        load(url)
    }
    func textFieldShouldReturn(_ textField: UITextField) -> Bool { goToAddress(); return true }
    private func load(_ url: URL) {
        guard let web, !handoffInProgress else { return }
        lifetime.invalidate()
        directMedia = nil
        // Another source may have started while this browser was suspended (e.g. a DLNA cast).
        // Every explicit page resume takes audio ownership again before unsuspending WebKit.
        BrowserBridge.shared.prepare()
        pageSuspended = false
        let token = lifetime.token
        web.setAllMediaPlaybackSuspended(false) { [weak self, weak web] in
            guard let self, let web, self.lifetime.accepts(token), !self.handoffInProgress else { return }
            web.load(URLRequest(url: url))
        }
    }
    @objc private func back() { guard !handoffInProgress else { return }; web?.goBack() }
    @objc private func forward() { guard !handoffInProgress else { return }; web?.goForward() }
    @objc private func reload() {
        guard let web, !handoffInProgress else { return }
        if web.isLoading { web.stopLoading(); return }
        if let url = web.url ?? BrowserPage.url(address.text ?? "") { load(url) }
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard !handoffInProgress, let raw = action.request.url?.absoluteString, BrowserPage.url(raw) != nil,
              !action.shouldPerformDownload else { decisionHandler(.cancel); return }
        if action.targetFrame == nil {
            decisionHandler(.cancel)
            webView.load(action.request)
            return
        }
        decisionHandler(.allow)
    }
    func webView(_ webView: WKWebView, decidePolicyFor response: WKNavigationResponse, decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        let mime = response.response.mimeType?.lowercased() ?? ""
        if response.isForMainFrame, mime.hasPrefix("video/") || ["application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl"].contains(mime) {
            directMedia = response.response.url.flatMap { BrowserPage.url($0.absoluteString) }
            if let directMedia { address.text = directMedia.absoluteString; status.text = "Video link found · Tap Find video" }
            decisionHandler(.cancel)
            return
        }
        decisionHandler(response.canShowMIMEType ? .allow : .cancel)
    }
    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        lifetime.invalidate()
        directMedia = nil
        if !handoffInProgress { presentedViewController?.dismiss(animated: false) }
        status.text = "Loading… · Compatible videos only"
    }
    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) { address.text = webView.url?.absoluteString }
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { status.text = "Compatible videos only" }
    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { loadFailed(error) }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { loadFailed(error) }
    private func loadFailed(_ error: Error) {
        if (error as NSError).code != NSURLErrorCancelled { status.text = "Couldn’t load this page. Tap Reload to retry." }
    }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        lifetime.invalidate(); directMedia = nil
        status.text = "Page stopped. Tap Reload to retry."
    }
    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin, initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType, decisionHandler: @escaping (WKPermissionDecision) -> Void) { decisionHandler(.deny) }
    @available(iOS 18.4, *)
    func webView(_ webView: WKWebView, runOpenPanelWith parameters: WKOpenPanelParameters, initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping ([URL]?) -> Void) { completionHandler(nil) }

    @objc private func findVideo() {
        guard !handoffInProgress, !pageSuspended, let web else { return }
        lifetime.invalidate()
        let token = lifetime.token
        if let directMedia { showCandidates([BrowserCandidate(url: directMedia)], token: token); return }
        web.callAsyncJavaScript(BrowserPage.scanScript, arguments: [:], in: nil, in: .defaultClient) { [weak self] result in
            guard let self, self.lifetime.accepts(token), !self.pageSuspended else { return }
            let values: Any?
            switch result { case .success(let value): values = value; case .failure: values = nil }
            self.showCandidates(BrowserPage.candidates(values), token: token)
        }
    }
    private func showCandidates(_ candidates: [BrowserCandidate], token: Int) {
        guard lifetime.accepts(token), presentedViewController == nil else { return }
        guard !candidates.isEmpty else {
            message("No transferable video found. This page may use protected or unsupported playback.")
            return
        }
        let sheet = UIAlertController(title: "Compatible videos", message: "Choose a video to play in StreamBox.", preferredStyle: .actionSheet)
        for (index, candidate) in candidates.enumerated() {
            sheet.addAction(UIAlertAction(title: "Video \(index + 1)", style: .default) { [weak self] _ in
                guard let self, self.lifetime.accepts(token) else { return }
                self.chooseDestination(candidate, token: token)
            })
        }
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        presentSheet(sheet)
    }
    private func chooseDestination(_ candidate: BrowserCandidate, token: Int) {
        let sheet = UIAlertController(title: "Browser video", message: "Protected videos and sites requiring browser sign-in may not transfer.", preferredStyle: .actionSheet)
        sheet.addAction(UIAlertAction(title: "Play on phone", style: .default) { [weak self] _ in self?.handoff(candidate, onCar: false, token: token) })
        let car = UIAlertAction(title: "Play on car", style: .default) { [weak self] _ in self?.handoff(candidate, onCar: true, token: token) }
        car.isEnabled = BrowserBridge.shared.carConnected
        sheet.addAction(car)
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        presentSheet(sheet)
    }
    private func handoff(_ candidate: BrowserCandidate, onCar: Bool, token: Int) {
        guard lifetime.accepts(token), !handoffInProgress, !pageSuspended, let web,
              UIApplication.shared.applicationState == .active,
              !onCar || BrowserBridge.shared.carConnected else { return }
        guard lifetime.beginHandoff(token) else { return }
        web.stopLoading()
        web.setAllMediaPlaybackSuspended(true) { [weak self, weak web] in
            guard let self, let web, self.lifetime.accepts(token) else { return }
            web.closeAllMediaPresentations {
                guard self.lifetime.accepts(token), UIApplication.shared.applicationState == .active,
                      !onCar || BrowserBridge.shared.carConnected else {
                    self.lifetime.cancelHandoff()
                    self.status.text = "Transfer cancelled. Tap Reload to continue."
                    return
                }
                self.teardownWeb()
                self.dismiss(animated: true) {
                    let valid = self.lifetime.accepts(token) && UIApplication.shared.applicationState == .active &&
                        (!onCar || BrowserBridge.shared.carConnected)
                    let callback = self.onPlaying
                    self.dispose()
                    guard valid, BrowserBridge.shared.play(url: candidate.url.absoluteString, onCar: onCar) else { return }
                    callback?(!onCar)
                }
            }
        }
    }

    @objc private func saveFavorite() {
        guard !handoffInProgress, let url = web?.url.flatMap({ BrowserPage.url($0.absoluteString) }) else {
            message("Open a page before saving a favorite."); return
        }
        let token = lifetime.token
        let sheet = UIAlertController(title: "Save favorite", message: "This exact URL will be saved on this device:\n\(url.absoluteString)", preferredStyle: .alert)
        sheet.addTextField { $0.text = String((self.web?.title ?? "Favorite").prefix(120)); $0.placeholder = "Title" }
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        sheet.addAction(UIAlertAction(title: "Save", style: .default) { [weak self, weak sheet] _ in
            guard let self, self.lifetime.accepts(token) else { return }
            BrowserBridge.shared.save(url: url.absoluteString, title: sheet?.textFields?.first?.text ?? "Favorite") { [weak self] saved in
                guard let self, self.lifetime.accepts(token) else { return }
                self.status.text = saved.boolValue ? "Favorite saved" : "Couldn’t save favorite. Limit: 50."
            }
        })
        present(sheet, animated: true)
    }
    @objc private func showFavorites() {
        guard !handoffInProgress else { return }
        let token = lifetime.token
        BrowserBridge.shared.load { [weak self] favorites in
            guard let self, self.lifetime.accepts(token), self.presentedViewController == nil else { return }
            let sheet = UIAlertController(title: "Favorites", message: favorites.isEmpty ? "No favorites yet. Open a page and tap Save." : "Saved on this device", preferredStyle: .actionSheet)
            for favorite in favorites {
                sheet.addAction(UIAlertAction(title: favorite.title, style: .default) { [weak self] _ in
                    self?.favoriteActions(favorite, token: token)
                })
            }
            sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
            self.presentSheet(sheet)
        }
    }
    private func favoriteActions(_ favorite: BrowserFavorite, token: Int) {
        guard lifetime.accepts(token), let url = BrowserPage.url(favorite.url) else { return }
        let sheet = UIAlertController(title: favorite.title, message: favorite.url, preferredStyle: .actionSheet)
        sheet.addAction(UIAlertAction(title: "Open", style: .default) { [weak self] _ in
            guard let self, self.lifetime.accepts(token) else { return }; self.load(url)
        })
        sheet.addAction(UIAlertAction(title: "Remove favorite", style: .destructive) { [weak self] _ in
            guard let self, self.lifetime.accepts(token) else { return }
            BrowserBridge.shared.remove(url: favorite.url) { [weak self] removed in
                guard let self, self.lifetime.accepts(token) else { return }
                self.status.text = removed.boolValue ? "Favorite removed" : "Couldn’t remove favorite."
            }
        })
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        presentSheet(sheet)
    }
    private func presentSheet(_ sheet: UIAlertController) {
        sheet.popoverPresentationController?.sourceView = toolbar
        sheet.popoverPresentationController?.sourceRect = toolbar.bounds
        present(sheet, animated: true)
    }
    private func message(_ text: String) {
        guard presentedViewController == nil else { return }
        let alert = UIAlertController(title: "Browser", message: text, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        present(alert, animated: true)
    }
    private func suspendForBackground() {
        lifetime.invalidate()
        directMedia = nil
        lifetime.cancelHandoff()
        pageSuspended = true
        web?.stopLoading()
        web?.setAllMediaPlaybackSuspended(true, completionHandler: nil)
        web?.closeAllMediaPresentations(completionHandler: nil)
        presentedViewController?.dismiss(animated: false)
    }
    @objc private func closeBrowser() {
        dispose()
        dismiss(animated: true)
    }
    private func dispose() {
        lifetime.close()
        onPlaying = nil
        observations.removeAll()
        notifications.forEach { NotificationCenter.default.removeObserver($0) }
        notifications.removeAll()
        interruptions?.cancel()
        interruptions = nil
        web?.stopLoading()
        web?.setAllMediaPlaybackSuspended(true, completionHandler: nil)
        web?.closeAllMediaPresentations(completionHandler: nil)
        teardownWeb()
        directMedia = nil
        address.text = nil
    }
    private func teardownWeb() {
        observations.removeAll()
        web?.navigationDelegate = nil
        web?.uiDelegate = nil
        web?.configuration.userContentController.removeAllUserScripts()
        web?.removeFromSuperview()
        web = nil
        directMedia = nil
        address.text = nil
    }
    deinit { notifications.forEach { NotificationCenter.default.removeObserver($0) } }
}
