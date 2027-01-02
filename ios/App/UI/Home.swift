import SwiftUI

struct HomeView: View {
    @Environment(Router.self) private var router
    @Environment(Settings.self) private var settings
    @Environment(Downloads.self) private var downloads
    @Environment(Pages.self) private var pages
    @Environment(Updates.self) private var updates
    @Environment(\.accent) private var accent
    @State private var text = ""
    @State private var asked: String?
    @State private var plan: Plan?
    @FocusState private var typing: Bool
    @State private var high = true
    @State private var open: Int?
    @State private var clip = false
    @AppStorage("clip") private var clipSeen = 0
    @AppStorage("news") private var news = ""
    @Environment(Gallery.self) private var gallery
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var still
    @Namespace private var space
    @Environment(\.room) private var room

    var body: some View {
        Group {
            if room.wide {
                Halves(field: accent.field) {
                    VStack(alignment: .leading, spacing: 24) { header; if !pages.all.isEmpty { pinned } }.padding(.bottom, 24)
                } right: { ScrollView { rest.padding(.top, 24) } }
            } else {
                ScrollView { VStack(alignment: .leading, spacing: 28) { header.background { FieldBackground(field: accent.field) }.tellsTop($high); rest } }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .coloredTop(high && !room.wide)
        .toolbar {
            // Under the clock there is room for it, and the block at the top becomes smaller.
            if room.column != nil { ToolbarItem(placement: .topBarTrailing) { Button("Thông báo", systemImage: "bell.fill") { router.push(.changes) }.badge(pages.unseen) } }
        }
        .onAppear { if news.isEmpty, downloads.tasks.isEmpty, pages.all.isEmpty { news = Updates.version } } // nothing is new to somebody new
        .task(id: downloads.history.count) { await gallery.look(for: downloads.history.compactMap(\.assetId)) }
        .task(id: phase) { if phase == .active { await feel() } }
        .fullScreenCover(item: Binding { open.map { Opened(id: $0) } } set: { open = $0?.id }) { AssetPager(rows: latest, start: $0.id, space: space).measured() }
        .confirmationDialog("@\(asked ?? "") ở đâu?", isPresented: Binding { asked != nil } set: { if !$0 { asked = nil } }, titleVisibility: .visible) {
            ForEach(Platform.allCases) { platform in Button(platform.label) { if let asked { router.push(.profile(platform, asked)) } } }
        }
        .sheet(item: $plan) { plan in PlanSheet(plan: plan) { pages.visitAll() } }
    }

    /// Everything below the block at the top, or beside it.
    private var rest: some View {
        VStack(alignment: .leading, spacing: 28) {
            if let newer = updates.newer { NewVersion(release: newer) } else if news != Updates.version { NewsCard { withAnimation(.spring(response: 0.4, dampingFraction: 0.85)) { news = Updates.version } } }
            resting
            if !downloads.active.isEmpty { queue }
            if !pages.all.isEmpty { if room.wide { fresh } else { pinned } }
            recent
            if !settings.now.searches.isEmpty { searches }
            if pages.all.isEmpty && settings.now.searches.isEmpty { hints }
        }
        .padding(.bottom, 32).animation(.spring(response: 0.4, dampingFraction: 0.85), value: [downloads.active.isEmpty, pages.all.isEmpty, settings.now.searches.isEmpty])
    }

    private struct Opened: Identifiable { var id: Int }
    private var latest: [DownloadTask] { Library.here(Array(downloads.history.lazy.filter { $0.type != .AUDIO }.prefix(14)), gallery) }

    /// Whether a link was copied. iOS tells that much without showing what it is, and without asking.
    private func feel() async {
        let board = UIPasteboard.general
        guard board.changeCount != clipSeen else { clip = false; return }
        let found = try? await board.detectedPatterns(for: [\.probableWebURL])
        withAnimation { clip = found?.isEmpty == false }
    }

    /// What was typed, as the app understands it.
    private var guess: (words: String, platform: Platform?)? {
        let all = LinkParser.findAll(text).compactMap(LinkParser.parse)
        guard let first = all.first else { return nil }
        return all.count > 1 ? ("\(all.count) link sẵn sàng", nil) : (first.words, first.platform)
    }

    @ViewBuilder private var resting: some View {
        ForEach(Platform.allCases) { platform in
            if let until = Hub.shared.gate.resting(platform) { Label("\(platform.label) đang nghỉ, dùng lại được lúc \(Say.clock(until))", systemImage: "hourglass").font(.subheadline.weight(.medium)).foregroundStyle(.secondary).padding(.horizontal, 24) }
        }
    }

    @ViewBuilder private var recent: some View {
        let rows = latest, still = still
        if !rows.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                SectionTitle("Vừa tải xong") { Button("Thư viện") { router.tab = .library } }
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 8) {
                        ForEach(rows) { row in
                            let asset = row.assetId.flatMap { gallery.assets[$0] }
                            Button { open = row.id } label: {
                                Saved(asset: asset, side: 400).frame(width: 108, height: 144).overlay(alignment: .bottomTrailing) { if let asset, asset.mediaType == .video { Length(seconds: Int(asset.duration.rounded())).padding(6) } }.clipShape(.rect(cornerRadius: 16, style: .continuous))
                            }
                            .buttonStyle(Press()).zoomSource(row.id, space).scrollTransition(.interactive, axis: .horizontal) { $0.scaleEffect(still ? 1 : 1 - abs($1.value) * 0.12).opacity(1 - abs($1.value) * 0.4) }.accessibilityLabel("\(row.type.label) vừa tải của \(row.username)")
                        }
                    }
                    .padding(.horizontal, 20)
                }
                .frame(height: 144)
            }
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack {
                Text("SaveGram").font(.system(.largeTitle, weight: .black)).tracking(-0.8).lineLimit(1).minimumScaleFactor(0.7).accessibilityAddTraits(.isHeader)
                Spacer()
                if room.column == nil { bell }
            }
            Text("Dán link hoặc gõ tên người dùng").font(.subheadline).opacity(0.9)
            HStack(alignment: .bottom, spacing: 0) {
                TextField("Link hoặc @tên", text: $text, prompt: Text("Link hoặc @tên").foregroundStyle(Color(0x6B6875)), axis: .vertical).lineLimit(1...3).focused($typing).submitLabel(.search)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.webSearch).foregroundStyle(.black).tint(accent.field.base)
                    .onChange(of: text) { _, new in if new.hasSuffix("\n") { text = new.trimmingCharacters(in: .newlines); go() } }.accessibilityIdentifier("link").frame(minHeight: 44)
                if !text.isEmpty {
                    Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.gray).frame(width: 40, height: 44).contentShape(.rect) }.accessibilityLabel("Xoá").transition(.opacity)
                    // Where the thumb is after typing, and only there while there is something to look at.
                    Button(action: go) { Image(systemName: "arrow.right").font(.headline.weight(.heavy)).foregroundStyle(.white).frame(width: 44, height: 44).background(accent.field.base, in: .circle) }
                        .buttonStyle(Press()).accessibilityLabel("Xem").accessibilityIdentifier("look").transition(still ? .opacity : .scale(scale: 0.4).combined(with: .opacity))
                }
            }
            .padding(.leading, 18).padding(.trailing, 5).padding(.vertical, 5).background(.white, in: .rect(cornerRadius: 27, style: .continuous))
            HStack(spacing: 12) {
                // This button is drawn by iOS, which is why it may read the clipboard without asking.
                PasteButton(payloadType: String.self) { found in Task { @MainActor in clipSeen = UIPasteboard.general.changeCount; clip = false; if let all = found.first { router.open(all, .shared) } } }
                    .buttonBorderShape(.capsule).tint(.white.opacity(0.24)).controlSize(.large)
                Group {
                    if let guess { Label(guess.words, systemImage: guess.platform?.symbol ?? "link").font(.subheadline.weight(.semibold)).lineLimit(1).padding(.horizontal, 14).frame(minHeight: 36).background((guess.platform?.field.base ?? .black.opacity(0.25)), in: .capsule).transition(.opacity.combined(with: .move(edge: .leading))) }
                    else if clip, text.isEmpty { Label("Bạn vừa chép một link", systemImage: "arrow.left").font(.subheadline.weight(.semibold)).transition(.opacity) }
                    else { HStack(spacing: 14) { ForEach(Platform.allCases) { Image(systemName: $0.symbol) } }.font(.subheadline.weight(.semibold)).opacity(0.75).accessibilityElement().accessibilityLabel("Dùng được với TikTok, Instagram và Facebook").transition(.opacity) }
                }
                Spacer(minLength: 0)
            }
        }
        .animation(.spring(response: 0.3, dampingFraction: 0.8), value: text.isEmpty).animation(.easeOut(duration: 0.2), value: guess?.words)
        .foregroundStyle(.white).padding(20).padding(.bottom, 8).padding(.top, room.column != nil && !room.wide ? -24 : 0) // as high as on the other tabs, which have no button up there
    }

    private var bell: some View {
        Button { router.push(.changes) } label: {
            Image(systemName: "bell.fill").font(.title3).symbolEffect(.bounce, value: pages.unseen).frame(width: 46, height: 46).background(.white.opacity(0.2), in: .circle)
                .overlay(alignment: .topTrailing) {
                    if pages.unseen > 0 { Text(pages.unseen > 9 ? "9+" : "\(pages.unseen)").font(.caption2.weight(.heavy)).foregroundStyle(Paint.onNews).padding(.horizontal, 6).frame(minWidth: 20, minHeight: 20).background(Paint.news, in: .capsule).offset(x: 4, y: -4).transition(.scale) }
                }
        }
        .buttonStyle(Press()).animation(.spring(response: 0.3, dampingFraction: 0.6), value: pages.unseen).accessibilityLabel(pages.unseen > 0 ? "Thông báo, \(pages.unseen) mục mới" : "Thông báo")
    }

    private func go() {
        typing = false
        let word = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !word.isEmpty else { return }
        if case .handle(let name)? = LinkParser.parse(word) { asked = name; settings.now.remember(["@" + name]) } else { router.open(word, .shared); text = "" }
    }

    private var queue: some View {
        Button { router.push(.queue) } label: {
            HStack(spacing: 14) {
                Ring(share: downloads.share, paused: downloads.share == nil)
                VStack(alignment: .leading, spacing: 3) {
                    let open = downloads.active, failed = open.filter { $0.status == .FAILED }.count, going = open.count - failed
                    Text(going > 0 ? "\(going) file đang chờ tải" : "\(failed) file bị lỗi").font(.headline)
                    Text(!downloads.online ? "Đang chờ mạng" : downloads.waitsForWifi ? "Đang chờ Wi-Fi" : failed > 0 && going > 0 ? "\(failed) file bị lỗi" : downloads.speed > 0 ? "\(Say.size(downloads.speed)) mỗi giây" : "Bấm để xem hàng đợi").monospacedDigit().contentTransition(.numericText()).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundStyle(.tertiary)
            }
            .padding(16).background(Paint.quiet, in: .rect(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(Press()).padding(.horizontal, 16)
    }

    private var pinned: some View {
        VStack(alignment: .leading, spacing: 14) {
            SectionTitle("Trang đã ghim") {
                if let checking = pages.checking { HStack(spacing: 12) { Text("\(checking.done + 1)/\(checking.of)").foregroundStyle(.secondary).monospacedDigit(); Button("Dừng") { pages.stop() } } } else { Button("Tìm bài mới") { Task { await check() } } }
            }
            if room.wide { LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 10)], spacing: 18) { faces }.padding(.horizontal, 20).padding(.top, 6) } else {
                ScrollView(.horizontal, showsIndicators: false) { HStack(alignment: .top, spacing: 14) { faces }.padding(.horizontal, 20).padding(.vertical, 6) }
                fresh
            }
        }
    }
    private var faces: some View {
        ForEach(pages.all) { page in
            // Held and pulled a face takes the place of the one it is dropped on.
            PinnedFace(page: page).draggable(page.id).dropDestination(for: String.self) { dropped, _ in place(dropped.first, on: page) }
        }
    }
    @ViewBuilder private var fresh: some View {
        let new = pages.all.reduce(0) { $0 + $1.fresh + $1.freshStories }
        if new > 0 {
            Button { Task { await takeAll() } } label: {
                HStack { Text("\(new) mục mới").font(.headline); Spacer(); Label("Tải hết", systemImage: "arrow.down") .font(.headline) }
                    .foregroundStyle(Paint.onNews).padding(.horizontal, 20).frame(minHeight: 54).background(Paint.news, in: .capsule)
            }
            .buttonStyle(Press()).padding(.horizontal, 16).disabled(pages.checking != nil)
        }
    }

    private func place(_ id: String?, on page: PinnedPage) -> Bool {
        guard let from = pages.all.firstIndex(where: { $0.id == id }), let to = pages.all.firstIndex(where: { $0.id == page.id }), from != to else { return false }
        withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { pages.move(IndexSet(integer: from), to > from ? to + 1 : to) }
        return true
    }

    private func check() async {
        let before = Set(pages.changes.map(\.id))
        let problem = await pages.check(stories: settings.now.checkStories)
        let found = pages.changes.filter { !before.contains($0.id) }.count
        if let problem, found == 0 { router.say(problem.kind.text, "exclamationmark.triangle.fill", bad: true) } else { router.say(found > 0 ? "Có \(found) thay đổi mới" : "Chưa có gì mới") }
    }

    private func takeAll() async {
        let (posts, problem) = await pages.news()
        if posts.isEmpty, let problem { return router.say(problem.kind.text, "exclamationmark.triangle.fill", bad: true) }
        plan = downloads.plan(posts)
    }

    private var searches: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle("Đã tìm") { Button("Xoá") { withAnimation { settings.now.searches = [] } } }
            VStack(spacing: 0) {
                ForEach(settings.now.searches.prefix(8), id: \.self) { link in
                    Button { if case .handle(let name)? = LinkParser.parse(link) { asked = name } else { router.open(link, .shared) } } label: { SearchRow(link: link) }
                        .buttonStyle(Press()).swipeAway("Xoá khỏi danh sách", "trash.fill") { withAnimation { settings.now.searches.removeAll { $0 == link } } }
                        .contextMenu { Button("Xoá khỏi danh sách", systemImage: "trash", role: .destructive) { withAnimation { settings.now.searches.removeAll { $0 == link } } } }
                }
            }
        }
    }

    private var hints: some View {
        VStack(alignment: .leading, spacing: 18) {
            Hint(symbol: "square.and.arrow.up", title: "Chia sẻ từ app khác", text: "Trong TikTok hay Instagram, bấm Chia sẻ rồi chọn SaveGram.")
            Hint(symbol: "pin.fill", title: "Ghim trang bạn thích", text: "App tự xem trang đó có bài hay story mới không.")
            Hint(symbol: "photo.on.rectangle", title: "Lưu thẳng vào app Ảnh", text: "Tất cả nằm trong một album tên SaveGram.")
        }
        .padding(.horizontal, 24)
    }
}

