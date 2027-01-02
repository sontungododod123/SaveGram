import SwiftUI
import UserNotifications

struct Filter: Equatable {
    var type: MediaType?
    var unsaved = false
    var oldestFirst = false
    /// The posts most people watched or liked come first.
    var popular = false
    /// Has to be in the caption; accents and capitals make no difference.
    var text = ""
    /// Days, both included.
    var from: Date?
    var to: Date?
    var on: Bool { type != nil || unsaved || !text.isEmpty || from != nil || to != nil }

    func apply(_ posts: [MediaPost], saved: Set<String>) -> [MediaPost] {
        let words = text.trimmingCharacters(in: .whitespaces).plain, calendar = Calendar.here
        let first = from.map { Int(calendar.startOfDay(for: $0).timeIntervalSince1970) }, last = to.flatMap { calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: $0)) }.map { Int($0.timeIntervalSince1970) }
        let fitting = posts.filter { post in
            (type == nil || post.items.contains { $0.type == type || $0.index < 0 }) && (!unsaved || !post.saved(in: saved)) && (words.isEmpty || post.caption.plain.has(words))
                && (first == nil || post.takenAt >= first!) && (last == nil || post.takenAt < last!)
        }
        if popular { return fitting.stable { $0.popularity > $1.popularity } }
        // Lists come newest first. Facebook leaves the dates out, and then turning the list round is what helps.
        return oldestFirst ? Array(fitting.reversed()).stable { $0.takenAt < $1.takenAt } : fitting.stable { $0.takenAt > $1.takenAt }
    }
}

extension Array {
    /// Sorted, with equal ones left in their order.
    func stable(_ before: (Element, Element) -> Bool) -> [Element] {
        enumerated().sorted { before($0.element, $1.element) || (!before($1.element, $0.element) && $0.offset < $1.offset) }.map(\.element)
    }
}

@MainActor @Observable final class ProfileModel {
    struct Listing { var posts: [MediaPost] = []; var cursor: String?; var started = false; var loading = false; var error: AppError? }
    let platform: Platform, username: String
    private(set) var profile: Profile?
    private(set) var error: AppError?
    private(set) var lists: [ProfileTab: Listing] = [:]
    private(set) var highlights: [Highlight] = []
    /// Ids of what was not there when this pinned page was opened the last time.
    private(set) var fresh = Set<String>()
    private(set) var freshStories = Set<String>()
    private(set) var visible: [MediaPost] = []
    /// Loading every remaining page before a "download all".
    private(set) var scanning = false
    var tab = ProfileTab.posts { didSet { if tab != oldValue { stopScan(); selected = []; selecting = false; relist(); if !list.started { more() } } } }
    var filter = Filter() { didSet { relist() } }
    var selecting = false
    var selected = Set<String>()
    var plan: Plan?
    /// What is in the highlights that were opened to download all of them, by their ids.
    private(set) var opened: [String: [MediaPost]] = [:]

    @ObservationIgnored private let hub: Hub
    @ObservationIgnored private var scan: Task<Void, Never>?
    /// Goes up with every refresh; answers from before that would end up in the wrong place.
    @ObservationIgnored private var round = 0

    init(_ platform: Platform, _ username: String, _ hub: Hub) { (self.platform, self.username, self.hub) = (platform, username, hub) }

    var list: Listing { lists[tab] ?? Listing() }

    func refresh() async {
        round += 1
        let mine = round
        (error, lists, highlights, visible, opened) = (nil, [:], [], [], [:])
        do {
            let found = try await hub.media.of(platform).profile(username) { [weak self] glimpse in if self?.round == mine { self?.profile = glimpse } }
            guard mine == round else { return }
            profile = found
            if found.isPrivate { error = AppError(.PRIVATE) } else { _ = await load(tab) }
        } catch { if mine == round { self.error = AppError.of(error) } }
    }

    func more() { Task { _ = await load(tab) } }

