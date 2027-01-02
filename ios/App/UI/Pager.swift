import AVFoundation
import SwiftUI

/// Posts in full, one file per page. Stories go on by themselves.
struct PostPager: View {
    let shown: Router.Shown
    var space: Namespace.ID?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @State private var posts: [MediaPost] = []
    @State private var at: String?
    @State private var problems: [String: AppError] = [:]
    @State private var pull: CGFloat = 0
    @State private var bare = false
    @State private var paused = false
    @State private var muted = false
    /// How far the current story is, 0 to 1.
    @State private var told = 0.0
    /// A finger rests on the story.
    @State private var held = false
    /// Whose stories come next, and whether they are on their way. `hasty`: somebody waits for them.
    @State private var after: [Person] = []
    @State private var fetching = false
    @State private var hasty = false
    /// A picture is enlarged.
    @State private var near = false
    /// The finger is on the bar of the video, and where that wants to go.
    @State private var scrubbing = false
    @State private var jump: Clip.Jump?
    /// The whole caption is shown.
    @State private var wide = false

    @Environment(\.room) private var room
    /// Of one page.
    @State private var span: CGFloat = 390

    /// From 1 down to `1 - most` as the page is pulled away.
    private func fade(_ distance: Double, _ most: Double) -> Double { 1.0 - min(most, max(0, Double(pull)) / distance) }

    private struct Frame: Identifiable { var post: MediaPost; var item: MediaItem; var id: String { "\(post.platform.rawValue) \(post.id) \(max(0, item.index))" } }
    private var frames: [Frame] { posts.flatMap { post in post.items.map { Frame(post: post, item: $0) } } }

    /// Has to be known before the first page is there, as the way in begins with it.
    private func origin(_ frame: Frame?) -> String? {
        let post = frame?.post ?? shown.posts.first { $0.id == shown.start }
        guard let post, let item = frame?.item ?? post.items.first(where: { $0.index == shown.item }) ?? post.items.first else { return nil }
        return shown.from?(post, item)
    }

    var body: some View {
        let frames = frames, current = frames.first { $0.id == at } ?? frames.first
        ZStack {
            Color.black.opacity(fade(500, 0.6)).ignoresSafeArea()
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 0) {
                    ForEach(Array(frames.enumerated()), id: \.element.id) { i, frame in
                        // One person's stories turn over to the next one's like the sides of a cube.
                        let begins = i > 0 && frames[i - 1].post.username != frame.post.username, ends = i + 1 < frames.count && frames[i + 1].post.username != frame.post.username
                        let turns = shown.story && !still
                        page(frame, front: frame.id == current?.id).containerRelativeFrame([.horizontal, .vertical])
                            .scrollTransition(.interactive, axis: .horizontal) { page, phase in
                                page.rotation3DEffect(.degrees(turns && (phase.value > 0 ? begins : ends) ? phase.value * 70 : 0), axis: (x: 0, y: 1, z: 0), anchor: phase.value > 0 ? .leading : .trailing, perspective: 0.5)
                            }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging).scrollPosition(id: $at).onGeometryChange(for: CGFloat.self) { $0.size.width } action: { span = $0 }.clipped().padding(room.beside).ignoresSafeArea()
            .offset(y: pull).scaleEffect(fade(2500, 0.15))
            if !bare, !held, let current {
                ZStack { VStack(spacing: 0) { top(current, frames); Spacer(); bottom(current) }; if room.column != nil { ColumnKeys { keys(current); Spacer() }.foregroundStyle(.white) } }
                    .opacity(pull < 0 ? 0 : fade(120, 1)).animation(.easeOut(duration: 0.15), value: pull < 0)
            }
            if let current { UpHint(pull: pull, symbol: "arrow.down", words: current.item.type == .VIDEO ? "tải video" : "tải ảnh") }
        }
        .modifier(PullAway(pull: $pull, near: near || wide, up: { if let item = current?.item { save([item]) } }) { dismiss() })
        .preferredColorScheme(.dark).statusBarHidden(bare).presentationBackground(.clear).interactiveDismissDisabled()
        .modifier(ZoomTo(id: origin(current), space: space))
        .onAppear {
            guard posts.isEmpty else { return }
            (posts, after) = (shown.posts, shown.after)
            let mine = self.frames.filter { $0.post.id == shown.start }
            at = (mine.first { $0.item.index == shown.item } ?? mine.first)?.id
            try? AVAudioSession.sharedInstance().setCategory(.playback)
        }
        .onChange(of: at) { (told, paused, near, scrubbing, jump, wide) = (0, false, false, false, nil, false) }
        .onChange(of: at, initial: true) {
            guard shown.story, let frame = frames.first(where: { $0.id == at }) else { return }
            Watched.shared.mark(frame.post.username, frame.post.takenAt)
            if frame.post.username == posts.last?.username { fetchNext() }
        }
        .task(id: at) { await complete(at) }
        .task(id: "\(at ?? "") \(paused) \(held) \(pull != 0)") { await tell() }
        .animation(.easeOut(duration: 0.15), value: held)
        .sensoryFeedback(.selection, trigger: at)
    }