struct Hint: View {
    let symbol: String, title: String, text: String
    var body: some View {
        HStack(alignment: .top, spacing: 16) {
            Image(systemName: symbol).font(.title3.weight(.semibold)).foregroundStyle(.tint).frame(width: 30)
            VStack(alignment: .leading, spacing: 3) { Text(title).font(.headline); Text(text).font(.subheadline).foregroundStyle(.secondary) }
        }
    }
}

private struct SearchRow: View {
    let link: String
    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: platform?.symbol ?? "at").foregroundStyle(platform?.tint ?? .secondary).frame(width: 26)
            Text(title).lineLimit(1).truncationMode(.middle)
            Spacer()
            Text(kind).font(.footnote).foregroundStyle(.secondary)
        }
        .padding(.horizontal, 22).frame(minHeight: 48).contentShape(.rect)
    }
    private var target: LinkTarget? { LinkParser.parse(link) }
    private var platform: Platform? { target?.platform }
    private var title: String {
        switch target {
        case .profile(_, let name), .story(.INSTAGRAM, let name, _), .story(.TIKTOK, let name, _), .handle(let name): "@" + name
        default: String(link.dropPrefix("https://").dropPrefix("www."))
        }
    }
    private var kind: String {
        switch target { case .post: "Bài"; case .story: "Story"; case .highlight: "Highlight"; case .profile: "Trang"; case .handle: ""; default: "Link" }
    }
}

