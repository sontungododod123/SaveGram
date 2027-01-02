import SwiftUI

/// Downloads something, shows how far that has come, and leads to the queue meanwhile.
struct SaveButton: View {
    let items: [MediaItem], title: String, symbol: String, done: Bool
    @Environment(Downloads.self) private var downloads
    @Environment(Router.self) private var router
    let action: () -> Void
    var body: some View {
        let share = downloads.going(items)
        BigButton(title: share.map { $0 > 0 ? "Đang tải \(Int($0 * 100))%" : "Đang chờ tải" } ?? (done ? "Đã tải" : title), symbol: share != nil ? "arrow.down.circle.dotted" : done ? "checkmark" : symbol, share: share) { share == nil ? action() : router.showQueue() }
            .sensoryFeedback(.success, trigger: share != nil) { was, now in was && !now && done }
    }
}

/// What pasted or shared links lead to.
struct ResultView: View {
    let links: [String]
    @Environment(Router.self) private var router
    @Environment(Settings.self) private var settings
    @Environment(Downloads.self) private var downloads
    @State private var found: [String: Outcome] = [:]
    enum Outcome { case posts([MediaPost]), page(Platform, String), known([DownloadTask]), problem(AppError, Platform?, String?) }
    /// Asked for although their files are here.
    @State private var again = Set<String>()
    @State private var scope = UUID().uuidString

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                ForEach(links, id: \.self) { link in
                    switch found[link] {
                    case nil: Waiting(link: link)
                    case .posts(let posts): ForEach(posts) { PostCard(post: $0, all: posts, scope: scope).transition(.offset(y: 24).combined(with: .opacity)) }
                    case .page(let platform, let name):
                        Button { router.push(.profile(platform, name)) } label: { Label("Mở trang @\(name)", systemImage: platform.symbol).font(.headline).frame(maxWidth: .infinity, minHeight: 60).background(Paint.quiet, in: .rect(cornerRadius: 22)) }
                            .buttonStyle(Press()).padding(.horizontal, 16)
                    case .known(let rows): KnownCard(rows: rows) { again.insert(link); found[link] = nil; Task { await look(link) } }
                    case .problem(let error, let platform, let name):
                        Problem(error: error, platform: platform) { found[link] = nil; Task { await look(link) } }
                        if let platform, let name { Button("Xem trang của @\(name)") { router.push(.profile(platform, name)) }.buttonStyle(.bordered).buttonBorderShape(.capsule) }
                    }
                }
            }
            .padding(.vertical, 12)
        }
        .navigationTitle(links.count > 1 ? "\(links.count) link" : "Đã tìm thấy").navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            let posts = all, count = posts.reduce(0) { $0 + $1.fileCount }
            if posts.count > 1 {
                SaveButton(items: posts.flatMap(\.items), title: "Tải tất cả (\(count) file)", symbol: "arrow.down", done: posts.allSatisfy { $0.saved(in: downloads.saved) }) { router.queued(downloads.begin(downloads.plan(posts), again: true)) }.padding(.horizontal, 16).padding(.bottom, 8)
            }
        }
        .task(id: router.logins) {
            for link in links { if case .posts? = found[link] { continue }; if case .page? = found[link] { continue }; if case .known? = found[link] { continue }; found[link] = nil; await look(link) }
        }
    }

    private var all: [MediaPost] { links.flatMap { link -> [MediaPost] in if case .posts(let posts)? = found[link] { posts } else { [] } } }

    private func look(_ link: String) async {
        var platform: Platform?, name: String?
        do {
            let media = Hub.shared.media, target = try await media.resolve(link)
            switch target {
            case .profile(let p, let name): withAnimation { found[link] = .page(p, name) }; return
            case .handle: throw AppError(.BAD_LINK)
            case .post(let p, let id, let user, _):
                (platform, name) = (p, user)
                // Nobody has to be asked about what is on the iPhone.
                let rows = again.contains(link) ? [] : downloads.known(p, id)
                if !rows.isEmpty { withAnimation(.easeOut(duration: 0.25)) { found[link] = .known(rows) }; return }
            case .story(let p, let user, _): (platform, name) = (p, p == .FACEBOOK ? nil : user)
            case .shortLink(let p, _): platform = p
            case .highlight: platform = .INSTAGRAM
            }
            let posts = try await media.extract(target)
            withAnimation(.easeOut(duration: 0.25)) { found[link] = .posts(posts) }
            if settings.now.autoDownloadOnShare { router.queued(downloads.begin(downloads.plan(posts))) }
        } catch { if let error = AppError.of(error) { withAnimation { found[link] = .problem(error, platform, name) } } }
    }
}

