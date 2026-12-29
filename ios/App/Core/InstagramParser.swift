import Foundation

/// Pure JSON-to-model mapping for Instagram.
enum InstagramParser {
    private static let alphabet = Array("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_")

    /// Post codes are the numeric media id in base 64; codes of private posts carry a 28-character key at the end.
    static func mediaId(_ code: String) -> String {
        var digits: [Int] = [0] // decimal, lowest first: newer ids may not fit into 64 bits
        for letter in code.count > 28 ? code.dropLast(28) : code[...] {
            var carry = alphabet.firstIndex(of: letter) ?? 0
            for i in digits.indices { carry += digits[i] * 64; digits[i] = carry % 10; carry /= 10 }
            while carry > 0 { digits.append(carry % 10); carry /= 10 }
        }
        return digits.reversed().map(String.init).joined()
    }

    static func profile(_ user: JSON?) -> Profile? {
        guard let user, let id = user.str("pk") ?? user.str("id"), let name = user.str("username") else { return nil } // web pages put another number under "id"
        return Profile(
            platform: .INSTAGRAM, id: id, username: name, name: user.str("full_name") ?? "", bio: user.str("biography") ?? "",
            avatar: avatar(user) ?? user.str("profile_pic_url"), posts: user.int("media_count"), followers: user.int("follower_count"),
            following: user.int("following_count"), isPrivate: user.bool("is_private")
        )
    }

    /// What anybody sees on a profile's web page. `highlights` is nil when the page leaves them out.
    struct ProfilePage { var profile: Profile; var posts: MediaPage; var highlights: [Highlight]? }

    static func profilePage(_ html: String?) -> ProfilePage? {
        let users = users(html)
        guard let html, let user = users.first(where: { $0.str("username") != nil }), var profile = profile(user) else { return nil }
        profile.posts = postCount.groups(html).flatMap { Int($0[1].replacingOccurrences(of: ",", with: "")) } ?? -1
        let timeline = users.lazy.map { $0.at("polaris_ordered_timeline_connection") }.first { $0.exists } ?? .missing
        let lit = user.at("lox_highlights_connection")
        return ProfilePage(
            profile: profile, posts: firstPage(timeline, profile.username),
            highlights: !lit.exists ? nil : lit.list("edges").map { $0.at("node") }.compactMap { node in
                node.str("id").map { Highlight(id: $0, title: node.str("title") ?? "", cover: node.str("cover_media_cropped_thumbnail_url")) }
            }
        )
    }

    /// The page splits a profile over several answers, each with some of its fields.
    private static func users(_ html: String?) -> [JSON] {
        JSON.blocks(html, "\"xig_user_by_username\"").compactMap { block in block.first { let user = $0.at("xig_user_by_username"); return user.isObject ? user : nil } }
    }

    private static func firstPage(_ connection: JSON, _ username: String) -> MediaPage {
        let posts = connection.list("edges").compactMap { preview($0.at("node"), username) }
        return MediaPage(posts: posts, next: !posts.isEmpty && connection.bool("page_info", "has_next_page") ? scroll : nil)
    }

    /// A post as listed on the profile page: one small picture and no file addresses, those are looked up on download.
    private static func preview(_ node: JSON, _ username: String) -> MediaPost? {
        guard let code = node.str("code") else { return nil }
        let album = node.int("media_type") == 8, caption = node.str("caption", "text") ?? "", takenAt = date(mediaId(code))
        let url = "https://www.instagram.com/\(node.str("product_type") == "clips" ? "reel" : "p")/\(code)/"
        let item = MediaItem(
            platform: .INSTAGRAM, postId: code, index: album ? MediaItem.wholePost : 0, username: username,
            type: isVideo(node) || node.str("__typename") == "XIGPolarisVideoMedia" ? .VIDEO : .IMAGE, variants: [], sourceURL: url,
            thumbnail: node.str("display_uri"), takenAt: takenAt, caption: caption, files: album ? max(1, node.int("carousel_media_count")) : 1
        )
        return MediaPost(platform: .INSTAGRAM, id: code, username: username, caption: caption, takenAt: takenAt, sourceURL: url, items: [item])
    }

