import Foundation
import VideoToolbox

/// Pure page-to-model mapping for Facebook, whose pages carry their data as JSON in script elements.
enum FacebookParser {
    /// Names of the lists on the Photos, Videos and Reels tabs of a profile.
    static let lists = ["pageItems", "all_videos", "aggregated_fb_shorts"]
    static let storyLists = ["unified_stories", "unified_stories_with_notes"]

    private static let videoLink = Rx(#"facebook\.com/(?:(reel)/|watch/?\?v=|[^/]+/videos/(?:[^/]+/)?)([0-9]{5,25})"#)
    private static let userId = Rx(#""userID":"([0-9]+)""#)
    private static let viewerName = Rx(#""NAME":("(?:[^"\\]|\\.)+")"#)
    private static let representation = Rx("<Representation([^>]*)>.*?<BaseURL>([^<]*)</BaseURL>", .dotMatchesLineSeparators)
    private static let attribute = Rx(#"([A-Za-z0-9_]+)="([^"]*)""#)
    private static let count = Rx(#"([0-9.,]+)\s*(K|M|B|nghìn|triệu|tỷ)?"#, .caseInsensitive)

    /// Formats Photos and this iPhone can play. Facebook's large files are mostly VP9, which no iPhone takes, or AV1, which newer ones do.
    static var playable: Set<String> = Set(["avc1", "hvc1", "hev1"]).union(VTIsHardwareDecodeSupported(kCMVideoCodecType_AV1) ? ["av01"] : [])

    /// Shown for content that is gone as well as for content this visitor may not see. Every page names this component, only such a page uses it.
    static func isMissing(_ html: String) -> Bool { html.has(#""resource":{"__dr":"CometErrorRoot.react"}"#) }

    /// Name of the person who is logged in, from any page.
    static func viewer(_ html: String?) -> String? { html.flatMap(viewerName.groups).flatMap { JSON.object("{\"n\":\($0[1])}")?.str("n") } }

    /// `photo` is the picture behind the avatar.
    struct ProfilePage { var profile: Profile; var photo: String?; var photos: MediaPage? }

    static func profilePage(_ html: String?) -> ProfilePage? {
        let user = JSON.blocks(html, "\"profile_header_renderer\"").lazy.compactMap { block in
            block.first { let user = $0.at("profile_header_renderer", "user"); return user.isObject ? user : nil }
        }.first
        guard let html, let user else { return nil }
        // Some people get a scrambled id there; the page names the plain one elsewhere.
        guard let id = user.str("id").flatMap({ $0.hasPrefix("pfbid") ? nil : $0 }) ?? userId.groups(html)?[1] else { return nil }
        let username = vanity(user.str("url")) ?? id, counts = user.at("profile_social_context").objects
        return ProfilePage(
            profile: Profile(
                platform: .FACEBOOK, id: id, username: username, name: user.str("name") ?? "", avatar: user.str("profilePicLarge", "uri") ?? user.str("profilePicMedium", "uri"),
                followers: number(counts, "/followers"), following: number(counts, "/following"), storyId: user.list("story_bucket", "nodes").first?.str("id")
            ),
            photo: user.str("profilePhoto", "id"), photos: list(html, "photos", username)
        )
    }

    private static func number(_ context: [JSON], _ link: String) -> Int {
        guard let text = context.first(where: { $0.str("uri")?.has(link) == true })?.str("text", "text"), let found = count.groups(text) else { return -1 }
        let factor: Double
        switch found[2].lowercased() {
        case "k", "nghìn": factor = 1e3
        case "m", "triệu": factor = 1e6
        case "b", "tỷ": factor = 1e9
        default: return Int(found[1].filter(\.isNumber)) ?? -1
        }
        return Double(found[1].replacingOccurrences(of: ",", with: ".")).map { Int(($0 * factor).rounded()) } ?? -1
    }

    /// The name in a profile's address, or the number where there is none.
    private static func vanity(_ url: String?) -> String? { if case .profile(_, let name)? = url.flatMap(LinkParser.parse) { name } else { nil } }

    /// A list from a tab's page or from what it received while scrolling. `tab` comes back as the cursor of the next page.
    static func list(_ body: String, _ tab: String, _ username: String) -> MediaPage? {
        for key in lists {
            let found = JSON.objects(in: body, with: "\"" + key).lazy.compactMap { $0.first { let list = $0.at(key); return list.at("edges").isArray ? list : nil } }.first
            guard let found else { continue }
            return MediaPage(posts: found.list("edges").compactMap { card($0.at("node"), username) }.unique(\.id), next: found.bool("page_info", "has_next_page") ? tab : nil)
        }
        return nil
    }

    /// Photos are listed with their file, videos with little more than a cover: their files are looked up on download.
    private static func card(_ node: JSON, _ username: String) -> MediaPost? {
        let link = node.first { object in object.members.lazy.compactMap { $0.value.str() }.filter { $0.has("facebook.com") }.compactMap(videoLink.groups).first }
        if let link {
            let url = "https://www.facebook.com/" + (link[1].isEmpty ? "watch/?v=\(link[2])" : "reel/\(link[2])/")
            let seconds = node.first { let ms = $0.int("playable_duration_in_ms"); return ms > 0 ? ms / 1000 : nil } ?? 0
            return post(link[2], username, "", "", 0, url, [Media(type: .VIDEO, variants: [], thumbnail: node.first(cover), seconds: seconds)])
        }
        guard let photo = node.find({ $0.str("__typename") == "Photo" && $0.str("id") != nil }), let id = photo.str("id"), var media = media(photo) else { return nil }
        media.thumbnail = cover(node) ?? media.thumbnail
        return post(id, username, "", "", 0, "https://www.facebook.com/photo/?fbid=\(id)", [media])
    }

    private static func cover(_ node: JSON) -> String? {
        node.str("thumbnailImage", "uri") ?? node.str("image", "uri") ?? node.str("previewImage", "uri") ?? node.str("preferred_thumbnail", "image", "uri")
    }

    private struct Media { var type: MediaType; var variants: [Variant]; var thumbnail: String?; var seconds = 0 }

    /// A "Photo" or "Video" object.
    private static func media(_ json: JSON) -> Media? {
        switch json.str("__typename") {
        case "Photo":
            let sizes = ["viewer_image", "photo_image", "full_image", "image"].map { json.at($0) }
                .compactMap { size in size.str("uri").map { Variant(url: $0, width: size.int("width"), height: size.int("height")) } }
                .unique(\.url).sorted { $0.width > $1.width }
            return sizes.isEmpty ? nil : Media(type: .IMAGE, variants: sizes, thumbnail: sizes.last?.url)
        case "Video": return video(json)
        default: return nil
        }
    }

    private static func video(_ json: JSON) -> Media {
        let files = json.at("videoDeliveryLegacyFields").exists ? json.at("videoDeliveryLegacyFields") : json
        let ready = json.list("videoDeliveryResponseFragment", "videoDeliveryResponseResult", "progressive_urls")
        func url(_ quality: String, _ names: String...) -> String? {
            names.lazy.compactMap { files.str($0) }.first ?? ready.first { $0.str("metadata", "quality") == quality }?.str("progressive_url")
        }
        let width = json.int("width"), height = json.int("height")
        // The page gives the size of the original. The files are 720 and 360 pixels on the short side.
        func variant(_ url: String?, _ short: Int) -> Variant? {
            guard let url else { return nil }
            if width <= 0 || height <= 0 { return Variant(url: url) }
            return width < height ? Variant(url: url, width: short, height: short * height / width) : Variant(url: url, width: short * width / height, height: short)
        }
        let small = [variant(url("HD", "browser_native_hd_url", "playable_url_quality_hd"), 720), variant(url("SD", "browser_native_sd_url", "playable_url"), 360)]
        let seconds = json.int("playable_duration_in_ms") / 1000
        return Media(type: .VIDEO, variants: large(json) + small.compactMap { $0 }.unique(\.url), thumbnail: cover(json), seconds: seconds > 0 ? seconds : json.int("length_in_second"))
    }

    /// Sizes above the ready-made 720 pixels. They come as video and sound apart.
    private static func large(_ json: JSON) -> [Variant] {
        guard let manifest = json.first({ $0.str("dash_manifest_xml_string") ?? $0.str("manifest_xml") }) else { return [] }
        let files: [[String: String]] = representation.all(manifest).compactMap { found in
            let url = found[2].trimmingCharacters(in: .whitespacesAndNewlines)
            guard !url.isEmpty else { return nil }
            var file = ["url": url.replacingOccurrences(of: "&amp;", with: "&")]
            for pair in attribute.all(found[1]) { file[pair[1]] = pair[2] }
            return file
        }
        func rate(_ file: [String: String]) -> Int { file["bandwidth"].flatMap { Int($0) } ?? 0 }
        guard let sound = files.filter({ $0["mimeType"] == "audio/mp4" && $0["codecs"]?.hasPrefix("mp4a") == true }).max(by: { rate($0) < rate($1) })?["url"] else { return [] }
        return files.compactMap { file -> Variant? in
            guard let width = file["width"].flatMap({ Int($0) }), let height = file["height"].flatMap({ Int($0) }), min(width, height) > 720,
                  playable.contains(file["codecs"]?.before(".") ?? "") else { return nil }
            return Variant(url: file["url"]!, width: width, height: height, bitrate: rate(file), audioURL: sound)
        }.sorted { ($0.width, $0.bitrate) > ($1.width, $1.bitrate) }.unique { "\($0.width)x\($0.height)" }
    }

    private static func post(_ id: String, _ username: String, _ name: String, _ caption: String, _ takenAt: Int, _ url: String, _ media: [Media]) -> MediaPost {
        MediaPost(platform: .FACEBOOK, id: id, username: username, name: name, caption: caption, takenAt: takenAt, sourceURL: url, items: media.enumerated().map { index, m in
            MediaItem(platform: .FACEBOOK, postId: id, index: index, username: username, type: m.type, variants: m.variants, sourceURL: url, thumbnail: m.thumbnail,
                      seconds: m.seconds, takenAt: takenAt, caption: caption)
        })
    }

    /// `album` holds the rest when the page shows only the first few of `count` files.
    struct Found { var post: MediaPost; var count: Int; var album: String? }

    /// The photo, video or post with this id, from its own page.
    static func post(_ html: String?, id: String, username: String?, url: String) -> Found? {
        let page = JSON.blocks(html, "\"__typename\"")
        return single(page, id, username, url) ?? feedPost(page, id, username, url)
    }

    private static func single(_ page: [JSON], _ id: String, _ username: String?, _ url: String) -> Found? {
        var found: [(block: JSON, json: JSON, media: Media)] = []
        for block in page {
            for json in block.objects where json.str("id") == id {
                // Reels leave the type out.
                if let media = json.str("__typename") == "Photo" ? media(json) : video(json), !media.variants.isEmpty { found.append((block, json, media)) }
            }
        }
        guard var best = found.first else { return nil }
        for one in found where one.media.variants[0].width > best.media.variants[0].width { best = one }
        var media = best.media
        if media.type == .VIDEO {
            // The page describes a video in several places, some with the ready-made files and some with the large ones only.
            let all = found.flatMap(\.media.variants).sorted { ($0.width, $0.audioURL == nil ? 1 : 0) > ($1.width, $1.audioURL == nil ? 1 : 0) }.unique { "\($0.width)x\($0.height)" }
            let sized = all.filter { $0.width > 0 }
            media.variants = sized.isEmpty ? all : sized
            media.thumbnail = found.lazy.compactMap(\.media.thumbnail).first
            media.seconds = found.map(\.media.seconds).max() ?? 0
        }
        // Other pictures and videos on the page belong to other stories, so the one in the same block is asked first.
        let nearby = best.json.objects + best.block.objects + page.flatMap(\.objects), owner = best.json.str("owner", "id")
        let people = nearby.first { $0.str("name") != nil && (owner == nil || $0.str("id") == owner) && $0.at("url").exists }
            ?? nearby.first { owner != nil && $0.str("id") == owner && $0.str("name") != nil }
        return Found(post: post(id, vanity(people?.str("url")) ?? username ?? owner ?? "facebook", people?.str("name") ?? "", caption(nearby), date(nearby), url, [media]), count: 1)
    }

    private static func feedPost(_ page: [JSON], _ id: String, _ username: String?, _ url: String) -> Found? {
        let story = page.lazy.compactMap { block in
            block.first { o in ["node_v2", "node"].lazy.map { o.at($0) }.first { $0.at("comet_sections").exists || $0.at("attachments").exists } }
        }.first
        guard let story else { return nil }
        // Comments can have pictures too, so only these two places are searched.
        let attachment = (story.at("attachments").objects + story.at("comet_sections", "content").objects).lazy.map { $0.at("attachment") }
            .first { !$0.list("all_subattachments", "nodes").isEmpty || media($0.at("media")) != nil }
        guard let attachment else { return nil }
        let several = attachment.list("all_subattachments", "nodes").map { $0.at("media") }
        let files = (several.isEmpty ? [attachment.at("media")] : several).compactMap(media)
        let actor = story.first { o in o.list("actors").first.flatMap { $0.str("name") != nil && $0.str("url") != nil ? $0 : nil } } ?? story.list("actors").first ?? .missing
        let objects = story.objects
        let made = post(story.str("post_id") ?? id, vanity(actor.str("url")) ?? username ?? actor.str("id") ?? "facebook", actor.str("name") ?? "", caption(objects), date(objects), url, files)
        return Found(post: made, count: max(attachment.int("all_subattachments", "count"), files.count), album: attachment.str("mediaset_token"))
    }

    /// Headings have messages as well; those of stories are told apart by the id, base64 of "S:".
    private static func caption(_ objects: [JSON]) -> String {
        objects.first { $0.str("message", "text") != nil && $0.str("id")?.hasPrefix("Uzp") == true }?.str("message", "text") ?? ""
    }

    private static func date(_ objects: [JSON]) -> Int {
        for object in objects { for key in ["creation_time", "publish_time", "created_time"] { let at = object.int(key); if at > 0 { return at } } }
        return 0
    }

    /// Links to everything on an album page.
    static func album(_ html: String?) -> [String] {
        let album = JSON.blocks(html, "\"album\"").lazy.compactMap { $0.first { let media = $0.at("album", "media"); return media.exists ? media : nil } }.first
        return (album?.list("edges") ?? []).map { $0.at("node") }.compactMap { node in
            node.str("id").map { node.str("__typename") == "Video" ? "https://www.facebook.com/watch/?v=\($0)" : "https://www.facebook.com/photo/?fbid=\($0)" }
        }
    }

    /// Adds `more` to the files of `post`, which keep their place.
    static func extend(_ post: MediaPost, _ more: [MediaPost]) -> MediaPost {
        var all = post
        all.items = (post.items + more.flatMap(\.items)).enumerated().map { index, item in
            var item = item
            (item.postId, item.index, item.username, item.sourceURL, item.takenAt, item.caption) = (post.id, index, post.username, post.sourceURL, post.takenAt, post.caption)
            return item
        }
        return all
    }

    private static func edges(_ tray: JSON) -> [JSON] { storyLists.flatMap { tray.list($0, "edges") } }
    private static func trays(_ page: String) -> [JSON] {
        JSON.objects(in: page, with: "\"" + storyLists[0]).flatMap(\.objects).filter { o in storyLists.contains { o.at($0, "edges").isArray } }
    }
    private static func isTray(_ tray: JSON, _ bucket: String) -> Bool { tray.members.contains { $0.value.str()?.hasSuffix(bucket) == true } }

    /// The stories of the tray `bucket`, which is what highlights are as well. Nil when `page` does not hold them (yet): it also brings the
    /// trays of the viewer's friends, and at first that is often all it brings.
    static func stories(_ page: String, _ bucket: String, _ username: String?) -> [MediaPost]? {
        let mine = trays(page).filter { isTray($0, bucket) }
        if mine.isEmpty { return nil }
        if mine.allSatisfy({ edges($0).isEmpty }) { return [] }
        let owner = mine.flatMap(\.objects).lazy.map { $0.at("story_bucket_owner").exists ? $0.at("story_bucket_owner") : $0.at("owner") }.first { $0.str("name") != nil }
        let user = username ?? vanity(owner?.str("url")) ?? owner?.str("id") ?? bucket
        let found = mine.flatMap(edges).compactMap { edge -> MediaPost? in
            let node = edge.at("node")
            guard let raw = node.str("id"), let file = node.at("attachments").first({ media($0).flatMap { $0.variants.isEmpty ? nil : $0 } }) else { return nil }
            return post(LinkParser.facebookStoryId(raw) ?? raw, user, owner?.str("name") ?? "", "", date(node.objects), "https://www.facebook.com/stories/\(bucket)/\(raw)/", [file])
        }.unique(\.id)
        return found.isEmpty ? nil : found
    }

    /// What the trays on `page` look like, for the debug log: names of fields only, nothing of what is in them.
    static func describeTrays(_ page: String, _ bucket: String) -> [String] {
        trays(page).prefix(4).map { tray in
            let story = edges(tray).first?.at("node") ?? .missing
            return "wanted=\(isTray(tray, bucket)) tray=\(tray.members.prefix(15).map(\.key)) stories=\(edges(tray).count) story=\(story.members.prefix(15).map(\.key))"
        }
    }

    static func highlights(_ json: String?) -> [Highlight] {
        (json.flatMap(JSON.object)?.list("list") ?? []).compactMap { one in
            one.str("id").map { Highlight(id: $0, title: String((one.str("title") ?? "").split(separator: "\n").first ?? ""), cover: one.str("cover")) }
        }
    }
}