private struct PinnedFace: View {
    let page: PinnedPage
    @Environment(Router.self) private var router
    @Environment(Pages.self) private var pages
    var body: some View {
        let new = pages.newOn(page), name = page.username.allSatisfy(\.isNumber) && !page.name.isEmpty ? page.name : page.username
        Button { router.push(.profile(page.platform, page.username)) } label: {
            VStack(spacing: 6) {
                Avatar(address: page.avatarUrl, platform: page.platform, size: 66, ring: new > 0 || page.freshStories > 0 ? true : false)
                    .overlay(alignment: .topTrailing) {
                        if new > 0 {
                            Text(new > 9 ? "9+" : "+\(new)").font(.caption.weight(.bold)).foregroundStyle(Paint.onNews).padding(.horizontal, 7).padding(.vertical, 3)
                                .background(Paint.news, in: .capsule).overlay { Capsule().stroke(Color(uiColor: .systemBackground), lineWidth: 2) }.offset(x: 5, y: -2)
                        }
                    }
                    .overlay(alignment: .bottomTrailing) {
                        Image(systemName: page.platform.symbol).font(.system(size: 10, weight: .bold)).foregroundStyle(.white).frame(width: 22, height: 22)
                            .background(page.platform.field.base, in: .circle).overlay { Circle().stroke(Color(uiColor: .systemBackground), lineWidth: 2) }
                    }
                Text(name).font(.caption.weight(.medium)).lineLimit(1).frame(width: 78)
            }
        }
        .buttonStyle(Press()).accessibilityElement(children: .ignore).accessibilityLabel("\(name), \(page.platform.label)" + (new > 0 ? ", \(new) mục mới" : "")).accessibilityAddTraits(.isButton)
        .contextMenu { Button("Bỏ ghim", systemImage: "pin.slash", role: .destructive) { withAnimation { pages.unpin(page.platform, page.username) } } }
    }
}