private struct Waiting: View {
    let link: String
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Circle().fill(Paint.quiet).frame(width: 36, height: 36)
                Text(String(link.dropPrefix("https://").dropPrefix("www."))).font(.footnote).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
                Spacer(minLength: 0)
                ProgressView()
            }
            .padding(.horizontal, 4)
            RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Paint.quiet).frame(height: 360).pulse()
            Capsule().fill(Paint.quiet).frame(height: 52).pulse()
        }
        .padding(.horizontal, 16).accessibilityElement().accessibilityLabel("Đang mở link")
    }
}

/// A post with its files and the button for them.
struct PostCard: View {
    let post: MediaPost
    /// Those to swipe through from here.
    let all: [MediaPost]
    /// Tells the pictures of this list from the same ones elsewhere.
    let scope: String
    /// In the feed two taps download, and the video in the middle of the screen plays without sound.
    var feed = false
    var plays = false
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @Environment(Settings.self) private var settings
    @Environment(\.accent) private var accent
    /// The files that are to be downloaded, once somebody chooses.
    @State private var picked: Set<String>?
    @State private var drops = 0
    @State private var wide = false
    @Environment(\.space) private var space
    @Environment(\.room) private var room
    private func show(_ item: MediaItem) { let scope = scope; router.viewer = .init(posts: all, start: post.id, item: item.index) { _, item in "\(scope) \(item.key)" } }

    private var chosen: [MediaItem] { post.items.filter { picked?.contains($0.key) != false } }
    private func save() {
        var part = post
        part.items = chosen
        if picked != nil, chosen.count < post.items.count { part.audio = nil }
        router.queued(downloads.begin(downloads.plan([part]), again: true), waiting: downloads.going(chosen) != nil)
        withAnimation { picked = nil }
    }

    var body: some View {
        // The pictures on one half of an open iPhone Duo, and what can be done with them on the other.
        if room.wide {
            HStack(spacing: 0) { pictures.frame(width: room.left(0.5)); VStack(alignment: .leading, spacing: 16) { author; words; actions }.frame(maxWidth: .infinity, alignment: .leading) }
        } else { VStack(alignment: .leading, spacing: 12) { author; pictures; words; actions } }
    }