    /// Lists name a post without its files. They are asked for once somebody looks at it.
    private func complete(_ id: String?) async {
        guard let frame = frames.first(where: { $0.id == id }), frame.item.index < 0 || frame.item.variants.isEmpty, let target = LinkParser.parse(frame.post.sourceURL) else { return }
        guard (try? await Task.sleep(for: .seconds(0.35))) != nil else { return } // somebody swiping past does not want it
        problems[frame.post.id] = nil
        do {
            guard let full = try await Hub.shared.media.extract(target).first(where: { $0.id == frame.post.id }) else { throw AppError(.DELETED) }
            if let i = posts.firstIndex(where: { $0.id == full.id }) { posts[i] = full }
        } catch { if let error = AppError.of(error) { problems[frame.post.id] = error } }
    }

    /// Instagram often sends the neighbours along, so this mostly costs no request.
    private func fetchNext() {
        guard !fetching, let person = after.first else { return }
        fetching = true
        Task {
            var found: [MediaPost] = []
            do { found = try await Hub.shared.media.instagram.stories(person.username); after.removeFirst() } catch {
                // Whoever was told to stop does not go on with somebody else.
                if let error = AppError.of(error), error.kind == .DELETED { after.removeFirst() } else { after = [] }
            }
            fetching = false
            posts += found.filter { new in !posts.contains { $0.id == new.id } }
            if found.isEmpty { return after.isEmpty ? (hasty ? dismiss() : ()) : fetchNext() }
            _ = Hub.shared.pages.visitStories(.INSTAGRAM, person.username, found)
            if hasty { hasty = false; next(1) }
        }
    }

    /// Five seconds for a picture; a video tells its end itself.
    private func tell() async {
        guard shown.story, !paused, !held, pull == 0, let frame = frames.first(where: { $0.id == at }), frame.item.type == .IMAGE else { return }
        while told < 1 {
            guard (try? await Task.sleep(for: .milliseconds(50))) != nil else { return }
            told += 0.01
        }
        next(1)
    }

    private func next(_ step: Int) {
        guard let i = frames.firstIndex(where: { $0.id == at }) else { return }
        guard frames.indices.contains(i + step) else { if step > 0 { if fetching { hasty = true } else { dismiss() } }; return }
        withAnimation(still ? nil : .easeInOut(duration: 0.25)) { at = frames[i + step].id }
    }

