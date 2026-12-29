import Foundation
import Observation
import Security

struct Account: Codable, Hashable, Identifiable {
    var platform: Platform
    var userId: String
    var username: String
    /// "name=value; name=value" as the login page left it.
    var cookie: String
    var active: Bool
    /// The site has said that this session is over.
    var expired = false
    var id: String { "\(platform.rawValue) \(userId)" }

    init(platform: Platform, userId: String, username: String, cookie: String, active: Bool) {
        (self.platform, self.userId, self.username, self.cookie, self.active) = (platform, userId, username, cookie, active)
    }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        platform = try c.decode(Platform.self, forKey: .platform)
        userId = try c.decode(String.self, forKey: .userId)
        username = try c.decode(String.self, forKey: .username)
        cookie = try c.decode(String.self, forKey: .cookie)
        active = try c.decode(Bool.self, forKey: .active)
        expired = try c.decodeIfPresent(Bool.self, forKey: .expired) ?? false // Android leaves out what is as usual
    }
}

/// Login sessions, kept in the Keychain of this iPhone only. Passwords are never seen by the app.
@MainActor @Observable final class Accounts {
    private(set) var all: [Account] = []
    @ObservationIgnored private let stored: Bool
    private static let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.savegram.accounts", kSecAttrAccount: "all"]

    /// Tests keep theirs in memory.
    init(_ given: [Account]? = nil) {
        stored = given == nil
        if let given { all = given; return }
        var found: CFTypeRef?
        if SecItemCopyMatching(Self.query.merging([kSecReturnData: true]) { $1 } as CFDictionary, &found) == errSecSuccess, let data = found as? Data {
            all = (try? JSONDecoder().decode([Account].self, from: data)) ?? []
        }
    }

    func active(_ platform: Platform) -> Account? { all.first { $0.platform == platform && $0.active } }

    func save(_ account: Account) throws {
        var rest = all.filter { !($0.platform == account.platform && $0.userId == account.userId) }
        if account.active { for i in rest.indices where rest[i].platform == account.platform { rest[i].active = false } }
        try set(rest + [account])
    }

    /// The site asked the active account to log in again.
    func expire(_ platform: Platform) {
        guard let i = all.firstIndex(where: { $0.platform == platform && $0.active && !$0.expired }) else { return }
        AppLog.d("accounts", "\(platform.label) session is over")
        var list = all
        list[i].expired = true
        // It is only a mark: where it cannot be stored, it still counts until the app ends.
        do { try set(list) } catch { all = list }
    }

    func remove(_ platform: Platform, _ userId: String) throws {
        var rest = all.filter { !($0.platform == platform && $0.userId == userId) }
        // Keep one account active per platform as long as there is one.
        if !rest.contains(where: { $0.platform == platform && $0.active }), let next = rest.firstIndex(where: { $0.platform == platform }) { rest[next].active = true }
        try set(rest)
    }

    private func set(_ list: [Account]) throws {
        if stored {
            let data = try JSONEncoder().encode(list)
            var status = SecItemUpdate(Self.query as CFDictionary, [kSecValueData: data] as CFDictionary)
            if status == errSecItemNotFound {
                status = SecItemAdd(Self.query.merging([kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 } as CFDictionary, nil)
            }
            guard status == errSecSuccess else { throw AppError(.STORAGE, "Keychain \(status)") }
        }
        all = list
    }
}

/// Sends the active account's session to its own site and to nobody else: file servers and foreign hosts get no cookies. Cookies the site
/// sets along the way live in memory on top of the stored session.
@MainActor final class Jar {
    /// Who is logged in is decided by `Accounts` alone.
    private static let identity: Set = ["sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss", "ds_user_id", "c_user", "xs"]
    private let accounts: Accounts
    private var extra: [Platform: [String: String]] = [:]
    init(_ accounts: Accounts) { self.accounts = accounts }

    static func parse(_ header: String?) -> [String: String] {
        var all: [String: String] = [:]
        for part in (header ?? "").split(separator: ";") where part.contains("=") {
            let name = part.before("=").trimmingCharacters(in: .whitespaces), value = (part.after("=") ?? "").trimmingCharacters(in: .whitespaces)
            if valid(name, value) { all[name] = value }
        }
        return all
    }
    private static let name = Rx(#"[A-Za-z0-9!#$%&'*+\-.^_`|~]+"#)
    static func valid(_ name: String, _ value: String) -> Bool {
        Self.name.fits(name) && !value.unicodeScalars.contains { $0 == ";" || $0.value < 0x20 || $0.value == 0x7F }
    }

    func all(_ platform: Platform) -> [String: String] { Self.parse(accounts.active(platform)?.cookie).merging(extra[platform] ?? [:]) { $1 } }

    func header(for url: URL?) -> String? {
        guard let url, url.scheme == "https", let platform = Platform.of(host: url.host()) else { return nil }
        let all = all(platform)
        return all.isEmpty ? nil : all.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: "; ")
    }

    /// What a file server of TikTok wants to see. The session itself is of no concern to it.
    func headerForFile(_ url: URL?) -> String? {
        guard let url, url.scheme == "https", Platform.of(host: url.host()) == .TIKTOK else { return nil }
        let some = (extra[.TIKTOK] ?? [:]).filter { !Self.identity.contains($0.key) }
        return some.isEmpty ? nil : some.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: "; ")
    }

    func adopt(_ platform: Platform, _ cookies: [String: String]) {
        for (name, value) in cookies where !Self.identity.contains(name) && !value.isEmpty && Self.valid(name, value) { extra[platform, default: [:]][name] = value }
    }

    func adopt(_ response: HTTPURLResponse) {
        guard let url = response.url, let platform = Platform.of(host: url.host()), let fields = response.allHeaderFields as? [String: String] else { return }
        for cookie in HTTPCookie.cookies(withResponseHeaderFields: fields, for: url) where (cookie.expiresDate ?? .distantFuture) > .now { adopt(platform, [cookie.name: cookie.value]) }
    }

    func reset(_ platform: Platform) { extra[platform] = nil }
}