    private var author: some View {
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
    }
    @ViewBuilder private var words: some View {
        if !post.caption.isEmpty { Text(post.caption).font(.subheadline).lineLimit(wide ? nil : room.wide ? 8 : 3).contentShape(.rect).onTapGesture { withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { wide.toggle() } }.accessibilityAddTraits(.isButton).accessibilityHint(wide ? "Thu gọn" : "Xem cả caption").padding(.horizontal, 20) }
    }
    @ViewBuilder private var actions: some View {
        let done = picked == nil && post.saved(in: downloads.saved), video = post.items.contains { $0.type == .VIDEO }, count = picked?.count ?? post.fileCount
        let bytes = chosen.reduce(0) { $0 + $1.bytes($1.pick(settings.now.quality, watermark: settings.now.watermark)) * $1.files }
        HStack(spacing: 10) {
            SaveButton(items: chosen, title: count == 0 ? "Chưa chọn file nào" : count > 1 || picked != nil ? "Tải \(count) file" : video ? "Tải video" : "Tải ảnh", symbol: "arrow.down", done: done) { save() }
                .disabled(count == 0).opacity(count == 0 ? 0.5 : 1).accessibilityHint(done ? "" : "Khoảng \(Say.size(bytes))")
            if post.items.count == 1, video, let item = post.items.first {
                Button { router.queued(downloads.enqueue([DownloadTask(item, item.variants.first { $0.audioURL == nil } ?? item.variants.first, extractAudio: true)])) } label: {
                    Image(systemName: "waveform").font(.headline).frame(width: 52, height: 52).background(Paint.quiet, in: .circle)
                }
                .buttonStyle(Press()).accessibilityLabel("Chỉ tải âm thanh")
            }
            Menu {
                if post.items.count > 1 { Button(picked == nil ? "Chọn từng file" : "Chọn tất cả", systemImage: "checkmark.circle") { withAnimation { picked = picked == nil ? [] : nil } } }
                PostMenu(post: post, item: post.items.count == 1 ? post.items.first : nil)
            } label: { Image(systemName: "ellipsis").font(.headline).foregroundStyle(Color.primary).frame(width: 52, height: 52).background(Paint.quiet, in: .circle) }.accessibilityLabel("Thêm")
        }
        .padding(.horizontal, 16)
        if !done, bytes > 0, !feed { Text("Khoảng \(Say.size(bytes))" + (picked != nil ? ", bấm vào ảnh để chọn" : "")).font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 22).accessibilityHidden(true) }
    }

    @ViewBuilder private var pictures: some View {
        if post.items.count == 1, let item = post.items.first {
            tile(item, side: 1100).aspectRatio(ratio(item), contentMode: .fit).frame(maxHeight: tallest).clipShape(.rect(cornerRadius: 20, style: .continuous)).frame(maxWidth: .infinity).padding(.horizontal, 16)
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 8) { ForEach(post.items) { item in tile(item, side: 800).frame(width: 220, height: 290).clipShape(.rect(cornerRadius: 16, style: .continuous)).scrollTransition(.interactive, axis: .horizontal) { $0.scaleEffect(1 - abs($1.value) * 0.06) } } }.scrollTargetLayout().padding(.horizontal, 16)
            }
            .scrollTargetBehavior(.viewAligned).frame(height: 290)
        }
    }

    /// The button below it should be seen without scrolling, also on the short display of an iPhone Duo.
    private var tallest: CGFloat { room.wide ? room.height - 40 : min(480, max(280, room.height - 200)) }

    private func ratio(_ item: MediaItem) -> CGFloat {
        guard let size = item.variants.first, size.width > 0, size.height > 0 else { return item.type == .VIDEO ? 9 / 16 : 4 / 5 }
        return min(1.9, max(0.56, CGFloat(size.width) / CGFloat(size.height)))
    }

    @ViewBuilder private func tile(_ item: MediaItem, side: CGFloat) -> some View {
        let film = plays && item.id == post.items.first?.id ? item.variants.last { $0.audioURL == nil }.flatMap { URL(string: $0.url) } : nil, on = picked?.contains(item.key)
        let face = Remote(address: item.poster ?? item.thumbnail ?? item.variants.last?.url, side: side)
            .overlay { if item.type == .VIDEO { if let film { Clip(url: film, muted: true).transition(.opacity) } else { PlayMark() } } }
            .overlay(alignment: .bottomTrailing) { if item.seconds > 0, film == nil { Length(seconds: item.seconds).padding(10) } }
            .overlay { if on == true { Rectangle().fill(accent.field.base.opacity(0.35)) } }
            .overlay(alignment: .topLeading) { if let on { PickMark(on: on).padding(4) } }
            .overlay { if feed { Drop(count: drops) } }
        let label = item.type == .VIDEO ? "Xem video" : "Xem ảnh"
        if feed, picked == nil {
            face.contentShape(.rect).onTapGesture(count: 2) { drops += 1; save() }.onTapGesture { show(item) }.zoomSource("\(scope) \(item.key)", space)
                .accessibilityElement().accessibilityLabel(label).accessibilityAddTraits(.isButton).accessibilityAction(named: "Tải xuống") { save() }.sensoryFeedback(.impact, trigger: drops)
        } else {
            Button {
                if picked == nil { show(item) } else if picked?.remove(item.key) == nil { picked?.insert(item.key) }
            } label: { face }.buttonStyle(Press()).zoomSource("\(scope) \(item.key)", space).accessibilityLabel(on == nil ? label : "Chọn file \(item.index + 1)").accessibilityAddTraits(on == true ? .isSelected : [])
        }
    }

    /// An arrow falls into the picture when it is downloaded with two taps.
    private struct Drop: View {
        let count: Int
        private struct Now { var y = -90.0; var size = 0.6; var seen = 0.0 }
        var body: some View {
            Image(systemName: "arrow.down.circle.fill").font(.system(size: 88, weight: .bold)).symbolRenderingMode(.palette).foregroundStyle(.white, .black.opacity(0.35))
                .keyframeAnimator(initialValue: Now(), trigger: count) { arrow, now in arrow.offset(y: now.y).scaleEffect(now.size).opacity(now.seen) } keyframes: { _ in
                    KeyframeTrack(\.y) { SpringKeyframe(0, duration: 0.4, spring: .bouncy); LinearKeyframe(0, duration: 0.3); CubicKeyframe(50, duration: 0.25) }
                    KeyframeTrack(\.size) { SpringKeyframe(1, duration: 0.4, spring: .bouncy); LinearKeyframe(1, duration: 0.3); CubicKeyframe(0.7, duration: 0.25) }
                    KeyframeTrack(\.seen) { LinearKeyframe(1, duration: 0.08); LinearKeyframe(1, duration: 0.62); LinearKeyframe(0, duration: 0.25) }
                }
                .allowsHitTesting(false).accessibilityHidden(true)
        }
    }
}