    private static func isVideo(_ json: JSON) -> Bool { json.int("media_type") == 2 || json.str("product_type") == "clips" }

    /// Some lists leave out the date, but media ids start with it: milliseconds since Instagram's own epoch.
    private static func date(_ mediaId: String?) -> Int { mediaId.flatMap(Int.init).map { ($0 >> 23 + 1_314_220_021_721) / 1000 } ?? 0 }

    /// A list the profile page received while it was scrolled, with whole posts or, for reels, with little more than a cover.
    static func listPage(_ body: String, _ keys: [String], _ username: String) -> MediaPage? {
        guard let list = received(body, keys) else { return nil }
        let posts = list.list("edges").compactMap { edge -> MediaPost? in
            let node = edge.at("node", "media").exists ? edge.at("node", "media") : edge.at("node")
            return post(node, username) ?? preview(node, username)
        }
        return MediaPage(posts: posts, next: list.bool("page_info", "has_next_page") ? scroll : nil)
    }

    /// The object under one of `keys`. Answers can hold several JSON objects, one per line.
    private static func received(_ body: String, _ keys: [String]) -> JSON? {
        for line in body.split(separator: "\n") where keys.contains(where: { line.has("\"\($0)\"") }) {
            if let found = JSON.object(String(line))?.first({ o in keys.lazy.map { o.at($0) }.first { $0.isObject } }) { return found }
        }
        return nil
    }

    static let postLists = ["xdt_api__v1__feed__user_timeline_graphql_connection"]
    static let reelLists = ["clips_connection", "xdt_api__v1__clips__user__connection_v2"]
    static let storyLists = ["xdt_api__v1__feed__reels_media", "xdt_api__v1__feed__reels_media__connection"]
    static let highlightLists = ["highlights"]
    static let member = ["hd_profile_pic_url_info"]
    /// The home page. Marks of what is in there instead of names of lists, as those are only known from other pages.
    static let homeLists = ["image_versions2"]
    static let trayLists = ["xdt_api__v1__feed__reels_tray", "\"reel_type\":"]
    /// Cursor of lists that continue by scrolling the open page.
    static let scroll = "scroll"

    /// What else on the home page holds pictures: advertisements, suggestions, stories and the parts of an album.
    private static let notPosts: Set = ["ad", "explore_story", "suggested_users", "items", "tray", "reels_media", "carousel_media"]

    /// The posts of the home page in their order.
    static func timeline(_ body: String) -> [MediaPost] {
        var found: [MediaPost] = []
        func look(_ node: JSON) {
            if node.isObject {
                if node.str("code") != nil, node.str("user", "username") != nil, node.at("image_versions2").exists || node.at("carousel_media").exists {
                    if node.str("ad_id") == nil, var post = post(node) { post.avatar = node.str("user", "profile_pic_url"); found.append(post) }
                } else { for member in node.members where !notPosts.contains(member.key) { look(member.value) } }
            } else { node.list().forEach(look) }
        }
        answers(body).forEach(look)
        return found.unique(\.id)
    }

    /// Those with a story. Nil when `body` does not have the list.
    static func tray(_ body: String) -> [Person]? {
        let reels = answers(body).flatMap(\.objects).filter { $0.str("latest_reel_media") != nil && $0.str("user", "username") != nil }
        if reels.isEmpty, !body.has("\"tray\"") { return nil }
        return reels.compactMap { reel -> Person? in
            guard var person = person(reel.at("user")) else { return nil }
            person.storyAt = reel.int("latest_reel_media")
            person.watchedAt = reel.int("seen")
            person.storyIds = reel.list("media_ids").compactMap { $0.str() }
            return person.storyAt > 0 ? person : nil
        }.unique(\.id)
    }

    static func people(_ json: JSON) -> PeoplePage? {
        json.at("users").isArray ? PeoplePage(people: json.list("users").compactMap(person), next: json.str("next_max_id")) : nil
    }

