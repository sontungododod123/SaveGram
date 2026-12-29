import SwiftUI

/// What pasted or shared links lead to.
struct ResultView: View {
    let links: [String]
    @Environment(Router.self) private var router
    @Environment(Settings.self) private var settings
    @Environment(Downloads.self) private var downloads
    @State private var found: [String: Outcome] = [:]
    enum Outcome { case posts([MediaPost]), page(Platform, String), problem(AppError, Platform?) }

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                ForEach(links, id: \.self) { link in
                    switch found[link] {
                    case nil: Waiting(link: link)
                    case .posts(let posts): ForEach(posts) { PostCard(post: $0, all: posts) }
                    case .page(let platform, let name):
                        Button { router.push(.profile(platform, name)) } label: { Label("Mở trang @\(name)", systemImage: platform.symbol).font(.headline).frame(maxWidth: .infinity, minHeight: 60).background(Paint.quiet, in: .rect(cornerRadius: 22)) }
                            .buttonStyle(Press()).padding(.horizontal, 16)
                    case .problem(let error, let platform): Problem(error: error, platform: platform) { found[link] = nil; Task { await look(link) } }
                    }
                }
            }
            .padding(.vertical, 12)
        }
        .navigationTitle(links.count > 1 ? "\(links.count) link" : "Đã tìm thấy").navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            let posts = all, count = posts.reduce(0) { $0 + $1.fileCount }
            if posts.count > 1 {
                BigButton(title: "Tải tất cả (\(count) file)", symbol: "arrow.down") { router.queued(downloads.begin(downloads.plan(posts), again: true)) }.padding(.horizontal, 16).padding(.bottom, 8)
            }
        }
        .task(id: router.logins) {
            for link in links { if case .posts? = found[link] { continue }; if case .page? = found[link] { continue }; found[link] = nil; await look(link) }
        }
    }

    private var all: [MediaPost] { links.flatMap { link -> [MediaPost] in if case .posts(let posts)? = found[link] { posts } else { [] } } }

    private func look(_ link: String) async {
        var platform: Platform?
        do {
            let media = Hub.shared.media, target = try await media.resolve(link)
            switch target {
            case .profile(let p, let name): withAnimation { found[link] = .page(p, name) }; return
            case .handle: throw AppError(.BAD_LINK)
            case .post(let p, _, _, _), .story(let p, _, _), .shortLink(let p, _): platform = p
            case .highlight: platform = .INSTAGRAM
            }
            let posts = try await media.extract(target)
            withAnimation(.easeOut(duration: 0.25)) { found[link] = .posts(posts) }
            if settings.now.autoDownloadOnShare { router.queued(downloads.begin(downloads.plan(posts))) }
        } catch { if let error = AppError.of(error) { withAnimation { found[link] = .problem(error, platform) } } }
    }
}

private struct Waiting: View {
    let link: String
    var body: some View {
        VStack(spacing: 14) {
            ProgressView().controlSize(.large)
            Text(String(link.dropPrefix("https://").dropPrefix("www."))).font(.footnote).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
        }
        .frame(maxWidth: .infinity, minHeight: 220).padding(.horizontal, 24)
    }
}

/// A post with its files and the button for them.
struct PostCard: View {
    let post: MediaPost
    /// Those to swipe through from here.
    let all: [MediaPost]
    var story = false
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Button { router.push(.profile(post.platform, post.username)) } label: {
                HStack(spacing: 10) {
                    if let avatar = post.avatar { Avatar(address: avatar, platform: post.platform, size: 36, ring: nil) } else {
                        Image(systemName: post.platform.symbol).font(.footnote.weight(.bold)).foregroundStyle(.white).frame(width: 36, height: 36).background(post.platform.field.base, in: .circle)
                    }
                    VStack(alignment: .leading, spacing: 1) {
                        Text("@" + post.username).font(.headline).lineLimit(1)
                        if post.takenAt > 0 { Text(Say.ago(seconds: post.takenAt)).font(.caption).foregroundStyle(.secondary) }
                    }
                    Spacer()
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain).padding(.horizontal, 20)
            pictures
            if !post.caption.isEmpty { Text(post.caption).font(.subheadline).lineLimit(4).textSelection(.enabled).padding(.horizontal, 20) }
            let done = post.saved(in: downloads.saved), video = post.items.contains { $0.type == .VIDEO }
            HStack(spacing: 10) {
                BigButton(title: done ? "Đã tải" : post.fileCount > 1 ? "Tải \(post.fileCount) file" : video ? "Tải video" : "Tải ảnh", symbol: done ? "checkmark" : "arrow.down") {
                    router.queued(downloads.begin(downloads.plan([post]), again: true))
                }
                if post.items.count == 1, video, let item = post.items.first {
                    Button { router.queued(downloads.enqueue([DownloadTask(item, item.variants.first { $0.audioURL == nil } ?? item.variants.first, extractAudio: true)])) } label: {
                        Image(systemName: "waveform").font(.headline).frame(width: 52, height: 52).background(Paint.quiet, in: .circle)
                    }
                    .buttonStyle(Press()).accessibilityLabel("Chỉ tải âm thanh")
                }
            }
            .padding(.horizontal, 16)
        }
    }

    @ViewBuilder private var pictures: some View {
        if post.items.count == 1, let item = post.items.first {
            tile(item, side: 1100).aspectRatio(ratio(item), contentMode: .fit).frame(maxHeight: 480).clipShape(.rect(cornerRadius: 20, style: .continuous)).frame(maxWidth: .infinity).padding(.horizontal, 16)
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 8) { ForEach(post.items) { item in tile(item, side: 800).frame(width: 220, height: 290).clipShape(.rect(cornerRadius: 16, style: .continuous)) } }.padding(.horizontal, 16)
            }
            .frame(height: 290)
        }
    }

    private func ratio(_ item: MediaItem) -> CGFloat {
        guard let size = item.variants.first, size.width > 0, size.height > 0 else { return item.type == .VIDEO ? 9 / 16 : 4 / 5 }
        return min(1.9, max(0.56, CGFloat(size.width) / CGFloat(size.height)))
    }

    private func tile(_ item: MediaItem, side: CGFloat) -> some View {
        Button { router.viewer = .init(posts: all, start: post.id, story: story) } label: {
            Remote(address: item.poster ?? item.thumbnail ?? item.variants.last?.url, side: side).overlay { if item.type == .VIDEO { PlayMark() } }
                .overlay(alignment: .bottomTrailing) { if item.seconds > 0 { Length(seconds: item.seconds).padding(10) } }
        }
        .buttonStyle(Press()).accessibilityLabel(item.type == .VIDEO ? "Xem video" : "Xem ảnh")
    }
}