    /// Loads one more page of `tab`; false when there was nothing to load or it failed.
    private func load(_ tab: ProfileTab) async -> Bool {
        let list = lists[tab] ?? Listing(), mine = round
        guard let profile, !profile.isPrivate, !list.loading, !(list.started && list.error == nil && list.cursor == nil) else { return false }
        lists[tab, default: Listing()].loading = true
        lists[tab]?.started = true
        lists[tab]?.error = nil
        do {
            let extractor = hub.media.of(platform)
            if tab == .highlights {
                let found = try await extractor.highlights(profile)
                guard mine == round else { return false }
                highlights = found
            } else {
                let page = try await extractor.page(profile, tab, list.cursor)
                guard mine == round else { return false }
                if tab == .posts, list.cursor == nil { fresh.formUnion(hub.pages.visit(username, profile, page.posts)) }
                if tab == .story { freshStories.formUnion(hub.pages.visitStories(platform, username, page.posts)) }
                lists[tab]?.posts = (list.posts + page.posts).unique(\.id)
                lists[tab]?.cursor = page.next
            }
            lists[tab]?.loading = false
            relist()
            return true
        } catch {
            guard mine == round else { return false }
            lists[tab]?.loading = false
            lists[tab]?.error = AppError.of(error)
            return false
        }
    }

    private func relist() {
        // Stories have no caption and are all from today. What was chosen for the posts would hide them.
        let filter = tab == .story ? Filter(type: filter.type, unsaved: filter.unsaved, oldestFirst: filter.oldestFirst) : filter
        visible = filter.apply(list.posts, saved: hub.downloads.saved)
    }

    func selectAll() { selected = selected.count == visible.count ? [] : Set(visible.map(\.id)) }
    func selectFresh() { tab = .posts; filter = Filter(); selecting = true; selected = Set(visible.map(\.id)).intersection(fresh) }

    func planSelected() { plan = hub.downloads.plan(list.posts.filter { selected.contains($0.id) }, type: filter.type) }

    /// Walks down the page at a polite pace until there are `limit` posts, then asks for confirmation.
    func planAll(_ limit: Int = .max) {
        scan = Task {
            let tab = tab
            scanning = true
            while lists[tab]?.loading == true, !Task.isCancelled { try? await Task.sleep(for: .seconds(0.2)) }
            if tab == .highlights { await openHighlights() } else { while !Task.isCancelled, visible.count < limit, !pastTheDates, await load(tab) {} }
            guard !Task.isCancelled else { return }
            scanning = false
            offer(limit)
        }
    }
    /// Lists go from new to old, so further down there is nothing left that the dates let through. A few posts, as old ones can be stuck to the top.
    private var pastTheDates: Bool {
        guard let from = filter.from, list.posts.count > 12 else { return false }
        return list.posts.suffix(6).allSatisfy { $0.takenAt > 0 && $0.takenAt < Int(from.timeIntervalSince1970) }
    }

    /// One after the other. One that cannot be read must not spoil the rest, a limit or a missing network does.
    private func openHighlights() async {
        for one in highlights where opened[one.id] == nil && !Task.isCancelled {
            guard let target = LinkParser.parse(platform.highlightURL(one.id)) else { continue }
            do { opened[one.id] = try await hub.media.of(platform).extract(target) } catch {
                guard let error = AppError.of(error) else { return }
                if [.DELETED, .PARSE, .UNKNOWN].contains(error.kind) { opened[one.id] = [] } else { lists[.highlights]?.error = error; return }
            }
        }
    }
    func stopAndOffer() { stopScan(); if tab == .highlights ? !opened.isEmpty : !visible.isEmpty { offer() } }
    private func stopScan() { scan?.cancel(); scan = nil; scanning = false }
    /// The newest, whichever way round they are shown. Of the most popular ones, those.
    private func offer(_ limit: Int = .max) {
        if tab == .highlights { plan = hub.downloads.plan(highlights.flatMap { opened[$0.id] ?? [] }.unique(\.id)); return }
        let posts = filter.oldestFirst && !filter.popular ? visible.suffix(limit) : visible.prefix(limit)
        plan = hub.downloads.plan(Array(posts), type: filter.type)
    }

    func avatar() async -> Result<Int, AppError> {
        guard let profile else { return .success(0) }
        do {
            guard let item = try await hub.media.of(platform).avatar(profile), let best = item.variants.first else { throw AppError(.PARSE) }
            // The same person may have a new picture, so it is saved again.
            return .success(hub.downloads.enqueue([DownloadTask(item, best)], replacing: [item.key]))
        } catch { return .failure(AppError.of(error) ?? AppError(.UNKNOWN)) }
    }
}

