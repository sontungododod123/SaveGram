import Foundation

/// Pure mapping of the data TikTok embeds in its pages. Video pages and profile lists use the same item shape.
enum TikTokParser {
    static let dataElement = "__UNIVERSAL_DATA_FOR_REHYDRATION__"
    /// Only means "there is more": the page itself keeps the real cursor.
    static let next = "next"

    /// Nil when the page carries no data, which is what TikTok serves while it checks the browser.
    static func embedded(_ html: String) -> String? {
        guard let mark = html.range(of: "id=\"\(dataElement)\"", options: .literal),
              let open = html.range(of: ">", options: .literal, range: mark.upperBound..<html.endIndex),
              let close = html.range(of: "</script>", options: .literal, range: open.upperBound..<html.endIndex) else { return nil }
        return String(html[open.upperBound..<close.lowerBound])
    }

    static func scope(_ data: String?) -> JSON? {
        let scope = data.flatMap(JSON.object)?.at("__DEFAULT_SCOPE__")
        return scope?.exists == true ? scope : nil
    }

    /// Name of the account the page was opened with, nil for guests.
    static func viewer(_ scope: JSON?) -> String? { scope?.str("webapp.app-context", "user", "uniqueId") }

    static func videoPage(_ scope: JSON?) throws -> MediaPost {
        guard let scope, scope.at("webapp.video-detail").exists else { throw AppError(.PARSE, "no video-detail") }
        let detail = scope.at("webapp.video-detail"), item = detail.at("itemInfo", "itemStruct")
        guard item.exists else {
            let status = detail.int("statusCode")
            let kind: ErrorKind = switch status { case 10216, 10222: .PRIVATE; case 10204, 10215, 10231: .DELETED; case 0: .PARSE; default: .UNKNOWN }
            throw AppError(kind, "TikTok status \(status)")
        }
        if item.bool("author", "privateAccount"), item.str("author", "uniqueId") != viewer(scope), !follows(item.at("author")) { throw AppError(.PRIVATE) }
        guard let post = post(item) else { throw AppError(.PARSE, "itemStruct") }
        return post
    }

    /// "relation" is how the logged-in person stands to `user`: 1 follows, 2 both follow each other.
    private static func follows(_ user: JSON) -> Bool { (1...2).contains(user.int("relation")) }

    static func profilePage(_ scope: JSON?) throws -> Profile {
        guard let scope, scope.at("webapp.user-detail").exists else { throw AppError(.PARSE, "no user-detail") }
        let detail = scope.at("webapp.user-detail"), user = detail.at("userInfo", "user")
        guard let id = user.str("id") else { throw AppError(detail.int("statusCode") == 10222 ? .PRIVATE : .DELETED, "no such user") }
        let stats = detail.at("userInfo", "statsV2").exists ? detail.at("userInfo", "statsV2") : detail.at("userInfo", "stats")
        let own = user.str("uniqueId") == viewer(scope)
        return Profile(
            platform: .TIKTOK, id: id, username: user.str("uniqueId") ?? "", name: user.str("nickname") ?? "", bio: user.str("signature") ?? "",
            avatar: user.str("avatarLarger") ?? user.str("avatarMedium"),
            posts: stats.int("videoCount"), followers: stats.int("followerCount"), following: stats.int("followingCount"),
            isPrivate: !own && !follows(user) && (user.bool("privateAccount") || detail.int("statusCode") == 10222)
        )
    }

    /// Body of an item_list response.
    static func listPage(_ json: JSON?) throws -> MediaPage {
        guard let json else { throw AppError(.PARSE, "no list") }
        return MediaPage(posts: json.list("itemList").compactMap(post), next: json.bool("hasMore") || json.bool("hasMorePrevious") || json.bool("HasMoreAfter") ? next : nil)
    }

    static func post(_ item: JSON) -> MediaPost? {
        // Old pages put the name directly under "author".
        guard let id = item.str("id"), let user = item.str("author", "uniqueId") ?? item.str("author") else { return nil }
        let caption = item.str("desc") ?? "", takenAt = item.int("createTime"), url = "https://www.tiktok.com/@\(user)/video/\(id)"
        let images = item.list("imagePost", "images")
        var items: [MediaItem] = []
        if images.isEmpty {
            let video = item.at("video")
            items = [MediaItem(
                platform: .TIKTOK, postId: id, index: 0, username: user, type: .VIDEO, variants: variants(video), sourceURL: url,
                thumbnail: video.str("cover") ?? video.str("originCover"), seconds: video.int("duration"), takenAt: takenAt, caption: caption
            )]
        } else {
            for (index, image) in images.enumerated() {
                guard let src = image.list("imageURL", "urlList").lazy.compactMap({ $0.str() }).first else { continue }
                items.append(MediaItem(
                    platform: .TIKTOK, postId: id, index: index, username: user, type: .IMAGE,
                    variants: [Variant(url: src, width: image.int("imageWidth"), height: image.int("imageHeight"))],
                    sourceURL: url, thumbnail: src, takenAt: takenAt, caption: caption
                ))
            }
        }
        guard !items.isEmpty else { return nil }
        let music = images.isEmpty ? nil : item.str("music", "playUrl").map {
            MediaItem(platform: .TIKTOK, postId: id, index: 0, username: user, type: .AUDIO, variants: [Variant(url: $0)], sourceURL: url,
                      seconds: item.int("music", "duration"), takenAt: takenAt, caption: caption)
        }
        return MediaPost(
            platform: .TIKTOK, id: id, username: user, name: item.str("author", "nickname") ?? "", caption: caption, takenAt: takenAt, sourceURL: url,
            items: items, audio: music, popularity: max(item.int("statsV2", "playCount"), item.int("stats", "playCount"))
        )
    }

    /// May be empty: the download then reads the address from the video page.
    private static func variants(_ video: JSON) -> [Variant] {
        let width = video.int("width"), height = video.int("height")
        var clean: [(file: Variant, h264: Bool)] = video.list("bitrateInfo").compactMap { info in
            guard let src = info.list("PlayAddr", "UrlList").lazy.compactMap({ $0.str() }).first else { return nil }
            let file = Variant(url: src, width: info.int("PlayAddr", "Width"), height: info.int("PlayAddr", "Height"), bitrate: info.int("Bitrate"), size: info.int("PlayAddr", "DataSize"))
            return (file, (info.str("CodecType") ?? "").hasPrefix("h264"))
        }
        // H.264 first at equal size: everything can open it.
        clean.sort { ($0.file.area, $0.h264 ? 1 : 0, $0.file.bitrate) > ($1.file.area, $1.h264 ? 1 : 0, $1.file.bitrate) }
        var files = clean.map(\.file).unique { "\($0.width)x\($0.height)" }
        if files.isEmpty, let play = video.str("playAddr") { files = [Variant(url: play, width: width, height: height, bitrate: video.int("bitrate"), size: video.int("size"))] }
        if let marked = video.str("downloadAddr") { files.append(Variant(url: marked, width: width, height: height, watermark: true)) }
        return files
    }
}

extension Sequence {
    /// Without those whose `key` came up before.
    func unique<K: Hashable>(_ key: (Element) -> K) -> [Element] {
        var known = Set<K>()
        return filter { known.insert(key($0)).inserted }
    }
}