struct PlayMark: View { var body: some View { Image(systemName: "play.fill").font(.title2).foregroundStyle(.white).frame(width: 58, height: 58).background(.ultraThinMaterial, in: .circle).environment(\.colorScheme, .dark) } }
struct Length: View {
    let seconds: Int
    var body: some View { Text(Say.length(seconds)).font(.caption2.weight(.semibold)).monospacedDigit().foregroundStyle(.white).padding(.horizontal, 7).padding(.vertical, 3).background(.black.opacity(0.6), in: .capsule) }
}

/// What is in a highlight.
struct HighlightView: View {
    let platform: Platform, highlight: Highlight
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @State private var posts: [MediaPost]?
    @State private var error: AppError?

    var body: some View {
        ScrollView {
            if let error { Problem(error: error, platform: platform) { self.error = nil; Task { await load() } } }
            else if let posts { Grid3(posts: posts, story: true) }
            else { ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 300) }
        }
        .navigationTitle(highlight.title.isEmpty ? "Highlight" : highlight.title).navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            if let posts, !posts.isEmpty { BigButton(title: "Tải \(posts.count) file", symbol: "arrow.down") { router.queued(downloads.begin(downloads.plan(posts), again: true)) }.padding(.horizontal, 16).padding(.bottom, 8) }
        }
        .task(id: router.logins) { if posts == nil { await load() } }
    }
    private func load() async {
        error = nil
        guard let target = LinkParser.parse(platform.highlightURL(highlight.id)) else { return }
        do { posts = try await Hub.shared.media.extract(target) } catch { self.error = AppError.of(error) }
    }
}

/// Posts as three pictures in a row.
struct Grid3: View {
    let posts: [MediaPost]
    var story = false
    var fresh: Set<String> = []
    var selecting = false
    var selected: Set<String> = []
    var onToggle: (MediaPost) -> Void = { _ in }
    var onHold: (MediaPost) -> Void = { _ in }
    var onEnd: () -> Void = {}
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @Environment(\.accent) private var accent

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 3), spacing: 2) {
            ForEach(posts) { post in
                let on = selected.contains(post.id)
                Button { selecting ? onToggle(post) : (router.viewer = .init(posts: posts, start: post.id, story: story)) } label: { cell(post, on) }
                    .buttonStyle(Press())
                    .contextMenu {
                        if !selecting {
                            Button("Tải xuống", systemImage: "arrow.down") { router.queued(downloads.begin(downloads.plan([post]), again: true)) }
                            Button("Chọn", systemImage: "checkmark.circle") { onHold(post) }
                            Button("Chép link", systemImage: "link") { UIPasteboard.general.string = post.sourceURL; router.say("Đã chép link") }
                        }
                    }
                    .accessibilityLabel("\(post.items.first?.type == .VIDEO ? "Video" : "Ảnh")\(post.caption.isEmpty ? "" : ", " + post.caption.prefix(80))").accessibilityAddTraits(on ? .isSelected : [])
                    .onAppear { if post.id == posts.last?.id { onEnd() } }
            }
        }
    }

    private func cell(_ post: MediaPost, _ on: Bool) -> some View {
        let first = post.items.first
        return Remote(address: post.thumbnail, side: 480).aspectRatio(3 / 4, contentMode: .fit)
            .overlay(alignment: .topTrailing) {
                HStack(spacing: 4) {
                    if post.fileCount > 1 { Image(systemName: "square.on.square.fill") } else if first?.type == .VIDEO { Image(systemName: "play.fill") }
                }
                .font(.footnote).foregroundStyle(.white).shadow(radius: 3).padding(8)
            }
            .overlay(alignment: .bottomLeading) { if fresh.contains(post.id) { Text("Mới").font(.caption2.weight(.bold)).foregroundStyle(Paint.onNews).padding(.horizontal, 7).padding(.vertical, 3).background(Paint.news, in: .capsule).padding(6) } }
            .overlay(alignment: .bottomTrailing) { if let seconds = first?.seconds, seconds > 0 { Length(seconds: seconds).padding(6) } }
            .overlay { if on { Rectangle().fill(accent.field.base.opacity(0.35)) } }
            .overlay(alignment: .topLeading) {
                if selecting { Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette).foregroundStyle(.white, on ? accent.field.base : .black.opacity(0.25)).padding(6) }
                else if post.saved(in: downloads.saved) { Image(systemName: "checkmark.circle.fill").symbolRenderingMode(.palette).foregroundStyle(.white, Paint.good).padding(7) }
            }
    }
}