/// What this version can do that the one before could not. Shown once.
private struct NewsCard: View {
    let close: () -> Void
    private static let lines = [("sidebar.right", "iPhone Duo: các nút đứng ở cột bên phải, dưới đồng hồ"), ("rectangle.split.2x1.fill", "Mở máy ra: màn hình chia hai nửa"), ("square.grid.3x3.fill", "Màn rộng hiện nhiều ảnh hơn mỗi hàng"), ("play.rectangle.fill", "Xem video không bị các nút che")]
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Có gì mới trong \(Updates.version)").font(.headline)
            ForEach(Self.lines, id: \.0) { symbol, line in HStack(alignment: .firstTextBaseline, spacing: 12) { Image(systemName: symbol).font(.subheadline.weight(.semibold)).foregroundStyle(.tint).frame(width: 24); Text(line).font(.subheadline) } }
            Button("Đã hiểu", action: close).filled().padding(.top, 2)
        }
        .padding(18).frame(maxWidth: .infinity, alignment: .leading).background(Paint.quiet, in: .rect(cornerRadius: 22, style: .continuous)).swipeAway("Đóng", "xmark", close).padding(.horizontal, 16)
    }
}

struct NewVersion: View {
    let release: Updates.Release
    @Environment(\.openURL) private var open
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Có bản \(release.version)").font(.headline)
            if !release.notes.isEmpty { Text(release.notes).font(.subheadline).foregroundStyle(.secondary) }
            Text("iPhone không cho app tự thay chính nó. Hãy tải file IPA mới rồi cài đè bằng Sideloadly, dữ liệu vẫn còn.").font(.footnote).foregroundStyle(.secondary)
            Button("Mở trang tải") { open(Updates.page) }.filled().padding(.top, 4)
        }
        .padding(18).frame(maxWidth: .infinity, alignment: .leading).background(Paint.quiet, in: .rect(cornerRadius: 22, style: .continuous)).padding(.horizontal, 16)
    }
}

