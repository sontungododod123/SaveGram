import Foundation
import Observation

enum ThemeMode: String, Codable, CaseIterable { case SYSTEM, LIGHT, DARK }
enum Accent: String, Codable, CaseIterable { case VIOLET, LAGOON, FOREST, EMBER, PLUM, NIGHT }

/// The names are those of the Android app, so that a backup can go from one phone to the other.
struct AppSettings: Codable, Equatable {
    /// The album in Photos.
    var folder = "SaveGram"
    var nameTemplate = FileNamer.defaultTemplate
    var parallel = 3
    var quality = Quality.BEST
    var watermark = false
    var wifiOnly = false
    var autoDownloadOnShare = false
    var theme = ThemeMode.SYSTEM
    var accent = Accent.VIOLET
    var debugLog = false
    /// Public Instagram and Facebook content is only looked at as a guest; stories and highlights still need the account.
    var guestOnly = false
    /// How long an account rests after the platform asked to slow down.
    var coolDownMinutes = 10
    /// Looking for new posts on the pinned pages includes their stories.
    var checkStories = false
    /// The app looks at the pinned pages by itself, this many hours apart. 0 turns it off.
    var watchHours = 3
    /// The feed goes on to the next post by itself.
    var feedAuto = false
    /// How large the pictures in the library are, from the largest, 0, on.
    var cells = 1
    /// The month or year that was looked back at last.
    var recapSeen = ""
    /// The app opens with a short animation.
    var curtain = true
    var locked = false
    /// Links the person looked up, latest first.
    var searches: [String] = []

    /// The part after "?" mostly tracks who shared a link, but some Facebook links have the number of the post there.
    mutating func remember(_ links: [String]) {
        let short = links.map { link in LinkParser.parse(link.before("?")) == LinkParser.parse(link) ? link.before("?") : link }
        searches = Array((short + searches).unique { LinkParser.parse($0).map(AnyHashable.init) ?? AnyHashable($0) }.prefix(30))
    }

    /// Reads what fits and leaves the rest as it is by default: other versions know more or fewer settings.
    static func read(_ saved: [String: Any]) -> AppSettings {
        var all = plain(AppSettings())
        for (key, value) in saved where all[key] != nil {
            var trial = all
            trial[key] = value
            if (try? decode(trial)) != nil { all = trial }
        }
        var settings = (try? decode(all)) ?? AppSettings()
        settings.parallel = min(max(settings.parallel, 1), 6)
        settings.cells = min(max(settings.cells, 0), 3)
        settings.coolDownMinutes = min(max(settings.coolDownMinutes, 1), 120)
        return settings
    }
    private static func decode(_ all: [String: Any]) throws -> AppSettings { try JSONDecoder().decode(AppSettings.self, from: JSONSerialization.data(withJSONObject: all)) }
    static func plain(_ settings: AppSettings) -> [String: Any] {
        ((try? JSONSerialization.jsonObject(with: JSONEncoder().encode(settings))) as? [String: Any]) ?? [:]
    }
}

@MainActor @Observable final class Settings {
    private static let key = "settings"
    var now: AppSettings {
        didSet {
            guard now != oldValue else { return }
            UserDefaults.standard.set(AppSettings.plain(now), forKey: Self.key)
            AppLog.enabled = now.debugLog
        }
    }
    init() {
        now = AppSettings.read(UserDefaults.standard.dictionary(forKey: Self.key) ?? [:])
        AppLog.enabled = now.debugLog
    }
}

/// Optional debug log the person can switch on and send with a report. Never holds cookies or signed addresses.
enum AppLog {
    static var enabled = false
    static let file = URL.applicationSupportDirectory.appending(path: "debug.log")
    private static let queue = DispatchQueue(label: "log")
    private static let secret = Rx(#"((?:\b(?:xs|fr|sb|mid|rur|datr|c_user|ds_user_id|ig_did)|(?:session|csrf|token|sid|uid|auth|sig|verify|password|cookie)[A-Za-z0-9_-]*)["']?\s*[=:]\s*["']?)[^\s;&"',}]+"#, .caseInsensitive)
    private static let query = Rx(#"(https?://[^\s?"']+)\?[^\s"']*"#)

    static func redact(_ text: String) -> String { secret.replace(query.replace(text, "$1?…"), "$1***") }

    static func d(_ tag: String, _ message: @autoclosure () -> String) {
        guard enabled else { return }
        let line = redact("\(Date.now.formatted(.iso8601)) \(tag): \(message())") + "\n"
        queue.async {
            try? FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
            if let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 1_000_000 { try? FileManager.default.removeItem(at: file) }
            if let handle = try? FileHandle(forWritingTo: file) {
                _ = try? handle.seekToEnd()
                try? handle.write(contentsOf: Data(line.utf8))
                try? handle.close()
            } else { try? Data(line.utf8).write(to: file) }
        }
    }
}