    private static func person(_ user: JSON) -> Person? {
        user.str("username").map { Person(id: user.str("pk") ?? user.str("id") ?? $0, username: $0, name: user.str("full_name") ?? "", avatar: user.str("profile_pic_url"), isPrivate: user.bool("is_private")) }
    }

    /// The JSON in `body`, which is an answer, several of them one per line, or a data block of a page.
    private static func answers(_ body: String) -> [JSON] {
        JSON.object(body).map { [$0] } ?? body.split(separator: "\n").compactMap { JSON.object(String($0.dropPrefix("for (;;);"))) }
    }

    static func avatar(_ json: JSON?) -> String? {
        json?.str("hd_profile_pic_url_info", "url") ?? json?.list("hd_profile_pic_versions").max { $0.int("width") < $1.int("width") }?.str("url")
    }

    /// The user `username` as the logged-in profile page describes them; the same page may also describe the viewer.
    static func member(_ page: String, _ username: String) -> JSON? {
        JSON.objects(in: page, with: "\"\(member[0])").lazy.compactMap { block in
            block.find { $0.str("username")?.lowercased() == username.lowercased() && $0.at(member[0]).isObject }
        }.first
    }

    /// Name of the logged-in user `userId` on any page of the site.
    static func viewer(_ page: String, _ userId: String) -> String? {
        JSON.objects(in: page, with: "\"\(userId)").lazy.compactMap { block in
            block.find { ($0.str("id") == userId || $0.str("pk") == userId) && $0.str("username") != nil }?.str("username")
        }.first
    }

    /// The first reels on the public Reels tab of a profile.
    static func reelsTab(_ html: String?, _ username: String) -> MediaPage? {
        users(html).lazy.map { $0.at("polaris_clips_connection") }.first { $0.exists }.map { firstPage($0, username) }
    }

    /// The row of highlights as the logged-in profile page receives it.
    static func highlights(_ body: String) -> [Highlight]? {
        received(body, highlightLists)?.list("edges").compactMap { edge in
            let node = edge.at("node")
            guard let id = node.str("id") else { return nil }
            return Highlight(id: id.after("highlight:") ?? id, title: node.str("title") ?? "",
                             cover: node.str("cover_media", "cropped_image_version", "url") ?? node.str("cover_media", "full_image_version", "url"), count: node.int("media_count"))
        }
    }

    /// The stories of `username`, or the content of a highlight, from their web page. Nil when the page holds neither.
    static func reels(_ page: String, username: String = "", highlight: String? = nil) -> [MediaPost]? {
        let lists = JSON.objects(in: page, with: "\"\(storyLists[0])").compactMap { block in block.find { o in storyLists.contains { o.at($0).isObject } } }
        guard !lists.isEmpty else { return nil }
        // The same answer may bring the neighbours along that a swipe would lead to.
        let wanted = lists.flatMap { $0.list(storyLists[0], "reels_media") + $0.list(storyLists[1], "edges").map { $0.at("node") } }.filter { reel in
            if let highlight { return reel.str("id").map { $0.after("highlight:") ?? $0 } == highlight }
            return username.isEmpty || (reel.str("user", "username").map { $0.lowercased() == username.lowercased() } ?? true)
        }
        return stories(wanted, highlight, username).unique(\.id)
    }

    /// Stories and highlights share one shape; every story becomes its own post. `highlight` is nil for stories.
    static func stories(_ reels: [JSON], _ highlight: String?, _ username: String = "") -> [MediaPost] {
        reels.flatMap { reel in
            let owner = reel.str("user", "username") ?? username
            return reel.list("items").compactMap { item -> MediaPost? in
                guard let id = item.str("pk") ?? item.str("id")?.before("_") else { return nil }
                let user = item.str("user", "username") ?? owner
                guard !user.isEmpty else { return nil }
                return build(item, [item], id, user, highlight.map { "https://www.instagram.com/stories/highlights/\($0)/" } ?? "https://www.instagram.com/stories/\(user)/\(id)/")
            }
        }
    }