/// What else can be done with a post, or with one file of it.
struct PostMenu: View {
    let post: MediaPost
    let item: MediaItem?
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    var body: some View {
        if let item, item.variants.count > 1 {
            Menu("Chọn kích cỡ", systemImage: "rectangle.compress.vertical") {
                ForEach(item.variants, id: \.url) { size in
                    Button("\(size.name ?? "Mặc định")\(size.size > 0 ? ", " + Say.size(size.size) : "")") { router.queued(downloads.enqueue([DownloadTask(item, size)])) }
                }
            }
        }
        let films = (item.map { [$0] } ?? post.items).filter { $0.type == .VIDEO && !$0.variants.isEmpty }
        if !films.isEmpty { Button(films.count == 1 ? "Chỉ tải âm thanh" : "Tải âm thanh của \(films.count) video", systemImage: "waveform") { router.queued(downloads.enqueue(films.map { DownloadTask($0, $0.variants.first { $0.audioURL == nil } ?? $0.variants.first, extractAudio: true) })) } }
        if let audio = post.audio { Button("Tải nhạc của bài", systemImage: "music.note") { router.queued(downloads.enqueue([DownloadTask(audio, audio.variants.first)])) } }
        if !post.caption.isEmpty { Button("Chép caption", systemImage: "text.quote") { UIPasteboard.general.string = post.caption; router.say("Đã chép caption") } }
        let tags = hashtags(post.caption)
        if !tags.isEmpty { Button("Chép \(tags.count) hashtag", systemImage: "number") { UIPasteboard.general.string = tags.joined(separator: " "); router.say("Đã chép hashtag") } }
        Button("Chép link", systemImage: "link") { UIPasteboard.general.string = post.sourceURL; router.say("Đã chép link") }
        if let url = URL(string: post.sourceURL) { Link(destination: url) { Label("Mở trong \(post.platform.label)", systemImage: "arrow.up.forward.app") } }
    }
}