struct ProfileView: View {
    let platform: Platform, username: String
    @State private var model: ProfileModel
    @State private var searching = false
    @State private var dating = false
    @State private var high = true
    /// How far the posts have been pulled aside, towards those of the next tab.
    @State private var shift: CGFloat = 0
    @Environment(Router.self) private var router
    @Environment(Pages.self) private var pages
    @Environment(\.space) private var space
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.room) private var room
    /// The coloured block is under the bars. Beside the posts it never is.
    private var capped: Bool { high && !room.wide }
    /// How much of an open iPhone Duo tells about the page, and what is left for the posts.
    private static let share = 0.36
    private var span: CGFloat { room.wide ? room.width - room.left(Self.share) : room.width }

    init(platform: Platform, username: String) {
        (self.platform, self.username) = (platform, username)
        _model = State(initialValue: ProfileModel(platform, username, .shared))
    }

    var body: some View {
        Group {
            if room.wide { Halves(field: platform.field, share: Self.share) { header.padding(.top, 20) } right: { list } } else { list }
        }
        .toolbar { toolbar }.coloredTop(capped).navigationTitle("@" + username).navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(model.selecting) // a stroke over the posts is not to go back
        .toolbar(model.selecting ? .hidden : .automatic, for: .tabBar)
        .sheet(item: Bindable(model).plan) { plan in PlanSheet(plan: plan) { model.selecting = false; model.selected = [] } }
        .sheet(isPresented: $dating) { DatesSheet(filter: Bindable(model).filter) }
        .task(id: router.logins) { if model.profile == nil || model.error != nil || model.list.error != nil { await model.refresh() } }
        .animation(.easeOut(duration: 0.2), value: model.selecting)
    }

    private var list: some View {
        ScrollViewReader { list in
            ScrollView {
                LazyVStack(spacing: 0, pinnedViews: .sectionHeaders) {
                    if !room.wide { header.background { FieldBackground(field: platform.field) }.tellsTop($high) }
                    if let error = model.error { Problem(error: error, platform: platform) { Task { await model.refresh() } } }
                    else if model.profile != nil {
                        Color.clear.frame(height: 0).id("tabs")
                        Section { above; posts(of: model.tab) } header: { tabs }
                    } else { GridWaiting().padding(.top, 72) }
                }
            }
            // Another tab begins with its first posts, not somewhere in the middle.
            .onChange(of: model.tab) { if !capped { list.scrollTo("tabs", anchor: .top) } }
        }
        .refreshable { await model.refresh() }
        .safeAreaInset(edge: .bottom) { if model.selecting { selection } else if model.scanning { scanning } }
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        // The coloured block says the name as long as it is there.
        ToolbarItem(placement: .principal) { Text("@" + (model.profile?.username ?? username)).font(.headline).lineLimit(1).opacity(high || room.wide ? 0 : 1).offset(y: high ? 8 : 0).animation(.easeOut(duration: 0.2), value: high).accessibilityHidden(high || room.wide) }
        ToolbarItem(placement: .topBarTrailing) {
            if model.selecting { Button("Xong", systemImage: "checkmark") { model.selecting = false; model.selected = [] }.tint(capped ? .white : nil) } else {
                Menu("Tải cả trang", systemImage: "square.and.arrow.down.on.square") {
                    if model.tab == .highlights { if !model.highlights.isEmpty { Button("Tải tất cả highlight", systemImage: "square.and.arrow.down.on.square") { model.planAll() } } } else {
                        Button("Tải tất cả", systemImage: "square.and.arrow.down.on.square") { model.planAll() }
                        if model.tab != .story { Menu(model.filter.popular ? "Tải bài nổi bật nhất" : "Tải bài mới nhất", systemImage: "clock.arrow.circlepath") { ForEach([10, 30, 100, 300], id: \.self) { count in Button("\(count) bài") { model.planAll(count) } } } }
                        Button("Chọn từng bài", systemImage: "checkmark.circle") { model.selecting = true }
                    }
                    if let url = URL(string: platform == .TIKTOK ? "\(platform.home)@\(username)" : platform.home + username) { ShareLink(item: url) { Label("Chia sẻ trang", systemImage: "square.and.arrow.up") } }
                }
                .tint(capped ? .white : nil).accessibilityIdentifier("more")
            }
        }
    }

    private var header: some View {
        let profile = model.profile, pinned = pages.page(platform, username) != nil
        return VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 16) {
                Remote(address: profile?.avatar ?? pages.page(platform, username)?.avatarUrl, side: 300).frame(width: 88, height: 88).clipShape(.circle).overlay { Circle().stroke(.white, lineWidth: 3) }
                VStack(alignment: .leading, spacing: 4) {
                    Text(profile.map { $0.name.isEmpty ? "@" + $0.username : $0.name } ?? "@" + username).font(.title2.weight(.heavy)).lineLimit(2)
                    Label("@" + (profile?.username ?? username), systemImage: platform.symbol).font(.subheadline).opacity(0.9).lineLimit(1)
                }
            }
            if let profile {
                HStack(spacing: 26) {
                    ForEach([(profile.posts, "Bài viết"), (profile.followers, "Người theo dõi"), (profile.following, "Đang theo dõi")].filter { $0.0 >= 0 }, id: \.1) { value, label in
                        VStack(alignment: .leading, spacing: 1) { Text(value >= 100_000 ? Say.short(value) : Say.number(value)).font(.headline).monospacedDigit(); Text(label).font(.caption).opacity(0.85) }.accessibilityElement(children: .combine)
                    }
                }
                if !profile.bio.isEmpty { Text(profile.bio).font(.subheadline).lineLimit(5) }
                HStack(spacing: 10) {
                    FieldButton(title: pinned ? "Đã ghim" : "Ghim", symbol: pinned ? "checkmark" : "pin.fill") { pin(profile, pinned) }.sensoryFeedback(.impact, trigger: pinned)
                    FieldButton(title: "Ảnh đại diện", symbol: "arrow.down") {
                        Task { switch await model.avatar() { case .success(let count): router.queued(count); case .failure(let error): router.say(error.kind.text, "exclamationmark.triangle.fill", bad: true) } }
                    }
                }
            }
        }
        .foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20).padding(.top, room.column != nil && !room.wide ? -32 : 8).padding(.bottom, 24) // the name that fades in later is all that stands above it there
    }

    private func pin(_ profile: Profile, _ pinned: Bool) {
        if pinned { return pages.unpin(platform, username) }
        let posts = model.lists[.posts].flatMap { $0.started && !$0.posts.isEmpty ? $0.posts : nil }
        guard pages.pin(username, profile, posts) else { return router.say("Đã đủ \(PinnedPage.max) trang. Hãy bỏ ghim bớt.", "pin.slash.fill", bad: true) }
        Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) }
    }

    /// Stays at the top while the posts scroll under it.
    private var tabs: some View {
        Picker("Mục", selection: Bindable(model).tab) { ForEach(platform.tabs, id: \.self) { Text(label($0)).tag($0) } }.pickerStyle(.segmented)
            .padding(.horizontal, 16).padding(.top, capped ? 16 : 8).padding(.bottom, 10).background { if !capped { Rectangle().fill(.bar).padding(.top, -1) } }.animation(.easeOut(duration: 0.2), value: high)
    }

    /// The tab next to this one, if there is one on that side.
    private func neighbour(_ step: Int) -> ProfileTab? {
        let all = platform.tabs
        guard let i = all.firstIndex(of: model.tab), all.indices.contains(i + step) else { return nil }
        return all[i + step]
    }
    /// The posts follow the finger. Far enough they make room for those of the next tab, which come in from the other side.
    private func posts(of tab: ProfileTab) -> some View {
        let step = shift < 0 ? 1 : -1
        return VStack(spacing: 0) { content }.frame(maxWidth: .infinity, minHeight: 420, alignment: .top).offset(x: shift)
            .background(alignment: shift < 0 ? .topTrailing : .topLeading) {
                if shift != 0, let next = neighbour(step) { nameplate(label(next), seen: Double(min(1, abs(shift) / 90))) }
            }
            .background { SidePan(may: { !model.selecting && !model.scanning && model.error == nil && neighbour($0) != nil }, move: { shift = $0 }, end: turned) }
            .sensoryFeedback(.selection, trigger: tab)
    }
    private func nameplate(_ name: String, seen: Double) -> some View {
        Text(name).font(Font.headline).foregroundStyle(.secondary).fixedSize().opacity(seen).padding(.horizontal, 18).padding(.top, 40).accessibilityHidden(true)
    }
    private func turned(_ way: CGFloat, _ speed: CGFloat) {
        let width = span, step = way < 0 ? 1 : -1
        guard way != 0, let next = neighbour(step), abs(way) > width * 0.3 || abs(speed) > 500 && (speed < 0) == (way < 0) else { return withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) { shift = 0 } }
        guard !still else { shift = 0; model.tab = next; return }
        withAnimation(.easeOut(duration: 0.14)) { shift = way < 0 ? -width : width } completion: {
            (model.tab, shift) = (next, way < 0 ? width : -width)
            // The new posts have to be drawn over there before they can come in.
            Task { try? await Task.sleep(for: .milliseconds(20)); withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) { shift = 0 } }
        }
    }

    /// What is new, and the filters.
    private var above: some View {
        VStack(spacing: 12) {
            if !model.fresh.isEmpty, !model.selecting, model.tab == .posts {
                Button { model.selectFresh() } label: {
                    HStack { Text("\(model.fresh.count) bài mới từ lần trước"); Spacer(); Text("Chọn").fontWeight(.bold) }.font(.subheadline.weight(.semibold)).foregroundStyle(Paint.onNews)
                        .padding(.horizontal, 20).frame(minHeight: 50).background(Paint.news, in: .capsule)
                }
                .buttonStyle(Press()).padding(.horizontal, 16)
            }
            if model.tab != .highlights { filters }
        }
        .padding(.top, 2).padding(.bottom, 8)
    }

    private func label(_ tab: ProfileTab) -> String {
        switch tab { case .posts: platform == .FACEBOOK ? "Ảnh" : "Bài viết"; case .reels: platform == .FACEBOOK ? "Video" : "Reels"; case .story: "Story"; case .highlights: "Highlight" }
    }

    @ViewBuilder private var filters: some View {
        @Bindable var model = model
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if model.tab != .story { Chip(title: "Tìm", symbol: "magnifyingglass", on: searching) { withAnimation { searching.toggle(); if !searching { model.filter.text = "" } } } }
                if model.tab != .reels {
                    Chip(title: "Ảnh", symbol: "photo", on: model.filter.type == .IMAGE) { model.filter.type = model.filter.type == .IMAGE ? nil : .IMAGE }
                    Chip(title: "Video", symbol: "video.fill", on: model.filter.type == .VIDEO) { model.filter.type = model.filter.type == .VIDEO ? nil : .VIDEO }
                }
                Chip(title: "Chưa tải", symbol: "arrow.down.circle", on: model.filter.unsaved) { model.filter.unsaved.toggle() }
                Chip(title: "Cũ trước", symbol: "arrow.up.arrow.down", on: model.filter.oldestFirst) { model.filter.oldestFirst.toggle(); model.filter.popular = false }
                if model.tab != .story, model.list.posts.contains(where: { $0.takenAt > 0 }) { Chip(title: dates, symbol: "calendar", on: model.filter.from != nil || model.filter.to != nil) { dating = true } }
                if model.list.posts.contains(where: { $0.popularity > 0 }) { Chip(title: "Nổi bật", symbol: "flame.fill", on: model.filter.popular) { model.filter.popular.toggle(); model.filter.oldestFirst = false } }
            }
            .padding(.horizontal, 16)
        }
        if searching { TextField("Tìm trong caption", text: $model.filter.text).textFieldStyle(.plain).autocorrectionDisabled().padding(.horizontal, 18).frame(minHeight: 46).background(Paint.quiet, in: .capsule).padding(.horizontal, 16) }
        if model.filter.on, model.list.cursor != nil || !model.filter.text.isEmpty { Text("\(model.visible.count) trong \(model.list.posts.count) bài đã xem").font(.footnote).foregroundStyle(.secondary).monospacedDigit().frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 22) }
    }
    private var dates: String {
        switch (model.filter.from, model.filter.to) { case (nil, nil): "Ngày"; case (let from?, nil): "Từ \(Say.day(from))"; case (nil, let to?): "Đến \(Say.day(to))"; case (let from?, let to?): "\(Say.day(from)) – \(Say.day(to))" }
    }

    @ViewBuilder private var content: some View {
        let list = model.list
        if model.tab == .highlights {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 14)], spacing: 20) {
                ForEach(model.highlights) { one in
                    Button { router.push(.highlight(platform, one)) } label: {
                        VStack(spacing: 8) { Avatar(address: one.cover, platform: platform, size: 84); Text(one.title.isEmpty ? "Highlight" : one.title).font(.footnote.weight(.medium)).lineLimit(1) }
                    }
                    .buttonStyle(Press()).zoomSource("highlight \(one.id)", space)
                }
            }
            .padding(.horizontal, 16).padding(.top, 12)
        } else {
            Grid3(posts: model.visible, story: model.tab == .story, fresh: model.fresh.union(model.freshStories), selecting: model.selecting, selected: Bindable(model).selected, counted: model.filter.popular,
                  onHold: { model.selecting = true; model.selected = [$0.id] }, onEnd: { if !model.scanning { model.more() } })
        }
        if let error = list.error { Problem(error: error, platform: platform) { model.more() } }
        else if list.loading { if list.posts.isEmpty, model.tab != .highlights { GridWaiting() } else { ProgressView().padding(30) } }
        else if list.started, list.cursor == nil, model.tab == .highlights ? model.highlights.isEmpty : model.visible.isEmpty {
            ContentUnavailableView(model.filter.on ? "Không có bài nào khớp" : model.tab == .story ? "Chưa có story nào" : "Chưa có gì ở đây", systemImage: model.filter.on ? "line.3.horizontal.decrease.circle" : "tray").padding(.top, 20)
        } else if list.started, list.cursor != nil, model.visible.count < 9 { Button("Xem thêm") { model.more() }.buttonStyle(.bordered).buttonBorderShape(.capsule).padding(24) }
    }

    private var selection: some View {
        HStack(spacing: 10) {
            Button(model.selected.count == model.visible.count ? "Bỏ chọn" : "Tất cả") { model.selectAll() }.font(.headline).padding(.horizontal, 20).frame(minHeight: 52).background(Paint.quiet, in: .capsule).buttonStyle(Press())
            BigButton(title: model.selected.isEmpty ? "Chưa chọn bài nào" : "Tải \(model.selected.count) bài", symbol: "arrow.down") { model.planSelected() }.disabled(model.selected.isEmpty).opacity(model.selected.isEmpty ? 0.5 : 1)
        }
        .padding(.horizontal, 16).padding(.vertical, 10).background(.bar)
    }

    private var scanning: some View {
        HStack(spacing: 14) {
            ProgressView()
            VStack(alignment: .leading) { Text(model.tab == .highlights ? "Đang mở highlight \(min(model.opened.count + 1, model.highlights.count))/\(model.highlights.count)" : "Đã thấy \(model.visible.count) bài").font(.headline).monospacedDigit().contentTransition(.numericText()); Text("Lướt chậm để không bị giới hạn").font(.caption).foregroundStyle(.secondary) }
            Spacer()
            Button("Dừng và tải") { model.stopAndOffer() }.filled()
        }
        .padding(16).glass(.rect(cornerRadius: 26)).padding(.horizontal, 12).padding(.bottom, 8)
    }
}

