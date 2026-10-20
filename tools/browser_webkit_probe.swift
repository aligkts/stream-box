// Real iOS WebKit against the owned loopback fixture; no app UI or physical audio/car claim.
import UIKit
import WebKit

@main @MainActor final class BrowserWebKitProbe: UIResponder, UIApplicationDelegate, WKNavigationDelegate {
    var window: UIWindow?
    private var web: WKWebView?
    private var loaded: CheckedContinuation<Bool,Never>?
    private var checks: [String:Bool] = [:]
    private let runID = CommandLine.arguments.dropFirst().first ?? ""
    private var documents: URL { FileManager.default.urls(for:.documentDirectory,in:.userDomainMask)[0] }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey:Any]?) -> Bool {
        let host=UIViewController(); host.view.backgroundColor = .black
        let window=UIWindow(frame:UIScreen.main.bounds); window.rootViewController=host; window.makeKeyAndVisible(); self.window=window
        Task { await run() }
        return true
    }
    private func fresh() -> WKWebView {
        let config=WKWebViewConfiguration(); config.websiteDataStore = .nonPersistent()
        config.userContentController.addUserScript(WKUserScript(source:BrowserPage.protectionScript,injectionTime:.atDocumentStart,forMainFrameOnly:false,in:.defaultClient))
        let web=WKWebView(frame:window!.bounds,configuration:config); web.navigationDelegate=self
        window!.rootViewController!.view.addSubview(web); self.web=web; return web
    }
    private func navigate(_ web: WKWebView, _ path: String) async -> Bool {
        await withCheckedContinuation { continuation in
            loaded=continuation; web.load(URLRequest(url:URL(string:"http://127.0.0.1:8766"+path)!))
        }
    }
    func webView(_ webView: WKWebView,didFinish navigation: WKNavigation!) { loaded?.resume(returning:true); loaded=nil }
    func webView(_ webView: WKWebView,didFailProvisionalNavigation navigation: WKNavigation!,withError error: Error) { loaded?.resume(returning:false); loaded=nil }
    private func scan(_ web: WKWebView) async throws -> Any {
        try await withCheckedThrowingContinuation { continuation in
            web.callAsyncJavaScript(BrowserPage.scanScript,arguments:[:],in:nil,in:.defaultClient) { result in
                switch result {
                case .success(let value): continuation.resume(returning:value)
                case .failure: continuation.resume(throwing:NSError(domain:"BrowserProbe",code:1))
                }
            }
        }
    }
    private func run() async {
        let first=fresh()
        checks["load_owned_page"]=await navigate(first,"/")
        do {
            let initial=try await scan(first)
            let urls=BrowserPage.candidates(initial).map { $0.url.path }
            checks["relative_dedup_same_origin"]=Set(urls)==Set(["/clip.mp4","/frame-video.mp4"])
            checks["protected_and_blob_omitted"] = !urls.contains("/protected.mp4") && urls.count==2
            _=try await first.evaluateJavaScript("document.querySelector('button').click()")
            let dynamic=try await scan(first)
            checks["dynamic_video"]=BrowserPage.candidates(dynamic).contains { $0.url.path=="/dynamic.mp4" }
            let blocked=try await first.evaluateJavaScript("(()=>{let i=document.createElement('input');i.type='file';document.body.append(i);return !i.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));})()")
            checks["ordinary_file_input_blocked"]=(blocked as? Bool)==true
            let cookies=await first.configuration.websiteDataStore.httpCookieStore.allCookies()
            checks["temporary_cookie_created"]=cookies.contains { $0.name=="fixture" }
            first.navigationDelegate=nil;first.removeFromSuperview();self.web=nil
            let second=fresh()
            checks["fresh_cookie_page_loaded"]=await navigate(second,"/cookie")
            let text=try await second.evaluateJavaScript("document.body.innerText")
            checks["fresh_store_no_cookies"]=(text as? String)?.contains("No temporary cookie")==true
            checks["fresh_store_no_back_history"] = !second.canGoBack
            second.navigationDelegate=nil;second.removeFromSuperview();self.web=nil
        } catch { checks["webkit_operations_completed"]=false }
        let result:[String:Any] = ["runID":runID,"allPassed":checks.count==9 && checks.values.allSatisfy{$0},"checks":checks]
        if let data=try? JSONSerialization.data(withJSONObject:result,options:[.prettyPrinted,.sortedKeys]) {
            try? data.write(to:documents.appendingPathComponent("results.json"),options:.atomic)
        }
    }
}

extension WKHTTPCookieStore {
    @MainActor func allCookies() async -> [HTTPCookie] {
        await withCheckedContinuation { continuation in getAllCookies { continuation.resume(returning:$0) } }
    }
}
