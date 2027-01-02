import AVFoundation
import Photos
import SwiftUI

/// Saved files one post after the other, the way they were on the platform.
struct FeedView: View {
    struct Post: Identifiable { var id: String; var files: [DownloadTask]; var sound: DownloadTask? }
    /// The files of a post lie side by side in their order, and its music plays along.
    static func posts(_ rows: [DownloadTask]) -> [Post] {
        rows.grouped(\.post).compactMap { id, all in
            let files = all.filter { $0.type != .AUDIO }.stable { $0.itemIndex < $1.itemIndex }
            return files.isEmpty ? nil : Post(id: id, files: files, sound: files.allSatisfy { $0.type == .IMAGE } ? all.first { $0.type == .AUDIO } : nil)
        }
    }

    let rows: [DownloadTask]
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Gallery.self) private var gallery
    @Environment(Downloads.self) private var downloads
    @Environment(Settings.self) private var settings
    @Environment(Router.self) private var router
    @State private var posts: [Post] = []
    @State private var at: String?
    @State private var bare = false
    @State private var sharing: Shared?
    @State private var telling: DownloadTask?
    @State private var playing = Playing()
    @State private var music = Playing()
    @State private var pull: CGFloat = 0
    @Environment(\.room) private var room

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            LazyVStack(spacing: 0) {
                ForEach(posts) { post in
                    FeedPage(post: post, front: post.id == at && sharing == nil && telling == nil, bare: bare, auto: settings.now.feedAuto, playing: playing, music: music, onNext: next) { action, row in
                        switch action {
                        case .share: share(row)
                        case .repost: Repost.copy(row); router.say("Đã chép caption, dán vào ô nội dung", "doc.on.clipboard.fill"); share(row)
                        case .info: telling = row
                        case .page: dismiss(); router.open(row.platform, row.username)
                        case .delete: Task { if await Library.delete([row], gallery, downloads) { drop(row) } }
                        case .show: withAnimation { bare = false }
                        }
                    }
                    .containerRelativeFrame([.horizontal, .vertical])
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging).scrollPosition(id: $at).ignoresSafeArea().background(Color.black.ignoresSafeArea())
        // In the column when there is room above the buttons of the post.
        .overlay { if !bare { if room.free >= 372 { ColumnKeys { close; options; Spacer() }.foregroundStyle(.white) } else { HStack { close; Spacer(); options }.foregroundStyle(.white).padding(.horizontal, 14).padding(.top, 6).frame(maxHeight: .infinity, alignment: .top) } } }
        .scaleEffect(1 - min(0.15, pull / 1200))
        // Above the first post there is nothing more, so pulling it down leaves.
        .modifier(PullAway(pull: $pull, on: at == posts.first?.id) { dismiss() })
        .preferredColorScheme(.dark).statusBarHidden().presentationBackground(.clear).notes(below: 56)
        .onAppear {
            guard posts.isEmpty else { return }
            posts = Self.posts(rows)
            at = posts.first?.id
            try? AVAudioSession.sharedInstance().setCategory(.playback)
            UIApplication.shared.isIdleTimerDisabled = settings.now.feedAuto
        }
        .onDisappear { playing.stop(); music.stop(); UIApplication.shared.isIdleTimerDisabled = false }
        .onChange(of: settings.now.feedAuto) { _, on in UIApplication.shared.isIdleTimerDisabled = on }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .sheet(item: $telling) { row in InfoSheet(row: row, asset: row.assetId.flatMap { gallery.assets[$0] }) }
        .sensoryFeedback(.selection, trigger: at)
    }

    private var close: some View { Button { dismiss() } label: { Image(systemName: "xmark").font(.headline).frame(width: 46, height: 46).glass(.circle) }.accessibilityLabel("Đóng") }
    private var options: some View {
        Menu {
            Toggle("Tự chuyển bài", systemImage: "forward.end.fill", isOn: Bindable(settings).now.feedAuto)
            Button("Trộn ngẫu nhiên", systemImage: "shuffle") { posts.shuffle(); at = posts.first?.id }
            Button("Ẩn các nút", systemImage: "eye.slash") { withAnimation { bare = true } }
        } label: { Image(systemName: "slider.horizontal.3").font(.headline).frame(width: 46, height: 46).glass(.circle) }.accessibilityLabel("Tuỳ chọn")
    }

    private func next() {
        guard let i = posts.firstIndex(where: { $0.id == at }), posts.indices.contains(i + 1) else { return }
        withAnimation(still ? nil : .easeInOut(duration: 0.4)) { at = posts[i + 1].id }
    }
    private func share(_ row: DownloadTask) {
        Task { if let url = await Library.file(row, gallery) { playing.pause(); music.pause(); sharing = .init(urls: [url]) } else { router.say("Không đọc được file", "exclamationmark.triangle.fill", bad: true) } }
    }
    private func drop(_ row: DownloadTask) {
        guard let i = posts.firstIndex(where: { $0.files.contains { $0.id == row.id } }) else { return }
        posts[i].files.removeAll { $0.id == row.id }
        guard posts[i].files.isEmpty else { return }
        posts.remove(at: i)
        if posts.isEmpty { dismiss() } else { at = posts[min(i, posts.count - 1)].id }
    }
}

