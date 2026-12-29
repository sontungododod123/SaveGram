import CommonCrypto
import CryptoKit
import Foundation

/// Settings, pinned pages with their news and the list of what was downloaded, in the format of the Android app. Logins only go along locked with a
/// password: they would let anybody in who gets hold of the file.
@MainActor enum Backup {
    static let minPassword = 8
    /// The backup has logins, and the password for them is missing or wrong. Nothing was restored yet.
    struct NeedsPassword: Error { var wrong: Bool }

    private struct Out: Encodable { var savegram = 1, pages: [PinnedPage], files: [DownloadTask], changes: [PageChange], liked: [String: Int] = [:], sealed: String? }
    private struct In: Decodable {
        var pages: [PinnedPage], files: [DownloadTask], changes: [PageChange], sealed: String?
        private enum CodingKeys: CodingKey { case savegram, pages, files, changes, sealed }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            _ = try c.decode(Int.self, forKey: .savegram) // anything else is not a backup
            func list<T: Decodable>(_ key: CodingKeys) -> [T] { (c.get(key, [Lenient<T>]())).compactMap(\.value) }
            (pages, files, changes, sealed) = (list(.pages), list(.files), list(.changes), c.get(.sealed, nil))
        }
    }
    /// One row that cannot be read must not spoil the others.
    private struct Lenient<T: Decodable>: Decodable { var value: T?; init(from decoder: Decoder) throws { value = try? T(from: decoder) } }

    static func write(_ hub: Hub, password: String?) async throws -> URL {
        let files = hub.downloads.tasks.filter { $0.status == .DONE }.map { row in
            var row = row
            (row.url, row.audioUrl, row.thumbnailUrl, row.outputUri) = ("", nil, nil, nil)
            return row
        }
        var sealed: String?
        if let password { let sessions = try JSONEncoder().encode(hub.accounts.all); sealed = try await off { try seal(sessions, password) } }
        let data = try JSONEncoder().encode(Out(pages: hub.pages.all, files: files, changes: hub.pages.changes, sealed: sealed))
        // The settings are put in as they are stored, which keeps their reading in one place.
        guard var all = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw AppError(.UNKNOWN) }
        all["settings"] = AppSettings.plain(hub.settings.now)
        let file = URL.temporaryDirectory.appending(path: "SaveGram-\(Date.now.formatted(.iso8601.year().month().day())).json")
        try JSONSerialization.data(withJSONObject: all).write(to: file, options: [.atomic, .completeFileProtection])
        return file
    }

    /// Adds what is not there yet.
    static func read(_ data: Data, _ hub: Hub, password: String?, withAccounts: Bool = true) async throws -> (pages: Int, files: Int, accounts: Int) {
        let content = try JSONDecoder().decode(In.self, from: data)
        var sessions: [Account] = []
        if withAccounts, let sealed = content.sealed {
            guard let password else { throw NeedsPassword(wrong: false) }
            let plain = try await off { try unseal(sealed, password) }
            sessions = (try? JSONDecoder().decode([Account].self, from: plain)) ?? []
        }
        var accounts = 0
        for var account in sessions where !hub.accounts.all.contains(where: { $0.platform == account.platform && ($0.userId == account.userId || $0.username == account.username) }) {
            // Whoever is logged in here stays the one that is used.
            account.active = account.active && hub.accounts.active(account.platform) == nil
            try hub.accounts.save(account)
            accounts += 1
        }
        if let saved = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["settings"] as? [String: Any] {
            var new = AppSettings.read(saved)
            let now = hub.settings.now
            (new.debugLog, new.locked) = (now.debugLog, now.locked)
            let old = new.searches
            new.searches = now.searches + old.filter { !now.searches.contains($0) }.prefix(max(0, 30 - now.searches.count))
            hub.settings.now = new
        }
        return (hub.pages.restore(content.pages, content.changes), hub.downloads.restore(content.files), accounts)
    }

    /// Salt, IV and `text`, locked with `password`, as Base64.
    nonisolated static func seal(_ text: Data, _ password: String) throws -> String {
        let salt = Data((0..<16).map { _ in UInt8.random(in: 0...255) }), nonce = AES.GCM.Nonce()
        let box = try AES.GCM.seal(text, using: key(password, salt), nonce: nonce)
        return (salt + Data(nonce) + box.ciphertext + box.tag).base64EncodedString()
    }

    nonisolated static func unseal(_ sealed: String, _ password: String) throws -> Data {
        guard let raw = Data(base64Encoded: sealed), raw.count > 44 else { throw AppError(.PARSE, "logins cut off") }
        do { return try AES.GCM.open(AES.GCM.SealedBox(combined: raw.dropFirst(16)), using: key(password, raw.prefix(16))) } catch { throw NeedsPassword(wrong: true) }
    }

    /// Every guess at the password has to take this many rounds as well.
    nonisolated private static func key(_ password: String, _ salt: Data) throws -> SymmetricKey {
        // Keyboards write the same accented letter in more than one way.
        let letters = Array(password.precomposedStringWithCanonicalMapping.utf8).map { CChar(bitPattern: $0) }, salt = [UInt8](salt)
        var key = [UInt8](repeating: 0, count: 32)
        let status = CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2), letters, letters.count, salt, salt.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), 600_000, &key, key.count)
        guard status == kCCSuccess else { throw AppError(.UNKNOWN, "PBKDF2") }
        return SymmetricKey(data: key)
    }
}