    @ViewBuilder private func page(_ frame: Frame, front: Bool) -> some View {
        let item = frame.item, file = item.variants.first { $0.audioURL == nil && !$0.watermark } ?? item.variants.first
        ZStack {
            if item.type == .VIDEO, let file, let url = URL(string: file.url), front {
                Remote(address: item.poster ?? item.thumbnail, side: 1200, fit: true)
                Clip(url: url, paused: paused || held || pull != 0 || scrubbing, muted: muted, loops: !shown.story, jump: jump) { if !scrubbing { told = $0 } } onEnd: { if shown.story { next(1) } }
                if paused, !scrubbing, !shown.story { PlayMark().transition(.scale(scale: 1.4).combined(with: .opacity)) }
            } else if item.type == .VIDEO || item.variants.isEmpty {
                Remote(address: item.poster ?? item.thumbnail, side: 1200, fit: true)
                if front, item.variants.isEmpty, problems[frame.post.id] == nil { ProgressView().controlSize(.large).tint(.white).padding(20).background(.ultraThinMaterial, in: .circle) }
            } else {
                // The one for the grid is there already; the large one lies over it once it has come.
                Remote(address: item.thumbnail, side: 480, fit: true)
                // Stories are tapped through fast, which must not be taken for the two taps that enlarge.
                Zoom(onTap: hide, front: front, onNear: { if front { near = $0 } }) { Remote(address: big(item), side: 2600, fit: true) }.allowsHitTesting(!shown.story)
            }
            if let problem = problems[frame.post.id] { Problem(error: problem, platform: frame.post.platform) { Task { await complete(frame.id) } }.background(.ultraThinMaterial, in: .rect(cornerRadius: 28)).padding(24) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(.rect)
        .modifier(Maybe(on: item.type == .VIDEO && !shown.story, then: Skips { jump = .init(by: $0) }))
        .onTapGesture { place in
            guard !held else { return } // the lifted finger is no tap
            if shown.story { place.x < span * 0.3 ? next(-1) : place.x > span * 0.7 ? next(1) : (paused.toggle()) }
            else if item.type == .VIDEO { withAnimation(.spring(response: 0.25, dampingFraction: 0.7)) { paused.toggle() } }
        }
        // Has to stay outside of the tap: further in it keeps every touch to itself.
        .onHold { on in if shown.story { if on { held = true } else { Task { try? await Task.sleep(for: .seconds(0.12)); held = false } } } }
        .accessibilityLabel(item.type == .VIDEO ? "Video của \(frame.post.username)" : "Ảnh của \(frame.post.username)")
    }

    private func hide() { withAnimation(.easeOut(duration: 0.2)) { bare.toggle() } }

    /// Large enough for the screen; the original is only fetched to be saved.
    private func big(_ item: MediaItem) -> String? { (item.variants.last { $0.width >= 1080 } ?? item.variants.first)?.url }

    private func top(_ frame: Frame, _ frames: [Frame]) -> some View {
        VStack(spacing: 10) {
            if shown.story {
                HStack(spacing: 4) {
                    let mine = frames.filter { $0.post.username == frame.post.username }, index = mine.firstIndex { $0.id == frame.id } ?? 0
                    ForEach(Array(mine.enumerated()), id: \.element.id) { i, _ in
                        GeometryReader { area in
                            Capsule().fill(.white.opacity(0.3)).overlay(alignment: .leading) { Capsule().fill(.white).frame(width: area.size.width * (i < index ? 1 : i == index ? told : 0)) }
                        }
                        .frame(height: 3)
                    }
                }
                .accessibilityHidden(true)
            }
            HStack(spacing: 12) {
                if room.column == nil { close }
                Button { dismiss(); router.open(frame.post.platform, frame.post.username) } label: {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("@" + frame.post.username).font(.headline).lineLimit(1)
                        if frame.post.takenAt > 0 { Text(Say.ago(seconds: frame.post.takenAt)).font(.caption).opacity(0.8) }
                    }
                }
                Spacer()
                if room.column == nil { more(frame) }
            }
        }
        .foregroundStyle(.white).padding(.horizontal, 14).padding(.top, 6)
        .background { LinearGradient(colors: [.black.opacity(0.55), .clear], startPoint: .top, endPoint: .bottom).padding(.bottom, -40).ignoresSafeArea() }
    }

    private var close: some View { Button { dismiss() } label: { Image(systemName: "xmark").font(.headline).frame(width: 44, height: 44).glass(.circle) }.accessibilityLabel("Đóng") }
    @ViewBuilder private func keys(_ frame: Frame) -> some View { close; more(frame) }
    @ViewBuilder private func more(_ frame: Frame) -> some View {
        if frame.item.type == .VIDEO { Button { muted.toggle() } label: { Image(systemName: muted ? "speaker.slash.fill" : "speaker.wave.2.fill").frame(width: 44, height: 44).glass(.circle) }.accessibilityLabel(muted ? "Bật tiếng" : "Tắt tiếng") }
        Menu {
            PostMenu(post: frame.post, item: frame.item)
        } label: { Image(systemName: "ellipsis").font(.headline).frame(width: 44, height: 44).glass(.circle) }.accessibilityLabel("Thêm")
    }

    private func bottom(_ frame: Frame) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            if !frame.post.caption.isEmpty {
                Group {
                    if wide { ScrollView { Text(frame.post.caption).frame(maxWidth: .infinity, alignment: .leading) }.scrollBounceBehavior(.basedOnSize).frame(maxHeight: room.height * 0.3).fixedSize(horizontal: false, vertical: true) } else { Text(frame.post.caption).lineLimit(2) }
                }
                .font(.subheadline).foregroundStyle(.white).contentShape(.rect).onTapGesture { withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { wide.toggle() } }
                    .accessibilityAddTraits(.isButton).accessibilityHint(wide ? "Thu gọn" : "Xem cả caption")
            }
            if !shown.story, frame.post.items.count > 1 { Dots(count: frame.post.items.count, at: frame.post.items.firstIndex { $0.index == frame.item.index } ?? 0) }
            if frame.item.type == .VIDEO, !shown.story { Scrub(share: told) { place, done in (told, jump, scrubbing) = (place, .init(share: place), !done) } }
            HStack(spacing: 10) {
                SaveButton(items: [frame.item], title: frame.item.type == .VIDEO ? "Tải video" : "Tải ảnh", symbol: "arrow.down", done: downloads.saved.contains(frame.item.key)) { save([frame.item]) }
                if frame.post.fileCount > 1 { SaveButton(items: frame.post.items, title: "Cả bài (\(frame.post.fileCount))", symbol: "square.stack", done: frame.post.saved(in: downloads.saved)) { save(frame.post.items) } }
            }
            .id(frame.id) // another file is no change of this one
        }
        .padding(.horizontal, 16).padding(.bottom, 8)
        .background { LinearGradient(colors: [.clear, .black.opacity(0.65)], startPoint: .top, endPoint: .bottom).padding(.top, -50).ignoresSafeArea() }
    }

    private func save(_ items: [MediaItem]) {
        guard var post = posts.first(where: { $0.id == items.first?.postId }) else { return }
        post.items = items
        post.audio = nil
        router.queued(downloads.begin(downloads.plan([post]), again: true), waiting: downloads.going(items) != nil)
    }
}

