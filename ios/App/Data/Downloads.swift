import AVFoundation
import Foundation
import Network
import Observation
import UIKit
import UserNotifications

/// The queue and the history. Works through the waiting rows with a few at a time.
@MainActor @Observable final class Downloads {
    /// Oldest first, so ids go up.
    private(set) var tasks: [DownloadTask] = [] { didSet { (sorted, open) = (nil, nil) } }
    @ObservationIgnored private var sorted: [DownloadTask]?
    @ObservationIgnored private var open: [DownloadTask]?
    private(set) var progress: [Int: Progress] = [:]
    /// What was ever saved, also when it is gone from the phone since.
    private(set) var saved: Set<String> = []
    private(set) var online = true
    private(set) var wifi = true
    /// Saved and failed since the queue was empty the last time.
    private(set) var round = (saved: 0, failed: 0)
    /// Bytes in the last second.
    private(set) var speed = 0
    @ObservationIgnored private var moved = (bytes: 0, since: Date.now)

    @ObservationIgnored private let media: Media
    @ObservationIgnored private let settings: Settings
    @ObservationIgnored private let saver: Saver
    @ObservationIgnored private let fetcher: Fetcher
    @ObservationIgnored private let jar: Jar
    @ObservationIgnored private let disk: Disk<[DownloadTask]>
    @ObservationIgnored private var jobs: [Int: Task<Void, Never>] = [:]
    @ObservationIgnored private var resting: [Platform: Date] = [:]
    @ObservationIgnored private var asking: [Platform: Lock] = [:]
    /// What a post consisted of when it was looked up. Its links expire together, after hours.
    @ObservationIgnored private var looks: [LinkTarget: (at: Date, posts: [MediaPost])] = [:]
    @ObservationIgnored private let monitor = NWPathMonitor()
    @ObservationIgnored private var backgroundTime = UIBackgroundTaskIdentifier.invalid
    @ObservationIgnored private var ready = false
    /// Called with the whole queue whenever it has changed, for the Dynamic Island.
    @ObservationIgnored var onChange: () -> Void = {}
    /// Called when nothing is left to do.
    @ObservationIgnored var onIdle: () -> Void = {}

    init(_ media: Media, _ settings: Settings, _ saver: Saver, _ fetcher: Fetcher, _ jar: Jar, disk: Disk<[DownloadTask]>) {
        (self.media, self.settings, self.saver, self.fetcher, self.jar, self.disk) = (media, settings, saver, fetcher, jar, disk)
        tasks = (disk.load() ?? []).sorted { $0.id < $1.id }
        for i in tasks.indices where tasks[i].status == .RUNNING { tasks[i].status = .QUEUED }
        saved = Set(tasks.filter { $0.status == .DONE }.map(\.mediaKey))
        fetcher.onProgress = { [weak self] name, bytes, total in
            guard let self, let id = Int(name.before(".")), !name.hasSuffix(".sound") else { return }
            moved.bytes += max(0, bytes - (progress[id]?.bytes ?? bytes))
            let passed = -moved.since.timeIntervalSinceNow
            if passed > 1 { speed = passed < 5 ? Int(Double(moved.bytes) / passed) : 0; moved = (0, .now) }
            progress[id] = Progress(bytes: bytes, total: total)
        }
    }

    /// Picks up where the app was left.
    func start() async {
        guard !ready else { return }
        let open = Set(tasks.filter(\.open).map(\.id))
        for file in Fetcher.files() where !open.contains(Int(file.lastPathComponent.before(".")) ?? -1) { try? FileManager.default.removeItem(at: file) }
        await fetcher.adopt()
        ready = true
        AppLog.d("download", "queue started, \(open.count) open")
        monitor.pathUpdateHandler = { [weak self] path in
            let (online, wifi) = (path.status == .satisfied, !path.isExpensive)
            Task { @MainActor in
                guard let self else { return }
                (self.online, self.wifi) = (online, wifi)
                self.pump()
            }
        }
        monitor.start(queue: .global())
        pump()
    }

    // MARK: What the screens see

