import Foundation

struct Answer { var code: Int; var text: String; var url: URL?; var headers: [AnyHashable: Any]; var ok: Bool { (200..<300).contains(code) } }

/// Work that would hold up the screen.
func off<T>(_ work: @escaping () throws -> T) async throws -> T { try await Task.detached(priority: .userInitiated) { try work() }.value }

@MainActor final class Http {
    /// Safari on a Mac: these pages carry the data, and it is the engine the web pages here really run in.
    nonisolated static let userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    /// Marks a request as opening a page. Without it Instagram and Facebook leave the data out of the page.
    nonisolated static let page = ["Accept": "text/html", "Accept-Language": "en-US,en;q=0.9", "Sec-Fetch-Mode": "navigate"]

    private let jar: Jar
    private let session: URLSession

    /// `protocols` play the servers in tests.
    init(_ jar: Jar, protocols: [AnyClass] = []) {
        self.jar = jar
        let config = URLSessionConfiguration.ephemeral
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.urlCache = nil
        config.timeoutIntervalForRequest = 30
        if !protocols.isEmpty { config.protocolClasses = protocols }
        session = URLSession(configuration: config)
    }

    nonisolated static func referer(_ url: URL) -> String? {
        let host = url.host()?.lowercased() ?? ""
        func within(_ domain: String) -> Bool { host == domain || host.hasSuffix("." + domain) }
        if Platform.of(host: host) == .TIKTOK || within("tiktokcdn.com") { return Platform.TIKTOK.home }
        if Platform.of(host: host) == .INSTAGRAM || within("cdninstagram.com") || within("fbcdn.net") { return Platform.INSTAGRAM.home }
        return Platform.of(host: host)?.home
    }

    /// For pictures and videos.
    static func fileRequest(_ url: URL, _ jar: Jar) -> URLRequest {
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(referer(url), forHTTPHeaderField: "Referer")
        request.setValue(jar.headerForFile(url), forHTTPHeaderField: "Cookie")
        return request
    }

    /// `member` sends the session of the active account along, and only to its own site.
    func get(_ address: String, headers: [String: String] = Http.page, member: Bool, redirects: Bool = true) async throws -> Answer {
        guard let url = URL(string: address), url.scheme == "https" else { throw AppError(.BAD_LINK) }
        var request = URLRequest(url: url)
        request.setValue("en-US,en;q=0.9", forHTTPHeaderField: "Accept-Language")
        for (name, value) in headers { request.setValue(value, forHTTPHeaderField: name) }
        request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(Self.referer(url), forHTTPHeaderField: "Referer")
        if member { request.setValue(jar.header(for: url), forHTTPHeaderField: "Cookie") }
        let label = "GET \(url.host() ?? "")\(url.path(percentEncoded: false))"
        do {
            let (data, response) = try await session.data(for: request, delegate: Hops(jar: member ? jar : nil, follow: redirects))
            guard let http = response as? HTTPURLResponse else { throw AppError(.NETWORK) }
            if member { jar.adopt(http) }
            AppLog.d("http", "\(label) -> \(http.statusCode)")
            return Answer(code: http.statusCode, text: String(decoding: data, as: UTF8.self), url: http.url, headers: http.allHeaderFields)
        } catch {
            AppLog.d("http", "\(label) failed: \((error as NSError).code)")
            throw error
        }
    }

    /// Every address on the way gets the cookies that are meant for it, and no others.
    private final class Hops: NSObject, URLSessionTaskDelegate {
        let jar: Jar?, follow: Bool
        init(jar: Jar?, follow: Bool) { (self.jar, self.follow) = (jar, follow) }
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? {
            guard follow, request.url?.scheme == "https" else { return nil }
            var next = request
            next.setValue(await cookies(response, request.url), forHTTPHeaderField: "Cookie")
            return next
        }
        @MainActor private func cookies(_ response: HTTPURLResponse, _ url: URL?) -> String? {
            jar?.adopt(response)
            return jar?.header(for: url)
        }
    }
}