/// A video without controls of its own.
struct Clip: UIViewRepresentable {
    let url: URL
    var paused = false
    var muted = false
    var loops = true
    var jump: Jump?
    var onTime: (Double) -> Void = { _ in }
    var onEnd: () -> Void = {}
    /// To a place in the video, 0 to 1, or some seconds on from where it is.
    struct Jump: Equatable { let id = UUID(); var share: Double?; var by = 0.0 }

    final class Stage: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        let player = AVPlayer()
        var jump: Jump?
        var url: URL?, clock: Any?, end: NSObjectProtocol?, loops = true
        var onTime: (Double) -> Void = { _ in }, onEnd: () -> Void = {}

        func show(_ url: URL) {
            guard url != self.url else { return }
            self.url = url
            (layer as? AVPlayerLayer)?.player = player
            (layer as? AVPlayerLayer)?.videoGravity = .resizeAspect
            var headers = ["User-Agent": Http.userAgent]
            headers["Referer"] = Http.referer(url)
            headers["Cookie"] = Hub.shared.jar.headerForFile(url)
            let item = AVPlayerItem(asset: url.isFileURL ? AVURLAsset(url: url) : AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": headers]))
            player.replaceCurrentItem(with: item)
            clock = clock ?? player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 10), queue: .main) { [weak self] time in
                guard let self, let length = player.currentItem?.duration.seconds, length.isFinite, length > 0 else { return }
                onTime(time.seconds / length)
            }
            if let end { NotificationCenter.default.removeObserver(end) }
            end = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
                guard let self else { return }
                if loops { player.seek(to: .zero); player.play() }
                onEnd()
            }
        }
        func leap(_ jump: Jump) {
            guard let length = player.currentItem?.duration.seconds, length.isFinite, length > 0 else { return }
            let to = jump.share.map { $0 * length } ?? player.currentTime().seconds + jump.by, near = CMTime(value: 1, timescale: 10)
            player.seek(to: CMTime(seconds: min(length - 0.1, max(0, to)), preferredTimescale: 600), toleranceBefore: near, toleranceAfter: near)
        }
        func stop() {
            player.pause()
            if let clock { player.removeTimeObserver(clock) }
            if let end { NotificationCenter.default.removeObserver(end) }
            (clock, end) = (nil, nil)
            player.replaceCurrentItem(with: nil)
        }
    }

    func makeUIView(context: Context) -> Stage { let stage = Stage(); stage.isUserInteractionEnabled = false; return stage }
    func updateUIView(_ stage: Stage, context: Context) {
        (stage.loops, stage.onTime, stage.onEnd) = (loops, onTime, onEnd)
        stage.show(url)
        stage.player.isMuted = muted
        if let jump, jump != stage.jump { stage.jump = jump; stage.leap(jump) }
        if paused { stage.player.pause() } else if stage.player.timeControlStatus == .paused { stage.player.play() }
    }
    static func dismantleUIView(_ stage: Stage, coordinator: ()) { stage.stop() }
}