    var active: [DownloadTask] {
        let all = tasks
        if let open { return open }
        let new = all.filter(\.open)
        open = new
        return new
    }
    /// How far these files are together, 0 to 1. Nil when none of them is on its way, or when one is left that could still be asked for.
    func going(_ items: [MediaItem]) -> Double? {
        let open = active
        guard !open.isEmpty else { return nil }
        let keys = Set(items.flatMap(\.keys)), rows = open.filter { ($0.status == .QUEUED || $0.status == .RUNNING) && keys.contains($0.mediaKey) }
        guard !rows.isEmpty else { return nil }
        let there = Set(rows.map(\.mediaKey)).union(saved)
        guard items.allSatisfy({ item in item.keys.contains(where: there.contains) }) else { return nil }
        let done = Double(saved.intersection(keys).count)
        return (done + rows.reduce(0) { $0 + (progress[$1.id]?.fraction ?? 0) }) / (done + Double(rows.count))
    }
    var history: [DownloadTask] {
        let all = tasks
        if let sorted { return sorted }
        let new = all.filter { $0.status == .DONE && !$0.hidden }.sorted { $0.finishedAt > $1.finishedAt }
        sorted = new
        return new
    }
    /// The rows of a post whose files are all still here. Nobody has to be asked about it then.
    func known(_ platform: Platform, _ post: String) -> [DownloadTask] {
        let rows = tasks.filter { $0.status == .DONE && $0.platform == platform && $0.postId == post }
        return rows.isEmpty || !missing(Set(rows.map(\.mediaKey))).isEmpty ? [] : rows
    }
    var waitsForWifi: Bool { settings.now.wifiOnly && !wifi && online }
    /// How much of the queue is done, 0 to 1. Nil when there is nothing to do.
    var share: Double? {
        let left = tasks.filter { $0.status == .QUEUED || $0.status == .RUNNING }.count
        guard left > 0 else { return nil }
        let done = Double(round.saved + round.failed)
        return min(1, (done + progress.values.reduce(0) { $0 + ($1.fraction ?? 0) }) / (done + Double(left)))
    }

    func plan(_ posts: [MediaPost], type: MediaType? = nil) -> Plan {
        let new = wanted(posts, saved: saved, type: type), known = Set(posts.flatMap(\.keys)).intersection(saved), gone = missing(known)
        let again = gone.isEmpty ? [] : wanted(posts, saved: saved.subtracting(gone), type: type).filter { item in !new.contains { $0.key == item.key } }
        func made(_ items: [MediaItem]) -> [DownloadTask] { items.map { DownloadTask($0, pick($0)) } }
        return Plan(new: made(new), again: made(again), gone: gone, files: new.reduce(0) { $0 + $1.files },
                    bytes: new.reduce(0) { $0 + $1.bytes(pick($1)) * $1.files }, filesAgain: again.reduce(0) { $0 + $1.files })
    }
    private func pick(_ item: MediaItem) -> Variant? { item.pick(settings.now.quality, watermark: settings.now.watermark) }

