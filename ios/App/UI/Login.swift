import SwiftUI
import WebKit

/// Shows the platform's own login page. The password goes straight to that page; the app only keeps the session it hands out.
struct LoginView: View {
    let platform: Platform
    @Environment(\.dismiss) private var dismiss
    @Environment(Router.self) private var router
    @State private var host = ""
    @State private var passkey = false
    @State private var store = WKWebsiteDataStore.nonPersistent() // a second account needs a clean page

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Text(passkey ? "Trang này đòi khoá truy cập (passkey), app không dùng được. Hãy bấm “Cách khác” hoặc “Thử cách khác” trên trang." : "Đây là trang đăng nhập của chính \(platform.label). App không thấy và không lưu mật khẩu của bạn.")
                    .font(.footnote).foregroundStyle(passkey ? .red : .secondary).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 18).padding(.vertical, 10)
                Page(platform: platform, store: store) { url in host = url.host() ?? ""; passkey = url.path(percentEncoded: false).has("/passkey") }.ignoresSafeArea(edges: .bottom)
            }
            .navigationTitle("Đăng nhập \(platform.label)").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Huỷ") { dismiss() } }
                ToolbarItem(placement: .principal) { VStack(spacing: 0) { Text("Đăng nhập \(platform.label)").font(.headline); Text(host).font(.caption2).foregroundStyle(.secondary) } }
            }
            .barsOnTop()
        }
        .interactiveDismissDisabled()
        .task { await wait() }
    }

    private func wait() async {
        while !Task.isCancelled {
            guard (try? await Task.sleep(for: .seconds(1))) != nil else { return }
            let cookies = await store.httpCookieStore.allCookies()
            do {
                // The page is done by then; closing this must not cut off looking up the name.
                guard try await Task(operation: { @MainActor in try await Hub.shared.media.capture(platform, cookies) }).value else { continue }
                router.logins += 1
                dismiss()
                return router.say("Đã đăng nhập \(platform.label)")
            } catch {
                dismiss()
                return router.say("Không lưu được phiên đăng nhập vào Keychain", "exclamationmark.triangle.fill", bad: true)
            }
        }
    }

    private struct Page: UIViewRepresentable {
        let platform: Platform, store: WKWebsiteDataStore
        let onPlace: (URL) -> Void

        /// Passkeys of another site only work in browsers and in that site's own app. Saying "not available" at once lets the page offer its
        /// other ways, instead of waiting for an answer that never comes.
        private static let noPasskeys = """
        (function(){try{delete window.PublicKeyCredential}catch(e){}
        var c=navigator.credentials;if(!c)return;
        ['get','create'].forEach(function(n){var o=c[n].bind(c);c[n]=function(a){return a&&a.publicKey?Promise.reject(new DOMException('Passkeys are not available here','NotAllowedError')):o(a)}})})()
        """
        private var start: String { switch platform { case .TIKTOK: "https://www.tiktok.com/login"; case .INSTAGRAM: "https://www.instagram.com/accounts/login/"; case .FACEBOOK: "https://m.facebook.com/login/" } }
        private var domains: Set<String> {
            switch platform {
            case .TIKTOK: ["tiktok.com", "tiktokv.com", "tiktokcdn.com", "bytedance.com", "byteoversea.com", "accounts.google.com", "appleid.apple.com", "facebook.com"]
            case .INSTAGRAM: ["instagram.com", "facebook.com", "meta.com", "fb.com"]
            case .FACEBOOK: ["facebook.com", "fb.com", "meta.com", "messenger.com", "instagram.com"]
            }
        }

        final class Guide: NSObject, WKNavigationDelegate, WKUIDelegate {
            let domains: Set<String>
            var watch: NSKeyValueObservation?
            init(_ domains: Set<String>) { self.domains = domains }
            func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy { WebHost.policy(action, domains) }
            /// "Continue with Google" wants a window of its own; it gets this one.
            func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
                if action.targetFrame == nil { webView.load(action.request) }
                return nil
            }
        }

        func makeCoordinator() -> Guide { Guide(domains) }
        func makeUIView(context: Context) -> WKWebView {
            let config = WKWebViewConfiguration()
            config.websiteDataStore = store
            config.applicationNameForUserAgent = "Version/18.6 Mobile/15E148 Safari/604.1"
            config.userContentController.addUserScript(WKUserScript(source: Self.noPasskeys, injectionTime: .atDocumentStart, forMainFrameOnly: false))
            let web = WKWebView(frame: .zero, configuration: config)
            // TikTok's phone page only wants to open its app, so it is asked for the desktop one.
            if platform == .TIKTOK { web.customUserAgent = Http.userAgent }
            web.navigationDelegate = context.coordinator
            web.uiDelegate = context.coordinator
            web.allowsBackForwardNavigationGestures = true
            context.coordinator.watch = web.observe(\.url, options: [.new]) { web, _ in Task { @MainActor in if let url = web.url { onPlace(url) } } }
            web.load(URLRequest(url: URL(string: start)!))
            return web
        }
        func updateUIView(_ web: WKWebView, context: Context) {}
        static func dismantleUIView(_ web: WKWebView, coordinator: Guide) { coordinator.watch = nil; web.stopLoading() }
    }
}
