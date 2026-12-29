import UIKit
import WebKit

/// Opens pages in a real browser engine and reads what they loaded. TikTok refuses plain clients, so its own page does the talking; this class
/// only watches. It never answers a CAPTCHA: when one blocks the page, the page is brought to the front for the person to solve.
///
/// Instagram and Facebook lists are read the same way, see `readPage`.
@MainActor class WebHost {
    /// A page and what it has received.
    private final class Page: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
        let url: String, platform: Platform, web: WKWebView
        let marks: [String]
        let wanted: (_ address: String, _ body: String) -> Bool
        /// Received, but nobody has asked for it yet.
        var inbox: [String] = []
        var failure: AppError?
        /// Marks whose data came with the page itself; that is handed out once.
        var embeddedRead = Set<String>()
        /// Marks something was handed out for.
        var given = Set<String>()

        init(_ url: String, _ platform: Platform, _ web: WKWebView, _ marks: [String], _ wanted: @escaping (String, String) -> Bool) {
            (self.url, self.platform, self.web, self.marks, self.wanted) = (url, platform, web, marks, wanted)
        }

        /// Whether the page brings the first list under `wanted` without being asked again.
        func brings(_ url: String, _ wanted: [String]) -> Bool { self.url == url && failure == nil && wanted.allSatisfy(marks.contains) && !wanted.contains(where: given.contains) }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.frameInfo.isMainFrame, Platform.of(host: message.frameInfo.securityOrigin.host) == platform,
                  let body = message.body as? [String: Any], let address = body["u"] as? String, let text = body["b"] as? String else { return }
            if body["s"] as? Int == 429, platform != .TIKTOK { failure = AppError(.RATE_LIMITED, "HTTP 429 in page"); return }
            // TikTok answers a visitor it takes for a robot with nothing at all. That is no list, so the wait goes on.
            let wants = !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && wanted(address, text)
            // Only the names of the lists, nothing of what is in them.
            AppLog.d("web", "answer \(address.before("?")): \(WebHost.listNames.all(text).map { $0[0] }.unique { $0 }.prefix(6).joined(separator: ", ")) \(text.count) characters, wanted: \(wants)")
            if wants { inbox.append(text) }
        }

        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            WebHost.policy(action, WebHost.domains(platform))
        }
        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
            AppLog.d("web", "browser process gone")
            failure = AppError(.UNKNOWN, "browser process gone")
        }
    }

    private let accounts: Accounts, jar: Jar
    private let lock = Lock()
    private var feed: Page?
    private var idle: Task<Void, Never>?
    /// What the pages of a platform remember, for as long as the app runs and the account stays the same. Never written to the phone.
    private var stores: [Platform: WKWebsiteDataStore] = [:]
    private var asking: UIWindow?
    private var gaveUp = false

    init(_ accounts: Accounts, _ jar: Jar) { (self.accounts, self.jar) = (accounts, jar) }

    /// In work nobody has asked for, no page is brought to the front.
    @TaskLocal static var unasked = false

    // MARK: TikTok

    /// JSON embedded in the page at `url`.
    func readData(_ url: String) async throws -> String {
        try await run {
            let page = try await self.open(url, .TIKTOK) { _, _ in false }
            defer { self.close(page) }
            return try await self.awaitUser(page) { try await self.data(page) }
        }
    }

    /// Opens `url` as the current feed and returns its embedded JSON.
    func openFeed(_ url: String) async throws -> String {
        try await run {
            self.closeFeed()
            let page = try await self.open(url, .TIKTOK) { address, _ in address.has("/api/post/item_list") || address.has("/api/creator/item_list") }
            self.feed = page
            return try await self.awaitUser(page) { try await self.data(page) }
        }
    }

    func isFeedOpen(_ url: String) -> Bool { feed?.url == url && feed?.failure == nil }

    /// Next list the feed page receives; `scroll` asks for more the way a person would.
    func nextList(_ url: String, scroll: Bool) async throws -> String {
        try await run {
            guard let page = self.feed, page.url == url else { throw AppError(.UNKNOWN, "feed closed") }
            var polls = 0
            do {
                return try await self.awaitUser(page) {
                    if let failure = page.failure { throw failure }
                    if scroll, polls % 4 == 0 { self.tell(page, Script.scroll) }
                    polls += 1
                    return page.inbox.isEmpty ? nil : page.inbox.removeFirst()
                }
            } catch {
                if !scroll { self.closeFeed() } // a page asks for its first list once, so another try needs a new page
                throw error
            }
        }
    }

    /// Opens a profile, taps the avatar like a visitor would and returns the story list it loads, or nil if there is none.
    func readStories(_ url: String) async throws -> String? {
        try await run {
            let page = try await self.open(url, .TIKTOK) { address, body in address.has("/api/story/item_list") && body.has("\"itemList\"") }
            defer { self.close(page) }
            _ = try await self.awaitUser(page) { try await self.data(page) }
            var polls = 0
            let found = try await self.poll(15) { () -> String? in
                if polls % 6 == 0 { self.tell(page, Script.openStory) }
                polls += 1
                return page.inbox.first
            }
            await self.adopt(page)
            return found
        }
    }

    // MARK: Instagram and Facebook

    /// JSON that the page at `url` brings along or receives under one of `keys`. With `scroll` the page stays open and every call returns the
    /// next list, without it the page is closed at once. It also stays open to `keep` what else it receives under these keys.
    func readPage(_ url: String, _ keys: [String], scroll: Bool, keep: [String] = []) async throws -> String {
        try await run {
            let before = self.feed
            defer { if !scroll, keep.isEmpty, self.feed !== before { self.closeFeed() } }
            return try await self.nextBody(url, keys.map(Self.mark), scroll, keep.map(Self.mark))
        }
    }

    /// Whether `readPage` would answer from the page that is open already, which costs no request.
    func holds(_ url: String, _ keys: [String]) -> Bool { feed?.brings(url, keys.map(Self.mark)) == true }

    /// The page that was kept open is of no use.
    func leave() { closeFeed() }

    /// A key that begins with a quote is looked for as it is.
    private static func mark(_ key: String) -> String { key.hasPrefix("\"") ? key : "\"\(key)\":{" }

    /// Hands `read` everything the page brings along or receives under one of `keys`, until `read` makes something of it. Nil if that never happens.
    func readUntil<T>(_ url: String, _ keys: [String], _ read: @escaping (String) -> T?) async throws -> T? {
        try await run {
            let marks = keys.map(Self.mark)
            let page = try await self.open(url, marks)
            defer { self.close(page) }
            var known = 0, polls = 0
            let found = try await self.poll(20) { () -> T? in
                if let failure = page.failure { throw failure }
                var text = page.inbox.isEmpty ? nil : page.inbox.removeFirst()
                if text == nil, let embedded = try await self.evaluate(page, Script.allEmbedded(marks)), embedded.utf8.count != known { known = embedded.utf8.count; text = embedded }
                polls += 1
                // Facebook may ask first whether the story should really be opened.
                if polls == 12 { self.tell(page, Script.viewStory) }
                guard let text else { return nil }
                return try await off { read(text) }
            }
            if found == nil, page.web.url?.path(percentEncoded: false).has("/login") == true { throw AppError(.LOGIN_REQUIRED) }
            return found
        }
    }

    /// The highlights shown on the Facebook profile at `url` as {"list":[{id,title,cover}]}, or nil if it shows none.
    func readHighlights(_ url: String) async throws -> String? {
        try await run {
            let page = try await self.open(url, [])
            defer { self.close(page) }
            let found = try await self.poll(20, every: 1) { try await self.evaluate(page, Script.highlights) }
            if found == nil, page.web.url?.path(percentEncoded: false).has("/login") == true { throw AppError(.LOGIN_REQUIRED) }
            return found
        }
    }

    private func nextBody(_ url: String, _ marks: [String], _ scroll: Bool, _ keep: [String]) async throws -> String {
        let page: Page
        // What was handed out already comes again only with a new page, or further down on this one.
        if let feed, feed.brings(url, marks) || (scroll && feed.url == url && feed.failure == nil && marks.allSatisfy(feed.marks.contains)) { page = feed } else {
            closeFeed()
            page = try await open(url, marks + keep)
            feed = page
        }
        var polls = 0
        let body = try await poll(20, every: 0.1) { () -> String? in
            if let failure = page.failure { self.closeFeed(); throw failure }
            if let body = self.take(page, marks) { return body }
            // Looking through the page and moving it is work for the phone, a glance at what has arrived is not.
            defer { polls += 1 }
            if polls % 5 == 0, !marks.allSatisfy(page.embeddedRead.contains), let body = try await self.evaluate(page, Script.embedded(marks)) {
                page.embeddedRead.formUnion(marks)
                return body
            }
            if scroll, polls % 20 == 0 { self.tell(page, Script.scroll) }
            return nil
        }
        guard let body else {
            let path = page.web.url?.path(percentEncoded: false) ?? ""
            closeFeed()
            throw AppError(path.has("/login") ? .LOGIN_REQUIRED : path.has("/challenge") || path.has("/checkpoint") ? .CHECKPOINT : .PARSE, "nothing received")
        }
        page.given.formUnion(marks)
        await adopt(page)
        return body
    }

    /// The oldest answer under one of `wanted`. It stays when something else in it was not asked for yet.
    private func take(_ page: Page, _ wanted: [String]) -> String? {
        guard let index = page.inbox.firstIndex(where: { body in wanted.contains { body.has($0) } }) else { return nil }
        let later = page.marks.filter { !wanted.contains($0) && !page.given.contains($0) }
        if later.contains(where: { page.inbox[index].has($0) }), !wanted.contains(where: page.given.contains) { return page.inbox[index] }
        return page.inbox.remove(at: index)
    }

    // MARK: The engine

    func closeFeed() {
        if let feed { close(feed) }
        feed = nil
    }

    /// Leaves nothing of the previous identity behind.
    func forget(_ platform: Platform) {
        if feed?.platform == platform { closeFeed() }
        stores[platform] = nil
    }

    private func run<T>(_ work: @escaping @MainActor () async throws -> T) async throws -> T {
        try await lock.run {
            idle?.cancel()
            if let feed { place(feed.web) }
            defer { if feed != nil { idle = Task { await rest() } } }
            return try await work()
        }
    }

    /// A page nobody scrolls would go on animating behind the app. It is closed much later only: a new one starts at the top of the list
    /// again, and each page on the way down is one more request.
    private func rest() async {
        guard (try? await Task.sleep(for: .seconds(5))) != nil else { return }
        feed?.web.removeFromSuperview()
        guard (try? await Task.sleep(for: .seconds(600))) != nil else { return }
        closeFeed()
    }

    private func poll<T>(_ seconds: Double, every: Double = 0.5, _ read: () async throws -> T?) async throws -> T? {
        let end = Date.now + seconds
        while true {
            if let found = try await read() { return found }
            if Date.now > end { return nil }
            try await Task.sleep(for: .seconds(every))
        }
    }

    /// Polls `read`. When it stays nil, a CAPTCHA is the likely reason, so the page is shown to the person.
    private func awaitUser<T>(_ page: Page, _ read: () async throws -> T?) async throws -> T {
        gaveUp = false
        if let found = try await poll(20, { try await read() }) { await adopt(page); return found }
        guard !Self.unasked, UIApplication.shared.applicationState == .active, let scene = Self.scene else { throw AppError(.VERIFY, "page did not load in background") }
        show(page.web, in: scene)
        defer { asking?.isHidden = true; asking = nil; if page.web.superview != nil { place(page.web) } }
        let found = try await poll(300) { () -> T? in
            if self.gaveUp { throw AppError(.VERIFY, "closed by the person") }
            return try await read()
        }
        guard let found else { throw AppError(.VERIFY, "timeout") }
        await adopt(page)
        return found
    }

    private func show(_ web: WKWebView, in scene: UIWindowScene) {
        let screen = UIViewController(), note = UILabel(), window = UIWindow(windowScene: scene)
        note.text = "Hãy hoàn tất bước xác minh của trang. Xong là app tự tải tiếp."
        note.font = .preferredFont(forTextStyle: .footnote)
        note.textColor = .secondaryLabel
        note.numberOfLines = 0
        web.isUserInteractionEnabled = true
        web.accessibilityElementsHidden = false
        let stack = UIStackView(arrangedSubviews: [note, web])
        stack.axis = .vertical
        stack.spacing = 8
        stack.translatesAutoresizingMaskIntoConstraints = false
        note.setContentCompressionResistancePriority(.required, for: .vertical)
        screen.view.backgroundColor = .systemBackground
        screen.view.addSubview(stack)
        let safe = screen.view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            stack.topAnchor.constraint(equalTo: safe.topAnchor, constant: 8), stack.bottomAnchor.constraint(equalTo: screen.view.bottomAnchor),
            stack.leadingAnchor.constraint(equalTo: safe.leadingAnchor), stack.trailingAnchor.constraint(equalTo: safe.trailingAnchor),
        ])
        stack.isLayoutMarginsRelativeArrangement = true
        stack.directionalLayoutMargins = .init(top: 0, leading: 12, bottom: 0, trailing: 12)
        screen.title = "Xác minh"
        screen.navigationItem.rightBarButtonItem = UIBarButtonItem(systemItem: .close, primaryAction: UIAction { [weak self] _ in self?.gaveUp = true })
        window.rootViewController = UINavigationController(rootViewController: screen)
        window.windowLevel = .normal + 1 // above every sheet of the app
        window.makeKeyAndVisible()
        asking = window
    }

    private func data(_ page: Page) async throws -> String? {
        if let failure = page.failure { throw failure }
        return try await evaluate(page, "(function(){var e=document.getElementById('\(TikTokParser.dataElement)');return e?e.textContent:null})()")
    }

    /// Result of a script that returns text or null.
    private func evaluate(_ page: Page, _ script: String) async throws -> String? {
        if let failure = page.failure { throw failure }
        return await withCheckedContinuation { done in page.web.evaluateJavaScript(script) { value, _ in done.resume(returning: value as? String) } }
    }
    private func tell(_ page: Page, _ script: String) { page.web.evaluateJavaScript(script, completionHandler: nil) }

    private func adopt(_ page: Page) async {
        let cookies = await page.web.configuration.websiteDataStore.httpCookieStore.allCookies()
        jar.adopt(page.platform, Dictionary(cookies.filter { $0.domain.hasSuffix(page.platform.domain) }.map { ($0.name, $0.value) }) { $1 })
    }

    private func open(_ url: String, _ marks: [String]) async throws -> Page {
        guard let platform = Platform.of(host: URL(string: url)?.host()) else { throw AppError(.BAD_LINK) }
        return try await open(url, platform, marks) { _, body in marks.contains { body.has($0) } }
    }

    private func open(_ url: String, _ platform: Platform, _ marks: [String] = [], wanted: @escaping (String, String) -> Bool) async throws -> Page {
        guard let address = URL(string: url) else { throw AppError(.BAD_LINK) }
        let store = stores[platform] ?? .nonPersistent()
        stores[platform] = store
        for (name, value) in Jar.parse(accounts.active(platform)?.cookie) {
            let properties: [HTTPCookiePropertyKey: Any] = [.name: name, .value: value, .domain: "." + platform.domain, .path: "/", .secure: "TRUE", .init("HttpOnly"): "TRUE", .expires: Date.now + 86_400 * 30]
            if let cookie = HTTPCookie(properties: properties) { await store.httpCookieStore.setCookie(cookie) }
        }
        let config = WKWebViewConfiguration()
        config.websiteDataStore = store
        config.defaultWebpagePreferences.preferredContentMode = .desktop
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = .all
        config.userContentController.addUserScript(WKUserScript(source: Script.watch, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        let web = WKWebView(frame: .zero, configuration: config)
        web.customUserAgent = Http.userAgent
        let page = Page(url, platform, web, marks, wanted)
        config.userContentController.add(page, name: "sg")
        web.navigationDelegate = page
        place(web)
        AppLog.d("web", "open \(url)")
        web.load(URLRequest(url: address))
        return page
    }

    private static var scene: UIWindowScene? { UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState != .unattached } }

    /// Under everything the app shows: a page that is in no window never lays itself out or scrolls.
    private func place(_ web: WKWebView) {
        web.translatesAutoresizingMaskIntoConstraints = true
        web.isUserInteractionEnabled = false
        web.accessibilityElementsHidden = true
        guard let window = Self.scene?.windows.first(where: { $0 !== asking && $0.windowLevel == .normal }) else {
            web.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
            return
        }
        web.frame = window.bounds
        window.insertSubview(web, at: 0)
    }

    private func close(_ page: Page) {
        page.failure = page.failure ?? AppError(.UNKNOWN, "page closed") // whoever still waits for an answer would never get one
        page.web.configuration.userContentController.removeScriptMessageHandler(forName: "sg")
        page.web.navigationDelegate = nil
        page.web.stopLoading()
        page.web.removeFromSuperview()
        if feed === page { feed = nil }
    }

    // MARK: Rules for pages

    static func domains(_ platform: Platform) -> Set<String> {
        switch platform {
        case .TIKTOK: ["tiktok.com", "tiktokv.com", "tiktokcdn.com", "bytedance.com", "byteoversea.com"]
        case .INSTAGRAM: ["instagram.com", "facebook.com", "meta.com"]
        case .FACEBOOK: ["facebook.com", "fb.com", "meta.com", "messenger.com"]
        }
    }

    /// Keeps the page on HTTPS and within `domains`. TikTok tries to jump into its app, and iOS would do that for ordinary links as well.
    static func policy(_ action: WKNavigationAction, _ domains: Set<String>) -> WKNavigationActionPolicy {
        guard let url = action.request.url else { return .cancel }
        if action.targetFrame?.isMainFrame == false { return ["https", "about", "blob", "data"].contains(url.scheme ?? "") ? .allow : .cancel }
        let host = url.host()?.lowercased() ?? ""
        guard url.scheme == "https", domains.contains(where: { host == $0 || host.hasSuffix("." + $0) }) else {
            AppLog.d("web", "blocked \(url.scheme ?? "")://\(host)")
            return .cancel
        }
        // Allowed, but without handing the link to another app.
        return WKNavigationActionPolicy(rawValue: WKNavigationActionPolicy.allow.rawValue + 2) ?? .allow
    }

    nonisolated static let listNames = Rx("x[a-z]{2}_api__[A-Za-z0-9_]+")
}

