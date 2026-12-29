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

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                header.tellsTop($high)
                if let newer = updates.newer { NewVersion(release: newer) }
                if !downloads.active.isEmpty { queue }
                if !pages.all.isEmpty { pinned }
                if !settings.now.searches.isEmpty { searches }
                if pages.all.isEmpty && settings.now.searches.isEmpty { hints }
            }
            .padding(.bottom, 32)
        }
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { router.push(.changes) } label: { Image(systemName: pages.unseen > 0 ? "bell.badge.fill" : "bell.fill") }.tint(high ? .white : nil)
                    .accessibilityLabel(pages.unseen > 0 ? "Thông báo, \(pages.unseen) mục mới" : "Thông báo")
            }
        }
        .coloredTop(high)
        .confirmationDialog("@\(asked ?? "") ở đâu?", isPresented: Binding { asked != nil } set: { if !$0 { asked = nil } }, titleVisibility: .visible) {
            ForEach(Platform.allCases) { platform in Button(platform.label) { if let asked { router.push(.profile(platform, asked)) } } }
        }
        .sheet(item: $plan) { plan in PlanSheet(plan: plan) { pages.visitAll() } }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("SaveGram").font(.system(.largeTitle, weight: .black)).tracking(-0.8).accessibilityAddTraits(.isHeader)
            Text("Dán link TikTok, Instagram, Facebook hoặc gõ tên người dùng").font(.subheadline).opacity(0.9)
            HStack(spacing: 8) {
                TextField("Link hoặc @tên", text: $text, prompt: Text("Link hoặc @tên").foregroundStyle(Color(0x6B6875)), axis: .vertical).lineLimit(1...3).focused($typing).submitLabel(.search)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.webSearch).foregroundStyle(.black).tint(accent.field.base)
                    .onChange(of: text) { _, new in if new.hasSuffix("\n") { text = new.trimmingCharacters(in: .newlines); go() } }.accessibilityIdentifier("link")
                if !text.isEmpty { Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.gray) }.frame(width: 36, height: 44).accessibilityLabel("Xoá") }
            }
            .padding(.leading, 18).padding(.trailing, 8).frame(minHeight: 54).background(.white, in: .rect(cornerRadius: 27, style: .continuous))
            HStack(spacing: 10) {
                // This button is drawn by iOS, which is why it may read the clipboard without asking.
                PasteButton(payloadType: String.self) { found in Task { @MainActor in if let all = found.first { router.open(all, .shared) } } }
                    .buttonBorderShape(.capsule).tint(.white.opacity(0.24)).controlSize(.large)
                Button(action: go) {
                    Label("Xem", systemImage: "arrow.right").labelStyle(.titleAndIcon).font(.headline).foregroundStyle(accent.field.base)
                        .frame(maxWidth: .infinity, minHeight: 50).background(.white, in: .capsule)
                }
                .buttonStyle(Press()).disabled(text.trimmingCharacters(in: .whitespaces).isEmpty).opacity(text.isEmpty ? 0.6 : 1).accessibilityIdentifier("look")
            }
        }
        .foregroundStyle(.white).padding(20).padding(.bottom, 8)
        .background { FieldBackground(field: accent.field) }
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
                    Text(!downloads.online ? "Đang chờ mạng" : downloads.waitsForWifi ? "Đang chờ Wi-Fi" : failed > 0 && going > 0 ? "\(failed) file bị lỗi" : "Bấm để xem hàng đợi").font(.subheadline).foregroundStyle(.secondary)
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
                if let checking = pages.checking { Text("\(checking.done + 1)/\(checking.of)").foregroundStyle(.secondary).monospacedDigit() } else { Button("Tìm bài mới") { Task { await check() } } }
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 14) {
                    ForEach(pages.all) { page in PinnedFace(page: page) }
                }
                .padding(.horizontal, 20).padding(.vertical, 6)
            }
            let new = pages.all.reduce(0) { $0 + $1.fresh + $1.freshStories }
            if new > 0 {
                Button { Task { await takeAll() } } label: {
                    HStack { Text("\(new) mục mới").font(.headline); Spacer(); Label("Tải hết", systemImage: "arrow.down") .font(.headline) }
                        .foregroundStyle(Paint.onNews).padding(.horizontal, 20).frame(minHeight: 54).background(Paint.news, in: .capsule)
                }
                .buttonStyle(Press()).padding(.horizontal, 16).disabled(pages.checking != nil)
            }
        }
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
                        .buttonStyle(Press())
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

private struct Hint: View {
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
    private var platform: Platform? {
        switch target {
        case .post(let p, _, _, _), .story(let p, _, _), .profile(let p, _), .shortLink(let p, _): p
        case .highlight: .INSTAGRAM
        default: nil
        }
    }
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
        let new = page.fresh + page.freshStories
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
                Text(page.username).font(.caption.weight(.medium)).lineLimit(1).frame(width: 78)
            }
        }
        .buttonStyle(Press()).accessibilityElement(children: .ignore).accessibilityLabel("\(page.username), \(page.platform.label)" + (new > 0 ? ", \(new) mục mới" : "")).accessibilityAddTraits(.isButton)
        .contextMenu { Button("Bỏ ghim", systemImage: "pin.slash", role: .destructive) { withAnimation { pages.unpin(page.platform, page.username) } } }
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
            Button("Mở trang tải") { open(Updates.page) }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule).padding(.top, 4)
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