/// One after the other, in the order they came.
@MainActor final class Lock {
    private var held = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    func run<T>(_ work: @MainActor () async throws -> T) async throws -> T {
        if held { await withCheckedContinuation { waiting.append($0) } } else { held = true }
        defer { if waiting.isEmpty { held = false } else { waiting.removeFirst().resume() } }
        try Task.checkCancellation()
        return try await work()
    }
}

/// Spaces out the requests to each platform, and stops them altogether for a while once the platform complains.
@MainActor final class Gate {
    /// What a pause covers. Lists and avatars are limited on their own, which says nothing about stories or single posts.
    enum Area: String, CaseIterable { case account, lists, people, avatar }
    private struct Pause { var since: Date; var reason: ErrorKind }
    @MainActor private final class Lane {
        let lock = Lock()
        var last = Date.distantPast, lastGuest = Date.distantPast
        var pauses: [Area: Pause] = [:]
    }

    nonisolated static let normal = 0.8...2.0
    nonisolated static let profilePage = 2.0...5.0
    /// Tests do not want to wait.
    var pace = 1.0

    private let settings: Settings
    private let store: UserDefaults
    private var lanes: [Platform: Lane] = [:]

    /// iOS ends apps in the background all the time, and a pause must not end along with them.
    init(_ settings: Settings, store: UserDefaults = .standard) {
        self.settings = settings
        self.store = store
        for platform in Platform.allCases {
            let lane = Lane()
            for area in Area.allCases {
                guard let saved = store.string(forKey: name(platform, area))?.split(separator: " "), saved.count == 2, let since = Double(saved[0]) else { continue }
                lane.pauses[area] = Pause(since: min(Date(timeIntervalSince1970: since), .now), reason: ErrorKind(rawValue: String(saved[1])) ?? .RATE_LIMITED)
            }
            lanes[platform] = lane
        }
    }
    private func name(_ platform: Platform, _ area: Area) -> String { "pause.\(platform.rawValue).\(area.rawValue)" }

    /// Worked out on every call, so a changed setting also counts for a pause that has already begun.
    private func end(_ pause: Pause) -> Date { pause.since + TimeInterval(settings.now.coolDownMinutes * 60) }

    /// Until when the account rests, if it does.
    func resting(_ platform: Platform) -> Date? { lanes[platform]!.pauses[.account].map(end).flatMap { $0 > .now ? $0 : nil } }

    /// `guest` requests carry no account, so a pause that protects the account does not hold them back.
    func wait(_ platform: Platform, _ gap: ClosedRange<Double> = Gate.normal, guest: Bool = false, area: Area = .account) async throws {
        let lane = lanes[platform]!
        try await lane.lock.run {
            let pause = guest ? nil : Set([.account, area]).compactMap { lane.pauses[$0] }.max { $0.since < $1.since }
            if let pause, .now < end(pause) { throw paused(pause) }
            // The gaps protect the account, so what a guest asked just before is no reason for it to wait. Not longer than the gap itself:
            // the clock may have been set back since.
            let left = min((guest ? lane.lastGuest : lane.last).timeIntervalSinceNow + .random(in: gap), gap.upperBound) * pace
            if left > 0 { try await Task.sleep(for: .seconds(left)) }
            if guest { lane.lastGuest = .now } else { lane.last = .now }
        }
    }

    private func paused(_ pause: Pause) -> AppError { AppError(pause.reason, "paused", retryAt: end(pause)) }

    /// Starts a pause and returns the error to throw. A checkpoint concerns the account as a whole, whatever led to it.
    func block(_ platform: Platform, _ reason: ErrorKind, _ area: Area = .account) -> AppError {
        let covered = reason == .CHECKPOINT ? .account : area, pause = Pause(since: .now, reason: reason)
        AppLog.d("gate", "\(platform.label) \(covered.rawValue) paused: \(reason.rawValue)")
        lanes[platform]!.pauses[covered] = pause
        store.set("\(pause.since.timeIntervalSince1970) \(reason.rawValue)", forKey: name(platform, covered))
        return paused(pause)
    }

    func reset(_ platform: Platform) {
        lanes[platform]!.pauses = [:]
        for area in Area.allCases { store.removeObject(forKey: name(platform, area)) }
    }
}