private enum Script {
    private static func list(_ marks: [String]) -> String { (try? String(decoding: JSONEncoder().encode(marks), as: UTF8.self)) ?? "[]" }

    /// Hands the app a copy of every list the page receives; requests themselves are left untouched.
    static let watch = #"""
    (function(){
      if(window.__sg)return; window.__sg=1;
      var hit=function(u){return /\/api\/(post|creator|story)\/item_list|\/graphql/.test(u)};
      var h=window.webkit.messageHandlers.sg;
      var send=function(u,t,s){try{h.postMessage({u:u,b:t,s:s})}catch(e){}};
      var f=window.fetch;
      window.fetch=function(){
        var a=arguments,u=String((a[0]&&a[0].url)||a[0]),p=f.apply(this,a);
        if(hit(u))p.then(function(r){return r.clone().text().then(function(t){send(u,t,r.status)})}).catch(function(){});
        return p;
      };
      var o=XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open=function(m,u){
        if(hit(String(u)))this.addEventListener('load',function(){try{send(String(u),this.responseText,this.status)}catch(e){}});
        return o.apply(this,arguments);
      };
    })()
    """#

    /// The first data block of the page that contains one of the marks.
    static func embedded(_ marks: [String]) -> String { #"""
    (function(m){
      var s=document.querySelectorAll('script[type="application/json"]');
      for(var i=0;i<s.length;i++){var t=s[i].textContent;for(var j=0;j<m.length;j++)if(t.indexOf(m[j])>=0)return t}
      return null;
    })(\#(list(marks)))
    """# }

    /// All data blocks of the page that contain one of the marks, one per line.
    static func allEmbedded(_ marks: [String]) -> String { #"""
    (function(m){
      var r=[],s=document.querySelectorAll('script[type="application/json"]');
      for(var i=0;i<s.length;i++){var t=s[i].textContent;for(var j=0;j<m.length;j++)if(t.indexOf(m[j])>=0){r.push(t);break}}
      return r.length?r.join('\n'):null;
    })(\#(list(marks)))
    """# }

    static let viewStory = #"""
    (function(){
      var b=document.querySelectorAll('[role="button"]');
      for(var i=0;i<b.length;i++)
        if(/^(click to view story|view story|(bấm|nhấp|nhấn).{0,12}xem tin)/i.test((b[i].innerText||'').trim())){b[i].click();return}
    })()
    """#

    static let scroll = #"""
    (function(){
      var n=document.querySelectorAll('[data-e2e="user-post-item"],a[href*="/video/"],a[href*="/photo/"]');
      window.scrollBy(0,-200);
      if(n.length)n[n.length-1].scrollIntoView({block:'end'});
      window.scrollTo(0,document.documentElement.scrollHeight);
    })()
    """#

    static let highlights = #"""
    (function(){
      window.scrollBy(0,300);
      var r=[],seen={},a=document.querySelectorAll('a[href*="/stories/"][href*="profile_highlight"]');
      for(var i=0;i<a.length;i++){
        var m=/\/stories\/(\d+)/.exec(a[i].href),g=a[i].querySelector('img');
        if(!m||seen[m[1]])continue; seen[m[1]]=1;
        r.push({id:m[1],title:(a[i].innerText||a[i].getAttribute('aria-label')||'').trim(),cover:g?g.src:''});
      }
      return r.length?JSON.stringify({list:r}):null;
    })()
    """#

    static let openStory = #"""
    (function(){var e=document.querySelector('[data-e2e="user-avatar"] img,[data-e2e="user-avatar"]');if(e)e.click()})()
    """#
}
