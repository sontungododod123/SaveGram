import Foundation

enum DownloadStatus: String, Codable { case QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

extension KeyedDecodingContainer {
    /// Other versions leave fields out, and the Android app those that are as usual.
    func get<T: Decodable>(_ key: Key, _ usual: T) -> T { ((try? decodeIfPresent(T.self, forKey: key)) ?? nil) ?? usual }
}

/// A row of the queue. Finished rows double as the history, so there is no second list to keep in sync. The names are those of the Android app,
/// so that a backup can go from one phone to the other.
struct DownloadTask: Codable, Identifiable, Hashable {
    var id = 0
    var mediaKey: String
    var platform: Platform
    var username: String
    var postId: String
    var itemIndex: Int
    var type: MediaType
    /// The address is a video and only its soundtrack should be kept.
    var extractAudio = false
    var url = ""
    var sourceUrl: String
    var thumbnailUrl: String?
    var caption = ""
    var takenAt = 0
    /// Milliseconds since 1970.
    var createdAt = Date.now.ms
    var status = DownloadStatus.QUEUED
    var error: ErrorKind?
    var totalBytes = 0
    var fileName: String?
    /// "ph:" and the identifier in Photos, or "file:" and the name in the folder of the app.
    var outputUri: String?
    var finishedAt = 0
    /// Set when `url` is a video without sound: both files are joined after the download.
    var audioUrl: String?
    /// `Variant.name` of the size that was chosen.
    var variant: String?
    /// Goes before what is waiting already.
    var ahead = false
    /// The history was cleared since. The row still knows that the file was saved.
    var hidden = false
    /// The person deleted the file in the app. It still counts as saved, or the next look at the whole page would bring it back.
    var thrown = false

    init(_ item: MediaItem, _ variant: Variant?, extractAudio: Bool = false, createdAt: Int = Date.now.ms) {
        mediaKey = extractAudio ? MediaItem.key(item.platform, item.postId, item.index, .AUDIO) : item.key
        (platform, username, postId, itemIndex) = (item.platform, item.username, item.postId, item.index)
        type = extractAudio ? .AUDIO : item.type
        self.extractAudio = extractAudio
        self.createdAt = createdAt
        url = variant?.url ?? ""
        audioUrl = variant?.audioURL
        self.variant = variant?.name
        totalBytes = variant?.size ?? 0
        (sourceUrl, thumbnailUrl, caption, takenAt) = (item.sourceURL, item.thumbnail, item.caption, item.takenAt)
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        mediaKey = try c.decode(String.self, forKey: .mediaKey)
        platform = try c.decode(Platform.self, forKey: .platform)
        username = try c.decode(String.self, forKey: .username)
        postId = try c.decode(String.self, forKey: .postId)
        itemIndex = try c.decode(Int.self, forKey: .itemIndex)
        type = try c.decode(MediaType.self, forKey: .type)
        sourceUrl = try c.decode(String.self, forKey: .sourceUrl)
        (id, extractAudio, url, thumbnailUrl) = (c.get(.id, 0), c.get(.extractAudio, false), c.get(.url, ""), c.get(.thumbnailUrl, nil))
        (caption, takenAt, createdAt, status) = (c.get(.caption, ""), c.get(.takenAt, 0), c.get(.createdAt, 0), c.get(.status, .QUEUED))
        (error, totalBytes, fileName, outputUri) = (c.get(.error, nil), c.get(.totalBytes, 0), c.get(.fileName, nil), c.get(.outputUri, nil))
        (finishedAt, audioUrl, variant) = (c.get(.finishedAt, 0), c.get(.audioUrl, nil), c.get(.variant, nil))
        (ahead, hidden, thrown) = (c.get(.ahead, false), c.get(.hidden, false), c.get(.thrown, false))
    }

    var assetId: String? { outputUri.flatMap { $0.hasPrefix("ph:") ? String($0.dropFirst(3)) : nil } }
    /// Only ever a name inside the folder of the app, whatever a backup says.
    var file: URL? { outputUri.flatMap { $0.hasPrefix("file:") ? URL.documentsDirectory.appending(path: FileNamer.sanitize(String($0.dropFirst(5)))) : nil } }
    var open: Bool { [.QUEUED, .RUNNING, .PAUSED, .FAILED].contains(status) }
}

extension Date {
    var ms: Int { Int(timeIntervalSince1970 * 1000) }
    init(ms: Int) { self.init(timeIntervalSince1970: Double(ms) / 1000) }
}

struct Progress: Equatable {
    var bytes: Int, total: Int
    var fraction: Double? { total > 0 ? min(1, Double(bytes) / Double(total)) : nil }
}

/// What a tap on "download" would fetch, shown before anything starts. `again` was saved before, but its files, `gone`, are no longer on the phone.
struct Plan: Identifiable {
    let id = UUID()
    var new: [DownloadTask]
    var again: [DownloadTask] = []
    var gone: Set<String> = []
    var files = 0, bytes = 0, filesAgain = 0
}

/// The files of `posts` that are not among the `saved` ones, only those of one `type` if that is given.
func wanted(_ posts: [MediaPost], saved: Set<String>, type: MediaType? = nil) -> [MediaItem] {
    posts.flatMap { post -> [MediaItem] in
        var items = post.items.filter { !($0.index < 0 && post.saved(in: saved)) }
        if let type {
            items = items.map { item in
                guard item.index < 0 else { return item }
                var item = item
                (item.index, item.type) = (MediaItem.wholePostOneType, type)
                return item
            }.filter { $0.type == type }
        } else if let audio = post.audio { items.append(audio) }
        return items.filter { !saved.contains($0.key) }
    }
}

/// The real type of a downloaded file, read from its first bytes: what servers and addresses say is often wrong.
enum FileKind: String {
    case jpg, png, webp, heic, mp4, m4a, mp3

    static func of(_ file: URL, _ type: MediaType) -> FileKind? {
        guard let handle = try? FileHandle(forReadingFrom: file) else { return nil }
        defer { try? handle.close() }
        return of((try? handle.read(upToCount: 16)) ?? Data(), type)
    }

    /// Nil when the bytes are not media at all, e.g. an error page served with status 200, or not of this `type`.
    static func of(_ head: Data, _ type: MediaType) -> FileKind? {
        let bytes = [UInt8](head)
        func text(_ range: Range<Int>) -> String { bytes.count >= range.upperBound ? String(decoding: bytes[range], as: UTF8.self) : "" }
        let kind: FileKind
        if bytes.count > 2, bytes[0] == 0xFF, bytes[1] == 0xD8 { kind = .jpg }
        else if text(1..<4) == "PNG" { kind = .png }
        else if text(0..<4) == "RIFF", text(8..<12) == "WEBP" { kind = .webp }
        else if text(4..<8) == "ftyp" { kind = type == .IMAGE && ["heic", "heix", "mif1", "msf1", "hevc"].contains(text(8..<12)) ? .heic : type == .AUDIO ? .m4a : .mp4 }
        else if text(0..<3) == "ID3" || (bytes.count > 2 && bytes[0] == 0xFF && bytes[1] & 0xE0 == 0xE0) { kind = .mp3 }
        else { return nil }
        let fits: MediaType = switch kind { case .jpg, .png, .webp, .heic: .IMAGE; case .mp4: .VIDEO; case .m4a, .mp3: .AUDIO }
        return fits == type ? kind : nil
    }
}