/// A post whose files are on the iPhone already.
private struct KnownCard: View {
    let rows: [DownloadTask]
    let again: () -> Void
    @Environment(Gallery.self) private var gallery
    @Environment(Router.self) private var router
    @State private var assets: [DownloadTask] = []
    @State private var open: DownloadTask?
    @State private var sharing: Shared?
    @State private var busy = false
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 2) { Text("Bài này đã lưu rồi").font(.title2.weight(.heavy)); Text("\(rows.count) file của @\(rows[0].username)").foregroundStyle(.secondary) }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) { ForEach(assets) { row in Button { open = row } label: { Saved(asset: row.assetId.flatMap { gallery.assets[$0] }, side: 700).frame(width: 170, height: 226).clipShape(.rect(cornerRadius: 18, style: .continuous)) }.buttonStyle(Press()).accessibilityLabel("Xem \(row.type.label.lowercased())") } }
            }
            HStack(spacing: 10) {
                BigButton(title: "Chia sẻ", symbol: "square.and.arrow.up", busy: busy) { Task { busy = true; let urls = await Library.files(rows, gallery); busy = false; if !urls.isEmpty { sharing = Shared(urls: urls) } } }
                Button("Tải lại", action: again).font(.headline).padding(.horizontal, 22).frame(minHeight: 52).background(Paint.quiet, in: .capsule).buttonStyle(Press())
            }
        }
        .padding(.horizontal, 20).padding(.top, 8)
        .task { await gallery.look(for: Hub.shared.downloads.history.compactMap(\.assetId) + rows.compactMap(\.assetId)); assets = Library.here(rows, gallery).filter { $0.type != .AUDIO } }
        .fullScreenCover(item: $open) { AssetPager(rows: assets, start: $0.id).measured() }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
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
            else { GridWaiting() }
        }
        .navigationTitle(highlight.title.isEmpty ? "Highlight" : highlight.title).navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            if let posts, !posts.isEmpty { SaveButton(items: posts.flatMap(\.items), title: "Tải \(posts.count) file", symbol: "arrow.down", done: posts.allSatisfy { $0.saved(in: downloads.saved) }) { router.queued(downloads.begin(downloads.plan(posts), again: true)) }.padding(.horizontal, 16).padding(.bottom, 8) }
        }
        .task(id: router.logins) { if posts == nil { await load() } }
    }
    private func load() async {
        error = nil
        guard let target = LinkParser.parse(platform.highlightURL(highlight.id)) else { return }
        do { posts = try await Hub.shared.media.extract(target) } catch { self.error = AppError.of(error) }
    }
}

/// Where the pictures will be.
struct GridWaiting: View {
    @Environment(\.room) private var room
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: room.cells), spacing: 2) { ForEach(0..<room.cells * 3, id: \.self) { _ in Rectangle().fill(Paint.quiet).aspectRatio(3 / 4, contentMode: .fit) } }.pulse().accessibilityElement().accessibilityLabel("Đang tải")
    }
}

/// Whether a post is saved, or how far it has come. A view of its own, so that the grid is not drawn again with every step.
private struct SavedMark: View {
    let post: MediaPost
    @Environment(Downloads.self) private var downloads
    var body: some View {
        let share = downloads.going(post.items), done = post.saved(in: downloads.saved)
        ZStack {
            if let share {
                ZStack { Circle().stroke(.white.opacity(0.35), lineWidth: 3); Circle().trim(from: 0, to: max(0.04, share)).stroke(.white, style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90)) }
                    .frame(width: 17, height: 17).padding(4).background(.black.opacity(0.55), in: .circle).accessibilityLabel("Đang tải").transition(.scale)
            } else if done { Image(systemName: "checkmark.circle.fill").symbolRenderingMode(.palette).foregroundStyle(.white, Paint.good).accessibilityLabel("Đã tải").transition(.scale) }
        }
        .padding(6).animation(.spring(response: 0.35, dampingFraction: 0.6), value: done).animation(.easeOut(duration: 0.25), value: share)
    }
}