    /// Those of `keys` whose files are no longer on this iPhone.
    private func missing(_ keys: Set<String>) -> Set<String> {
        guard !keys.isEmpty else { return [] }
        let rows = tasks.filter { $0.status == .DONE && keys.contains($0.mediaKey) }
        let here = Gallery.existing(rows.compactMap(\.assetId))
        var gone = keys
        for row in rows where row.assetId.map(here.contains) ?? row.file.map({ FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) }) ?? false { gone.remove(row.mediaKey) }
        return gone
    }

    // MARK: Changes

    /// Never one that was used since the app was started: what a removed row has left of its file must not end up in another one.
    private func newId() -> Int { Self.lastId = max(Self.lastId, tasks.last?.id ?? 0) + 1; return Self.lastId }
    private static var lastId = 0

    private func index(_ id: Int) -> Int? {
        var low = 0, high = tasks.count
        while low < high { let mid = (low + high) / 2; if tasks[mid].id < id { low = mid + 1 } else { high = mid } }
        return low < tasks.count && tasks[low].id == id ? low : nil
    }
    private func edit(_ id: Int, _ change: (inout DownloadTask) -> Void) {
        guard let i = index(id) else { return }
        change(&tasks[i])
        changed()
    }
    private func changed() { disk.save(tasks); onChange() }
    func flush() { disk.save(tasks); disk.flush() }

    /// Queues what is not saved or waiting already, and returns the number of files.
    /// `asked`: by the person, who also means those that stand still.
    @discardableResult func enqueue(_ new: [DownloadTask], replacing gone: Set<String> = [], asked: Bool = true) -> Int {
        if !gone.isEmpty {
            tasks.removeAll { $0.status == .DONE && gone.contains($0.mediaKey) }
            saved.subtract(gone)
        }
        let known = Set(tasks.filter(\.open).map(\.mediaKey)).union(saved)
        if share == nil { round = (0, 0) }
        var count = 0
        if asked {
            let keys = Set(new.map(\.mediaKey))
            for i in tasks.indices where keys.contains(tasks[i].mediaKey) && (tasks[i].status == .PAUSED || tasks[i].status == .FAILED) { (tasks[i].status, tasks[i].error) = (.QUEUED, nil); count += 1 }
        }
        for var task in new where !known.contains(task.mediaKey) {
            task.id = newId()
            count += 1
            tasks.append(task)
        }
        changed()
        pump()
        // Quiet notices need no question: they tell that the files are there while the app is not in front.
        if count > 0 { Task { let center = UNUserNotificationCenter.current(); if await center.notificationSettings().authorizationStatus == .notDetermined { _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge, .provisional]) } } }
        return count
    }

    @discardableResult func begin(_ plan: Plan, again: Bool = false) -> Int { enqueue(again ? plan.new + plan.again : plan.new, replacing: again ? plan.gone : []) }

    func pause(_ id: Int) { edit(id) { if $0.status == .QUEUED || $0.status == .RUNNING { $0.status = .PAUSED } }; stop(id) }
    func resume(_ id: Int) { edit(id) { if $0.status == .PAUSED || $0.status == .FAILED { ($0.status, $0.error) = (.QUEUED, nil) } }; pump() }
    func remove(_ id: Int) {
        stop(id)
        tasks.removeAll { $0.id == id && $0.status != .DONE }
        changed()
        // Whatever the transfer still writes comes before this.
        Task { try? await Task.sleep(for: .seconds(1)); if index(id) == nil { Fetcher.discard(id) } }
    }
    func pauseAll(_ platform: Platform? = nil) { for task in tasks where task.open && (platform == nil || task.platform == platform) { pause(task.id) } }
    func resumeAll() {
        resting = [:]
        for i in tasks.indices where tasks[i].status == .PAUSED || tasks[i].status == .FAILED && tasks[i].error?.hopeless != true { (tasks[i].status, tasks[i].error) = (.QUEUED, nil) }
        changed()
        pump()
    }
    func removeAll() { for task in tasks where task.open { remove(task.id) } }
    /// Takes a row out of the history. It still counts as saved.
    func hide(_ id: Int) { edit(id) { $0.hidden = true } }
    func clearHistory() { for i in tasks.indices where tasks[i].status == .DONE { tasks[i].hidden = true }; changed() }
    /// The files were deleted in the app.
    func thrown(_ ids: Set<Int>) { for i in tasks.indices where ids.contains(tasks[i].id) { tasks[i].thrown = true }; changed() }
    /// Something that was made of a saved file, such as its sound.
    func made(_ task: DownloadTask) {
        var task = task
        task.id = newId()
        tasks.append(task)
        changed()
    }
    /// Rows of a backup. Returns how many were new.
    func restore(_ rows: [DownloadTask]) -> Int {
        var count = 0
        for var row in rows where !saved.contains(row.mediaKey) {
            (row.id, row.status, row.error, row.url, row.audioUrl, row.outputUri, row.ahead) = (newId(), .DONE, nil, "", nil, nil, false)
            count += 1
            saved.insert(row.mediaKey)
            tasks.append(row)
        }
        changed()
        return count
    }

    private func stop(_ id: Int) { jobs[id]?.cancel(); progress[id] = nil }

    // MARK: The work

    /// While nobody looks, iOS only wakes the app now and then, so it is given more files at once.
    private var slots: Int { UIApplication.shared.applicationState == .background ? 24 : settings.now.parallel }

    /// Starts as many as there is room for.
    func pump() {
        guard ready, online, !waitsForWifi else { return }
        resting = resting.filter { $0.value > .now }
        while jobs.count < slots {
            let next = tasks.filter { $0.status == .QUEUED && jobs[$0.id] == nil && resting[$0.platform] == nil }.min { ($0.ahead ? 0 : 1, $0.id) < ($1.ahead ? 0 : 1, $1.id) }
            guard let next else { break }
            edit(next.id) { $0.status = .RUNNING }
            jobs[next.id] = Task { [weak self] in
                await self?.run(next)
                guard let self else { return }
                jobs[next.id] = nil
                progress[next.id] = nil
                pump()
                if share == nil { speed = 0; onIdle() }
            }
        }
        // Looking things up needs the app itself, for as long as iOS lets it.
        if !jobs.isEmpty, backgroundTime == .invalid {
            backgroundTime = UIApplication.shared.beginBackgroundTask(withName: "downloads") { [weak self] in self?.endBackgroundTime() }
        } else if jobs.isEmpty { endBackgroundTime() }
        if jobs.isEmpty, let soon = resting.values.min() {
            Task { try? await Task.sleep(for: .seconds(max(1, soon.timeIntervalSinceNow + 1))); pump() }
        }
        onChange()
    }

    private func endBackgroundTime() {
        guard backgroundTime != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTime)
        backgroundTime = .invalid
    }

    private func run(_ task: DownloadTask) async {
        do {
            if task.itemIndex < 0 { return try await expand(task) }
            try await transfer(task)
            round.saved += 1
        } catch {
            guard let problem = Self.problem(error) else { return edit(task.id) { if $0.status == .RUNNING { $0.status = .QUEUED } } } // cancelled
            if problem.kind == .NETWORK, !online { return edit(task.id) { $0.status = .QUEUED } }
            if problem.kind == .RATE_LIMITED, let until = problem.retryAt, until > .now {
                // The other files would only be refused as well. They go on when the platform has had its rest.
                resting[task.platform] = until
                return edit(task.id) { $0.status = .QUEUED }
            }
            AppLog.d("download", "#\(task.id) \(task.platform.label) failed: \(problem.kind.rawValue) \(problem.detail)")
            edit(task.id) { if $0.status == .RUNNING { ($0.status, $0.error) = (.FAILED, problem.kind) } }
            round.failed += 1
            // Only the person can end these, and the next file would hit the same wall.
            if problem.kind == .CHECKPOINT { pauseAll(task.platform) }
            if problem.kind == .NO_SPACE || problem.detail == "no access to Photos" { pauseAll() }
        }
    }

    private static func problem(_ error: Error) -> AppError? {
        guard let status = error as? HttpStatus else { return AppError.of(error) }
        return AppError([404, 410].contains(status.code) ? .DELETED : status.code == 429 || status.code >= 500 ? .NETWORK : .VERIFY, "HTTP \(status.code)")
    }

    /// Looks a whole post up once and queues its files. They go first, or a long page would look up all its posts before the first file.
    private func expand(_ task: DownloadTask) async throws {
        guard let target = LinkParser.parse(task.sourceUrl) else { throw AppError(.BAD_LINK) }
        let items = try await post(target, task).items.filter { task.itemIndex == MediaItem.wholePost || $0.type == task.type }
        guard index(task.id) != nil else { return } // removed meanwhile
        tasks.removeAll { $0.id == task.id }
        enqueue(items.map { item in var row = DownloadTask(item, pick(item), createdAt: task.createdAt); row.ahead = true; return row }, asked: false)
    }

    private func post(_ target: LinkTarget, _ task: DownloadTask) async throws -> MediaPost {
        let lock = asking[task.platform] ?? Lock()
        asking[task.platform] = lock
        let posts = try await lock.run {
            if let look = looks[target], -look.at.timeIntervalSinceNow < 300 { return look.posts }
            let found = try await media.extract(target)
            looks = looks.filter { -$0.value.at.timeIntervalSinceNow < 300 }
            looks[target] = (.now, found)
            return found
        }
        guard let post = posts.first(where: { $0.id == task.postId }) else { throw AppError(.DELETED) }
        return post
    }

    /// `task` with addresses that were looked up just now. `whole` leaves out sizes whose sound comes separately.
    private func fresh(_ task: DownloadTask, whole: Bool = false) async throws -> DownloadTask {
        guard let target = LinkParser.parse(task.sourceUrl) else { throw AppError(.BAD_LINK) }
        var item: MediaItem?
        if case .profile(let platform, let username) = target { // the only file whose source is a profile
            item = try await media.of(platform).avatar(media.of(platform).profile(username) { _ in })
        } else {
            let post = try await post(target, task)
            item = task.type == .AUDIO && !task.extractAudio ? post.audio : post.items.first { $0.index == task.itemIndex }
        }
        if whole { item?.variants.removeAll { $0.audioURL != nil } }
        // The size chosen when the file was queued, as long as it still exists.
        guard let item, let variant = item.variants.first(where: { $0.name != nil && $0.name == task.variant }) ?? pick(item) else { throw AppError(.PARSE, "no address in post") }
        var found = task
        (found.url, found.audioUrl, found.variant) = (variant.url, variant.audioURL, variant.name)
        edit(task.id) { ($0.url, $0.audioUrl, $0.variant) = (found.url, found.audioUrl, found.variant) }
        return found
    }

    private func transfer(_ task: DownloadTask) async throws {
        var source = task, refreshed = false, attempt = 0
        while true {
            do {
                if source.url.isEmpty { refreshed = true; source = try await fresh(source) }
                if let free = try? URL.applicationSupportDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage,
                   free > 0, Int(free) < source.totalBytes * 3 + 50_000_000 { throw AppError(.NO_SPACE) }
                let sound: URL? = if let url = source.audioUrl { try await fetch(url, "\(task.id).sound") } else { nil }
                let file = try await fetch(source.url, "\(task.id).part")
                return try await finish(source, file, sound)
            } catch let error as HttpStatus {
                // Signed links expire, which is normal for a long queue: ask the post page for a new one, once.
                if (400...410).contains(error.code), !refreshed { refreshed = true; Fetcher.discard(task.id); source = try await fresh(source); continue }
                attempt += 1
                if error.code < 500 && error.code != 429 || attempt > 4 { throw error }
            } catch let error as URLError where error.code != .cancelled {
                attempt += 1
                if !online || attempt > 4 { throw error }
            } catch let error as AppError where error.detail == "Photos refused" && source.audioUrl != nil {
                Fetcher.discard(task.id) // the ready-made 720 pixels are taken by every iPhone
                source = try await fresh(source, whole: true)
                continue
            }
            try await Task.sleep(for: .seconds(pow(2, Double(attempt)) + .random(in: 0...1)))
        }
    }

    private func fetch(_ address: String, _ name: String) async throws -> URL {
        guard let url = URL(string: address), url.scheme == "https" else { throw AppError(.PARSE, "no address") }
        var request = Http.fileRequest(url, jar)
        request.allowsExpensiveNetworkAccess = !settings.now.wifiOnly
        return try await fetcher.fetch(request, as: name)
    }

    private func finish(_ task: DownloadTask, _ part: URL, _ sound: URL?) async throws {
        guard let kind = FileKind.of(part, task.extractAudio ? .VIDEO : task.type) else {
            Fetcher.discard(task.id)
            throw AppError(.PARSE, "server sent something that is not media")
        }
        try Task.checkCancellation()
        // From here on it goes through, or a late "pause" would save the file twice.
        let result = Task { () -> (name: String, uri: String, bytes: Int) in
            var file = Fetcher.done("\(task.id).out.\(kind.rawValue)"), final = kind
            try? FileManager.default.removeItem(at: file)
            try FileManager.default.linkItem(at: part, to: file) // Photos and AVFoundation go by the ending of the name
            if task.extractAudio {
                let out = Fetcher.done("\(task.id).made.m4a")
                try await Saver.sound(of: AVURLAsset(url: file), to: out)
                (file, final) = (out, .m4a)
            } else if let sound {
                let track = Fetcher.done("\(task.id).track.m4a"), out = Fetcher.done("\(task.id).made.mp4")
                try? FileManager.default.removeItem(at: track)
                try FileManager.default.linkItem(at: sound, to: track)
                do { try await Saver.join(file, track, to: out) } catch { throw AppError(.STORAGE, "Photos refused") }
                file = out
            }
            let bytes = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            do {
                let saved = try await saver.publish(file, final, task, template: settings.now.nameTemplate)
                return (saved.name, saved.uri, bytes)
            } catch {
                if AppError.of(error)?.kind == .NO_SPACE { throw error }
                throw error as? AppError ?? AppError(.STORAGE, "Photos refused")
            }
        }
        let done = try await result.value
        edit(task.id) { ($0.status, $0.error, $0.fileName, $0.outputUri, $0.totalBytes, $0.finishedAt, $0.url, $0.audioUrl) = (.DONE, nil, done.name, done.uri, done.bytes, Date.now.ms, "", nil) }
        saved.insert(task.mediaKey)
        Fetcher.discard(task.id)
    }
}