private struct FeedPage: View {
    enum Action { case share, repost, info, page, delete, show }
    let post: FeedView.Post
    let front: Bool, bare: Bool, auto: Bool
    let playing: Playing, music: Playing
    let onNext: () -> Void
    let act: (Action, DownloadTask) -> Void
    @Environment(Gallery.self) private var gallery
    @State private var at: Int?
    @State private var paused = false
    @State private var held = false
    /// Goes up with every double tap.
    @State private var beats = 0
    @Environment(\.room) private var room

    private var row: DownloadTask { post.files.first { $0.id == at } ?? post.files[0] }
    private func asset(_ row: DownloadTask) -> PHAsset? { row.assetId.flatMap { gallery.assets[$0] } }

    var body: some View {
        let row = self.row, asset = self.asset(row)
        ZStack {
            // The colours of the picture shine around it.
            Saved(asset: asset, side: 120).blur(radius: 60, opaque: true).opacity(0.55).ignoresSafeArea()
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 0) {
                    ForEach(post.files) { file in
                        ZStack {
                            Saved(asset: self.asset(file), side: 1400, fit: true)
                            if front, file.id == row.id, file.type == .VIDEO { Screen(player: playing.player, floats: true) }
                        }
                        .containerRelativeFrame([.horizontal, .vertical])
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging).scrollPosition(id: $at).scrollDisabled(post.files.count == 1).clipped().padding(room.beside)
            Image(systemName: "heart.fill").font(.system(size: 110, weight: .bold)).foregroundStyle(Paint.heart).shadow(radius: 12)
                .keyframeAnimator(initialValue: Beat(), trigger: beats) { heart, now in heart.scaleEffect(now.size).opacity(now.seen) } keyframes: { _ in
                    KeyframeTrack(\.size) { SpringKeyframe(1.15, duration: 0.25, spring: .bouncy); SpringKeyframe(1, duration: 0.3); CubicKeyframe(1.3, duration: 0.25) }
                    KeyframeTrack(\.seen) { LinearKeyframe(1, duration: 0.05); LinearKeyframe(1, duration: 0.5); LinearKeyframe(0, duration: 0.25) }
                }
                .allowsHitTesting(false).accessibilityHidden(true)
            if paused { PlayMark().allowsHitTesting(false).transition(.scale(scale: 1.4).combined(with: .opacity)) }
            if held, playing.going { Label("2×", systemImage: "forward.fill").font(.subheadline.weight(.bold)).foregroundStyle(.white).padding(.horizontal, 16).padding(.vertical, 9).glass().frame(maxHeight: .infinity, alignment: .top).padding(.top, 74) }
            if !bare { chrome(row, asset).transition(.opacity) }
        }
        .contentShape(.rect)
        .onTapGesture(count: 2) { if let asset { beats += 1; Task { await gallery.like(asset, true) } } }
        .onTapGesture { if held { return }; if bare { act(.show, row) } else { withAnimation(.spring(response: 0.25, dampingFraction: 0.7)) { paused.toggle() } } }
        .onHold { on in playing.hurry(on); if on { held = true } else { Task { try? await Task.sleep(for: .seconds(0.15)); held = false } } }
        .task(id: "\(front) \(row.id)") { await begin(row) }
        .task(id: "\(front) \(row.id) \(paused) \(auto) \(held)") { await wait(row) }
        .onChange(of: paused) { _, now in for one in [playing, music] { now ? one.pause() : one.play() } }
        .onChange(of: front) { _, now in if !now { paused = false } }
        .sensoryFeedback(.impact, trigger: beats)
    }
    private struct Beat { var size = 0.4; var seen = 0.0 }