struct Ring: View {
    let share: Double?
    var paused = false
    var size: CGFloat = 44
    var body: some View {
        ZStack {
            Circle().stroke(.quaternary, lineWidth: 4)
            Circle().trim(from: 0, to: share ?? 0).stroke(.tint, style: StrokeStyle(lineWidth: 4, lineCap: .round)).rotationEffect(.degrees(-90)).animation(.easeOut(duration: 0.3), value: share)
            Image(systemName: paused ? "pause.fill" : "arrow.down").font(.system(size: size * 0.32, weight: .bold)).foregroundStyle(.tint)
        }
        .frame(width: size, height: size).accessibilityHidden(true)
    }
}

/// How much a tap on "download" would fetch, before anything starts.
struct PlanSheet: View {
    let plan: Plan
    var onStart: () -> Void = {}
    @Environment(\.dismiss) private var dismiss
    @Environment(Downloads.self) private var downloads
    @Environment(Router.self) private var router
    @State private var again = false

    var body: some View {
        let files = plan.files + (again ? plan.filesAgain : 0)
        VStack(alignment: .leading, spacing: 16) {
            Text(files > 0 ? "Tải \(files) file?" : "Không có file mới").font(.title.weight(.heavy))
            Text(plan.files > 0 ? "Khoảng \(Say.size(plan.bytes)). File đã tải rồi được bỏ qua." : "Tất cả đã được tải trước đó.").foregroundStyle(.secondary)
            if plan.filesAgain > 0 { Toggle("Tải lại \(plan.filesAgain) file đã xoá khỏi iPhone", isOn: $again) }
            Spacer(minLength: 0)
            BigButton(title: files > 0 ? "Tải xuống" : "Đóng", symbol: files > 0 ? "arrow.down" : "checkmark") {
                if files > 0 { router.queued(downloads.begin(plan, again: again)); onStart() }
                dismiss()
            }
        }
        .padding(24).padding(.top, 8).presentationDetents([.height(plan.filesAgain > 0 ? 290 : 240)]).presentationDragIndicator(.visible).presentationCornerRadius(32).presentationBackground(Color(uiColor: .systemBackground))
    }
}
