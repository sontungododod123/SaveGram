import Foundation

extension Calendar { static var here: Calendar { Calendar(identifier: .gregorian) } }

extension Array {
    /// Groups in the order of their first elements.
    func grouped<K: Hashable>(_ key: (Element) -> K) -> [(key: K, all: [Element])] {
        var place: [K: Int] = [:], groups: [(key: K, all: [Element])] = []
        for one in self {
            let key = key(one)
            if let i = place[key] { groups[i].all.append(one) } else { place[key] = groups.count; groups.append((key, [one])) }
        }
        return groups
    }
}

private let hashtag = Rx(#"#[\p{L}\p{N}\p{M}_]+"#)
func hashtags(_ text: String) -> [String] { text.has("#") ? hashtag.all(text).map { $0[0] }.unique { $0 } : [] }

// MARK: - The library

enum Order: String, CaseIterable { case page, month, size }

/// Files that belong together in the library: those of a page, of a month, or simply all.
struct Shelf: Identifiable {
    var id: String
    var title: String
    var files: [DownloadTask]
    var platform: Platform?
    var bytes: Int { files.reduce(0) { $0 + $1.totalBytes } }
}

extension DownloadTask {
    /// What two files of the same page have in common.
    var page: String { "\(platform.rawValue) \(username.lowercased())" }
    var post: String { "\(platform.rawValue) \(postId)" }
    /// `words` are plain, see `String.plain`.
    func has(_ words: String) -> Bool {
        words.isEmpty || username.plain.has(words.hasPrefix("@") ? String(words.dropFirst()) : words) || caption.plain.has(words) || fileName?.plain.has(words) == true
    }
}

func shelves(_ files: [DownloadTask], _ order: Order, _ calendar: Calendar = .here) -> [Shelf] {
    guard !files.isEmpty else { return [] }
    switch order {
    case .page: return files.grouped(\.page).map { Shelf(id: $0.key, title: "@" + $0.all[0].username, files: $0.all, platform: $0.all[0].platform) }
    case .month:
        return files.grouped { calendar.dateComponents([.year, .month], from: Date(ms: $0.finishedAt)) }.map { month, all in
            Shelf(id: "\(month.year ?? 0)-\(month.month ?? 0)", title: "Tháng \(month.month ?? 0), \(String(month.year ?? 0))", files: all)
        }
    case .size: return [Shelf(id: "all", title: "", files: files.stable { $0.totalBytes > $1.totalBytes })]
    }
}

/// Of each group of `files` with the same content all but the oldest. `same` tells contents apart, and is only asked about files of the same size.
func twins(_ files: [DownloadTask], same: (DownloadTask) async -> String?) async -> [DownloadTask] {
    var found: [DownloadTask] = []
    for (_, group) in files.filter({ $0.totalBytes > 0 }).grouped({ "\($0.type.rawValue) \($0.totalBytes)" }) where group.count > 1 {
        var known: [(content: String, file: DownloadTask)] = []
        for file in group { if let content = await same(file) { known.append((content, file)) } }
        for (_, alike) in known.grouped({ $0.content }) { found += alike.map { $0.file }.stable { $0.finishedAt < $1.finishedAt }.dropFirst() }
    }
    return found
}

// MARK: - Looking back

/// A month, or with `year` a whole one, beginning on `from`.
struct Period: Hashable {
    var from: Date
    var year: Bool
    var calendar = Calendar.here

    /// What is worth looking back at `today`: the year while it ends, otherwise the month before.
    static func at(_ today: Date, _ calendar: Calendar = .here) -> Period {
        let now = calendar.dateComponents([.year, .month, .day], from: today), year = now.year ?? 2026, month = now.month ?? 1, day = now.day ?? 1
        func first(_ year: Int, _ month: Int) -> Date { calendar.date(from: DateComponents(year: year, month: month, day: 1)) ?? today }
        if month == 12, day >= 10 { return Period(from: first(year, 1), year: true, calendar: calendar) }
        if month == 1, day <= 20 { return Period(from: first(year - 1, 1), year: true, calendar: calendar) }
        return Period(from: month == 1 ? first(year - 1, 12) : first(year, month - 1), year: false, calendar: calendar)
    }

    private var parts: DateComponents { calendar.dateComponents([.year, .month], from: from) }
    var end: Date { calendar.date(byAdding: year ? .year : .month, value: 1, to: from) ?? from }
    /// Tells one from the other in the settings, the way the Android app writes it.
    var key: String { year ? "\(parts.year ?? 0)" : String(format: "%04d-%02d-01", parts.year ?? 0, parts.month ?? 0) }
    var words: String { year ? "năm \(parts.year ?? 0)" : "tháng \(parts.month ?? 0)" }
    /// How many months the year or days the month has.
    var steps: Int { year ? 12 : calendar.range(of: .day, in: .month, for: from)?.count ?? 31 }
    func step(_ date: Date) -> Int { calendar.component(year ? .month : .day, from: date) - 1 }
    func name(_ step: Int) -> String { year ? "Tháng \(step + 1)" : "Ngày \(step + 1)" }
}

/// What was saved in a period, all of it from the list of downloads.
struct Recap {
    /// Fewer files are not worth looking back at.
    static let enough = 10
    struct Page { var platform: Platform; var username: String; var files: Int }

    let period: Period, files: Int, bytes: Int, kinds: [MediaType: Int]
    /// The ones with most files first.
    let pages: [Page]
    /// Files in each month of the year, or on each day of the month.
    let steps: [Int]
    let hashtags: [(name: String, posts: Int)]
    /// The liked ones first.
    let pictures: [DownloadTask]
    /// Place of the busiest one among `steps`.
    var best: Int { steps.firstIndex(of: steps.max() ?? 0) ?? 0 }

    init?(_ all: [DownloadTask], _ period: Period, liked: (DownloadTask) -> Bool = { _ in false }) {
        let span = period.from.ms..<period.end.ms, rows = all.filter { $0.status == .DONE && span.contains($0.finishedAt) }
        guard rows.count >= Self.enough else { return nil }
        var steps = Array(repeating: 0, count: period.steps), tags: [String: Int] = [:]
        for row in rows { steps[period.step(Date(ms: row.finishedAt))] += 1 }
        // Six files of one post have its caption six times, which is one meeting with the hashtag.
        for row in rows.unique(\.post) { for tag in SaveGram.hashtags(row.caption).map({ $0.lowercased() }).unique({ $0 }) { tags[tag, default: 0] += 1 } }
        (self.period, files, bytes, self.steps) = (period, rows.count, rows.reduce(0) { $0 + $1.totalBytes }, steps)
        kinds = Dictionary(grouping: rows, by: \.type).mapValues(\.count)
        pages = rows.grouped(\.page).map { Page(platform: $0.all[0].platform, username: $0.all[0].username, files: $0.all.count) }.stable { $0.files > $1.files }
        hashtags = tags.sorted { ($1.value, $0.key) < ($0.value, $1.key) }.prefix(8).map { ($0.key, $0.value) }
        let seen = rows.filter { $0.type != .AUDIO }
        pictures = seen.filter(liked) + seen.filter { !liked($0) }.reversed()
    }
}

// MARK: - What was changed in a text

/// The words of both texts, each with whether the other one does not have it in this place.
func difference(_ before: String, _ after: String) -> (gone: [(word: String, new: Bool)], come: [(word: String, new: Bool)]) {
    func words(_ text: String) -> [String] { Array(text.split(whereSeparator: \.isWhitespace).map(String.init).prefix(400)) }
    let old = words(before), new = words(after)
    // What is neither put in nor taken out is what both have in the same order.
    let steps = new.difference(from: old)
    var gone = Set<Int>(), come = Set<Int>()
    for step in steps { switch step { case .remove(let i, _, _): gone.insert(i); case .insert(let i, _, _): come.insert(i) } }
    return (old.enumerated().map { ($1, gone.contains($0)) }, new.enumerated().map { ($1, come.contains($0)) })
}