    private func begin(_ row: DownloadTask) async {
        guard front else { return }
        if row.type == .VIDEO, let asset = asset(row) {
            music.stop()
            await playing.load(asset)
            guard !Task.isCancelled else { return }
            playing.loops = !auto
            playing.onEnd = { if auto { advance() } }
            playing.play()
        } else {
            playing.stop()
            guard let file = post.sound?.file, row.id == post.files.first?.id || !music.going else { return }
            await music.load(file)
            if !Task.isCancelled { music.play() }
        }
    }

    /// A picture stays for a while. A video tells its end itself.
    private func wait(_ row: DownloadTask) async {
        playing.loops = !auto
        playing.onEnd = { if auto { advance() } }
        guard front, auto, !paused, !held, row.type == .IMAGE, (try? await Task.sleep(for: .seconds(3.5))) != nil else { return }
        advance()
    }
    private func advance() {
        guard let i = post.files.firstIndex(where: { $0.id == row.id }), post.files.indices.contains(i + 1) else { return onNext() }
        withAnimation { at = post.files[i + 1].id }
    }

    private func chrome(_ row: DownloadTask, _ asset: PHAsset?) -> some View {
        let column = room.column
        return VStack(alignment: .leading, spacing: 12) {
            Spacer()
            HStack(alignment: .bottom, spacing: 14) {
                if column == .leading { keys(row, asset) }
                VStack(alignment: .leading, spacing: 6) {
                    Button { act(.page, row) } label: { Label("@" + row.username, systemImage: row.platform.symbol).font(.headline).lineLimit(1) }
                    if !row.caption.isEmpty { Text(row.caption).font(.subheadline).lineLimit(3).opacity(0.95) }
                    if row.takenAt > 0 { Text(Say.day(Date(timeIntervalSince1970: TimeInterval(row.takenAt)))).font(.caption).opacity(0.75) }
                    if column != nil { place(row) }
                }
                .padding(column == .leading ? .leading : .trailing, column == nil ? 0 : 16)
                Spacer(minLength: 0)
                if column != .leading { keys(row, asset) }
            }
            if column == nil { place(row) }
        }
        // In the column the buttons stand where the bars would.
        .foregroundStyle(.white).padding(.leading, column == .leading ? 24 : 18).padding(.trailing, column == .trailing ? 24 : 18).safeAreaPadding(.bottom, 24)
        .background { LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .center, endPoint: .bottom).ignoresSafeArea().allowsHitTesting(false) }
    }
    /// Which file of the post it is, and how far the video is.
    @ViewBuilder private func place(_ row: DownloadTask) -> some View {
        if post.files.count > 1 { Dots(count: post.files.count, at: post.files.firstIndex { $0.id == row.id } ?? 0) }
        if row.type == .VIDEO { Scrub(share: playing.length > 0 ? playing.time / playing.length : 0) { place, done in playing.scrub(!done); playing.seek(place * playing.length) } }
    }
    private func keys(_ row: DownloadTask, _ asset: PHAsset?) -> some View {
        VStack(spacing: 14) {
            key(asset?.isFavorite == true ? "heart.fill" : "heart", "Yêu thích", asset?.isFavorite == true ? Paint.heart : .white) { if let asset { if !asset.isFavorite { beats += 1 }; Task { await gallery.like(asset, !asset.isFavorite) } } }
            key("arrow.2.squarepath", "Đăng lại") { act(.repost, row) }
            key("square.and.arrow.up", "Chia sẻ") { act(.share, row) }
            Menu {
                Button("Thông tin", systemImage: "info.circle") { act(.info, row) }
                Button("Mở trang", systemImage: "person.crop.circle") { act(.page, row) }
                Button("Xoá", systemImage: "trash", role: .destructive) { act(.delete, row) }
            } label: { Image(systemName: "ellipsis").font(.title2.weight(.semibold)).frame(width: 48, height: 48).contentShape(.rect) }.accessibilityLabel("Thêm")
        }
    }
    private func key(_ symbol: String, _ label: String, _ color: Color = .white, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.title2.weight(.semibold)).foregroundStyle(color).contentTransition(.symbolEffect(.replace)).frame(width: 48, height: 48).shadow(color: .black.opacity(0.4), radius: 4).contentShape(.rect) }.buttonStyle(Press()).accessibilityLabel(label)
    }
}