    /// One entry of "items": a photo, a video or a carousel.
    static func post(_ json: JSON, _ fallbackUser: String = "") -> MediaPost? {
        guard let code = json.str("code") else { return nil }
        let user = json.str("user", "username") ?? fallbackUser, parts = json.list("carousel_media")
        guard !user.isEmpty else { return nil }
        return build(json, parts.isEmpty ? [json] : parts, code, user, "https://www.instagram.com/\(json.str("product_type") == "clips" ? "reel" : "p")/\(code)/")
    }

    /// Finds a post in the data blocks of its web page by its code, since the names around it change with every redesign.
    static func embeddedPost(_ html: String?, _ code: String) -> JSON? {
        JSON.blocks(html, "\"code\":\"\(code)\"").lazy.compactMap { block in
            block.find { $0.str("code") == code && $0.str("user", "username") != nil && ($0.at("image_versions2").exists || $0.at("carousel_media").exists) }
        }.first
    }

    private static let size = Rx("_([ps])([0-9]{2,5})x[0-9]")
    private static let postCount = Rx("([0-9,]+) Posts")

    /// Whether the logged-in person follows `user`, or nil when the answer leaves that out.
    static func follows(_ user: JSON?) -> Bool? { user?.str("friendship_status", "following").flatMap { Bool($0) } }
    static func isPrivate(_ json: JSON) -> Bool { json.bool("user", "is_private") || json.bool("owner", "is_private") }

    private static func build(_ json: JSON, _ parts: [JSON], _ id: String, _ user: String, _ url: String) -> MediaPost? {
        let caption = json.str("caption", "text") ?? "", at = json.int("taken_at"), takenAt = at > 0 ? at : date(json.str("pk"))
        var items: [MediaItem] = []
        for (index, part) in parts.enumerated() {
            let images = part.list("image_versions2", "candidates").compactMap { image($0, part) }.sorted { $0.width > $1.width }
            let videos = part.list("video_versions").compactMap(variant).unique(\.url).sorted { $0.width > $1.width }
            // A video listed without its address is looked up on download; its cover must not be taken for a photo.
            let video = !videos.isEmpty || isVideo(part)
            if !video, images.isEmpty { continue }
            items.append(MediaItem(
                platform: .INSTAGRAM, postId: id, index: index, username: user, type: video ? .VIDEO : .IMAGE, variants: video ? videos : images, sourceURL: url,
                thumbnail: thumbnail(images, 320), poster: thumbnail(images, 640), seconds: part.int("video_duration"), takenAt: takenAt, caption: caption
            ))
        }
        guard !items.isEmpty else { return nil }
        return MediaPost(platform: .INSTAGRAM, id: id, username: user, name: json.str("user", "full_name") ?? "", caption: caption, takenAt: takenAt, sourceURL: url,
                         items: items, popularity: max(0, json.int("like_count")))
    }

    /// Web pages list images without sizes. Their address tells: "_p720x720" is 720 wide, no size is the original. The rest, square crops
    /// ("stp=c") and "_s" duplicates, is of no use.
    private static func image(_ json: JSON, _ part: JSON) -> Variant? {
        guard var listed = variant(json) else { return nil }
        if listed.width > 0 { return listed }
        let found = size.groups(listed.url)
        if found?[1] == "s" || listed.url.has("stp=c") { return nil }
        let full = part.int("original_width")
        listed.width = found.flatMap { Int($0[2]) } ?? full
        listed.height = full > 0 ? listed.width * part.int("original_height") / full : 0
        return listed
    }

    private static func variant(_ json: JSON) -> Variant? {
        json.str("url").map { Variant(url: $0, width: json.int("width"), height: json.int("height"), bitrate: json.int("bandwidth")) }
    }

    /// The smallest that is wide enough.
    private static func thumbnail(_ images: [Variant], _ width: Int) -> String? { (images.last { $0.width >= width } ?? images.first)?.url }
}