/// Lets two fingers or a double tap look closer. It keeps touches from the views around it, so it tells about a single tap itself.
struct Zoom<Content: View>: UIViewRepresentable {
    let onTap: () -> Void
    /// Whether this is the page that is looked at. The others are not left enlarged.
    var front = true
    /// Told when the picture becomes larger than the screen, and when it no longer is.
    var onNear: (Bool) -> Void = { _ in }
    @ViewBuilder let content: Content

    final class Holder: NSObject, UIScrollViewDelegate {
        let host: UIHostingController<Content>
        var onTap: () -> Void
        var onNear: (Bool) -> Void = { _ in }
        private var near = false
        init(_ content: Content, _ onTap: @escaping () -> Void) { (host, self.onTap) = (UIHostingController(rootView: content), onTap) }
        @objc func once() { onTap() }
        func viewForZooming(in view: UIScrollView) -> UIView? { host.view }
        @objc func twice(_ tap: UITapGestureRecognizer) {
            guard let view = tap.view as? UIScrollView else { return }
            if view.zoomScale > 1 { return view.setZoomScale(1, animated: true) }
            let place = tap.location(in: host.view), size = CGSize(width: view.bounds.width / 2.5, height: view.bounds.height / 2.5)
            view.zoom(to: CGRect(x: place.x - size.width / 2, y: place.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
        /// While nothing is enlarged, drags belong to the pages around this.
        func scrollViewDidZoom(_ view: UIScrollView) {
            view.isScrollEnabled = view.zoomScale > 1.01
            guard near != view.isScrollEnabled else { return }
            near = view.isScrollEnabled
            Task { @MainActor [onNear, near] in onNear(near) } // it may have come from drawing the page
        }
    }

    func makeCoordinator() -> Holder { Holder(content, onTap) }
    func makeUIView(context: Context) -> UIScrollView {
        let view = UIScrollView(), inner = context.coordinator.host.view!
        view.delegate = context.coordinator
        view.maximumZoomScale = 5
        view.isScrollEnabled = false
        view.showsVerticalScrollIndicator = false
        view.showsHorizontalScrollIndicator = false
        view.contentInsetAdjustmentBehavior = .never
        view.backgroundColor = .clear
        inner.backgroundColor = .clear
        inner.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        inner.frame = view.bounds
        view.addSubview(inner)
        let twice = UITapGestureRecognizer(target: context.coordinator, action: #selector(Holder.twice))
        twice.numberOfTapsRequired = 2
        view.addGestureRecognizer(twice)
        let once = UITapGestureRecognizer(target: context.coordinator, action: #selector(Holder.once))
        once.require(toFail: twice)
        view.addGestureRecognizer(once)
        return view
    }
    func updateUIView(_ view: UIScrollView, context: Context) {
        (context.coordinator.host.rootView, context.coordinator.onTap, context.coordinator.onNear) = (content, onTap, onNear)
        if !front, view.zoomScale != 1 { view.setZoomScale(1, animated: false) }
    }
}
