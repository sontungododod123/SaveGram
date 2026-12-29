import Foundation
import Observation

/// Tells when there is a newer IPA. iOS does not let an app that was not installed from the App Store replace itself, so it can only tell.
@MainActor @Observable final class Updates {
    struct Release: Codable, Equatable { var version: String; var notes: String }
    static let page = URL(string: "https://github.com/sontungododod123/SaveGram/releases/tag/ios")!
    private static let info = URL(string: "https://github.com/sontungododod123/SaveGram/releases/download/ios/ios.json")!
    static var version: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0" }

    private(set) var newer: Release?
    @ObservationIgnored private var last = Date.distantPast

    /// False when the server could not be asked.
    @discardableResult func look(asked: Bool = false) async -> Bool {
        guard asked || -last.timeIntervalSinceNow > 3600 else { return true }
        var request = URLRequest(url: Self.info, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue("SaveGram", forHTTPHeaderField: "User-Agent")
        guard let (data, _) = try? await URLSession.shared.data(for: request), let found = try? JSONDecoder().decode(Release.self, from: data) else { return false }
        last = .now
        newer = found.version.compare(Self.version, options: .numeric) == .orderedDescending ? found : nil
        return true
    }
}