/// Only posts from some days.
private struct DatesSheet: View {
    @Binding var filter: Filter
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach([("7 ngày qua", 7), ("30 ngày qua", 30), ("1 năm qua", 365)], id: \.1) { name, days in Button(name) { (filter.from, filter.to) = (Calendar.here.date(byAdding: .day, value: -days, to: .now), nil); dismiss() } }
                }
                Section {
                    Toggle("Từ ngày", isOn: Binding { filter.from != nil } set: { filter.from = $0 ? Calendar.here.date(byAdding: .month, value: -1, to: .now) : nil })
                    if filter.from != nil { DatePicker("Từ", selection: Binding { filter.from ?? .now } set: { filter.from = $0 }, in: ...(filter.to ?? .now), displayedComponents: .date) }
                    Toggle("Đến ngày", isOn: Binding { filter.to != nil } set: { filter.to = $0 ? .now : nil })
                    if filter.to != nil { DatePicker("Đến", selection: Binding { filter.to ?? .now } set: { filter.to = $0 }, in: (filter.from ?? .distantPast)...Date.now, displayedComponents: .date) }
                }
                if filter.from != nil || filter.to != nil { Button("Bỏ lọc ngày", role: .destructive) { (filter.from, filter.to) = (nil, nil); dismiss() } }
            }
            .navigationTitle("Ngày đăng").navigationBarTitleDisplayMode(.inline).toolbar { Button("Xong") { dismiss() }.fontWeight(.bold) }.barsOnTop()
        }
        .presentationDetents([.medium, .large])
    }
}
