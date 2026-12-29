import Foundation

/// A list that is kept as one JSON file and written a moment after it changed.
/// shortcut: the whole file is written every time, move to a database when somebody has tens of thousands of downloads.
@MainActor final class Disk<T: Codable> {
    private let url: URL
    private var waiting: Task<Void, Never>?
    private var latest: T?

    init(_ name: String, folder: URL = .applicationSupportDirectory) {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        url = folder.appending(path: name)
    }

    func load() -> T? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        do { return try JSONDecoder().decode(T.self, from: data) } catch {
            // Not to be overwritten by an empty list: whatever is in there may still be of use.
            try? FileManager.default.moveItem(at: url, to: url.appendingPathExtension("broken-\(Date.now.ms)"))
            AppLog.d("disk", "\(url.lastPathComponent) cannot be read")
            return nil
        }
    }

    func save(_ value: T) {
        latest = value
        guard waiting == nil else { return }
        waiting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1))
            self?.flush()
        }
    }

    /// Also called when the app leaves the screen, as it may not come back.
    func flush() {
        waiting = nil
        guard let latest else { return }
        self.latest = nil
        do { try JSONEncoder().encode(latest).write(to: url, options: .atomic) } catch { AppLog.d("disk", "\(url.lastPathComponent) not written: \((error as NSError).code)") }
    }
}