/// Posts as pictures, three in a row or more where there is room.
struct Grid3: View {
    let posts: [MediaPost]
    var story = false
    var fresh: Set<String> = []
    var selecting = false
    var selected: Binding<Set<String>> = .constant([])
    /// Shows how often each post was watched or liked.
    var counted = false
    var onHold: (MediaPost) -> Void = { _ in }
    var onEnd: () -> Void = {}
    @State private var scope = UUID().uuidString
    @Environment(\.space) private var space
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @Environment(\.accent) private var accent
    @Environment(\.room) private var room

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: room.cells), spacing: 2) {
            ForEach(posts) { post in
                let on = selected.wrappedValue.contains(post.id)
                Button { selecting ? toggle(post) : show(post) } label: { cell(post, on) }
                    .buttonStyle(Press()).zoomSource("\(scope) \(post.id)", space)
                    .contextMenu {
                        if !selecting {
                            Button("Tải xuống", systemImage: "arrow.down") { router.queued(downloads.begin(downloads.plan([post]), again: true)) }
                            Button("Chọn", systemImage: "checkmark.circle") { onHold(post) }
                            Button("Chép link", systemImage: "link") { UIPasteboard.general.string = post.sourceURL; router.say("Đã chép link") }
                        }
                    } preview: { Remote(address: post.items.first?.poster ?? post.thumbnail, side: 1100).frame(width: 300, height: 400) }
                    .accessibilityLabel("\(post.items.first?.type == .VIDEO ? "Video" : "Ảnh")\(post.caption.isEmpty ? "" : ", " + post.caption.prefix(80))").accessibilityAddTraits(on ? .isSelected : [])
                    .onAppear { if post.id == posts.last?.id { onEnd() } }
            }
        }
        .stroke(posts.map(\.id), columns: room.cells, ratio: 3 / 4, on: selecting, picked: selected)
    }
    private func show(_ post: MediaPost) { let scope = scope; router.viewer = .init(posts: posts, start: post.id, story: story) { post, _ in "\(scope) \(post.id)" } }
    private func toggle(_ post: MediaPost) { if selected.wrappedValue.remove(post.id) == nil { selected.wrappedValue.insert(post.id) } }

    private func cell(_ post: MediaPost, _ on: Bool) -> some View {
        let first = post.items.first
        return Remote(address: post.thumbnail, side: 480).aspectRatio(3 / 4, contentMode: .fit)
            .overlay(alignment: .topTrailing) {
                HStack(spacing: 4) {
                    if post.fileCount > 1 { Image(systemName: "square.on.square.fill") } else if first?.type == .VIDEO { Image(systemName: "play.fill") }
                }
                .font(.footnote).foregroundStyle(.white).shadow(radius: 3).padding(8)
            }
            .overlay(alignment: .bottomLeading) { if counted, post.popularity > 0 { Label(Say.short(post.popularity), systemImage: first?.type == .VIDEO ? "play.fill" : "heart.fill").font(.caption2.weight(.bold)).foregroundStyle(.white).padding(.horizontal, 7).padding(.vertical, 3).background(.black.opacity(0.6), in: .capsule).padding(6) } else if fresh.contains(post.id) { Text("Mới").font(.caption2.weight(.bold)).foregroundStyle(Paint.onNews).padding(.horizontal, 7).padding(.vertical, 3).background(Paint.news, in: .capsule).padding(6) } }
            .overlay(alignment: .bottomTrailing) { if let seconds = first?.seconds, seconds > 0 { Length(seconds: seconds).padding(6) } }
            .overlay { if on { Rectangle().fill(accent.field.base.opacity(0.35)) } }
            .overlay(alignment: .topLeading) {
                if selecting { PickMark(on: on) } else { SavedMark(post: post) }
            }
    }
}
