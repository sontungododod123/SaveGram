import SwiftUI

/// Stories and the feed of the active Instagram account, without the ads.
@MainActor @Observable final class InstagramModel {
    private(set) var tray: [Person]?
    private(set) var posts: [MediaPost] = []
    private(set) var trayError: AppError?
    private(set) var feedError: AppError?
    private(set) var loading = false
    private(set) var ended = false
    /// Whose stories are on their way.
    private(set) var opening: String?
    @ObservationIgnored private var user: String?
    private let media = Hub.shared.media

    func start(_ user: String?) async {
        guard user != self.user else { return }
        self.user = user
        (tray, posts, trayError, feedError, ended) = (nil, [], nil, nil, false)
        if user != nil { await refresh() }
    }
    func refresh() async {
        (trayError, feedError, ended) = (nil, nil, false)
        #if DEBUG
        if Demo.on { (tray, posts, ended) = (Demo.people, Demo.posts(.INSTAGRAM), true); return }
        #endif
        do { tray = try await media.instagram.tray(fresh: true) } catch { trayError = AppError.of(error) }
        // Told to stop, asking for the next thing would only make it worse.
        if let trayError, [.RATE_LIMITED, .CHECKPOINT, .LOGGED_OUT, .LOGIN_REQUIRED, .ACCOUNT_OFF].contains(trayError.kind) { return }
        await load(false)
    }
    func more() async { if !ended, !loading, feedError == nil { await load(true) } }
    func retry() async { feedError = nil; await load(!posts.isEmpty) }

    private func load(_ more: Bool) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        do {
            let page = try await media.instagram.feed(more: more), before = posts.count
            posts = ((more ? posts : []) + page.posts).unique(\.id)
            ended = page.next == nil || more && posts.count == before
        } catch { feedError = AppError.of(error) }
    }

    func stories(_ person: Person, _ router: Router) async {
        guard opening == nil else { return }
        opening = person.id
        defer { opening = nil }
        do {
            let all = try await media.instagram.stories(person.username)
            guard let first = all.first else { throw AppError(.DELETED) }
            let seen = Watched.shared.until(person)
            _ = Hub.shared.pages.visitStories(.INSTAGRAM, person.username, all)
            router.viewer = .init(posts: all, start: (all.first { $0.takenAt > seen } ?? first).id, story: true, after: Array((tray ?? []).drop { $0.id != person.id }.dropFirst())) { post, _ in "tray \(post.username.lowercased())" }
        } catch { if let error = AppError.of(error) { router.say(error.kind.text, "exclamationmark.triangle.fill", bad: true) } }
    }
}

/// Whose stories were watched in the app, and up to when. Instagram is not told, so its own mark stays behind.
@MainActor @Observable final class Watched {
    static let shared = Watched()
    private var last = (UserDefaults.standard.dictionary(forKey: "watched") as? [String: Int]) ?? [:]
    func until(_ person: Person) -> Int { max(person.watchedAt, last[person.username.lowercased()] ?? 0) }
    func mark(_ username: String, _ takenAt: Int) {
        let name = username.lowercased(), old = Int(Date.now.timeIntervalSince1970) - 2 * 86_400
        guard takenAt > max(last[name] ?? 0, old) else { return }
        last = last.filter { $0.value > old }
        last[name] = takenAt
        UserDefaults.standard.set(last, forKey: "watched")
    }
}

struct InstagramView: View {
    @Environment(Accounts.self) private var accounts
    @Environment(Router.self) private var router
    @State private var model = InstagramModel()
    @State private var high = true
    /// The post in the middle of the screen.
    @State private var middle: String?
    @Environment(Downloads.self) private var downloads
    @Environment(\.space) private var space
    @Environment(\.room) private var room

    var body: some View {
        let account = accounts.active(.INSTAGRAM), field = Platform.INSTAGRAM.field
        Group {
            if room.wide {
                Halves(field: field) { if let account { VStack(alignment: .leading, spacing: 26) { header(account); tray }.padding(.bottom, 24) } else { welcome } } right: { if account == nil { promises } else { feed(account) { EmptyView() } } }
            } else {
                feed(account) {
                    Group { if let account { VStack(alignment: .leading, spacing: 18) { header(account).background { FieldBackground(field: field) }; tray } } else { welcome.background { FieldBackground(field: field) } } }.tellsTop($high)
                }
            }
        }
        .coloredTop(high && !room.wide)
        .task(id: "\(account?.id ?? "") \(router.logins)") { await model.start(account?.userId) }
    }

    private func feed(_ account: Account?, @ViewBuilder above: () -> some View) -> some View {
        ScrollView {
            LazyVStack(spacing: 26) {
                above()
                if let error = model.trayError { Problem(error: error, platform: .INSTAGRAM) { Task { await model.refresh() } } }
                if account != nil, model.trayError?.kind != .RATE_LIMITED {
                    ForEach(model.posts) { post in PostCard(post: post, all: model.posts, scope: "feed", feed: true, plays: post.id == middle && mayPlay).id(post.id).onAppear { if post.id == model.posts.suffix(3).first?.id { Task { await model.more() } } } }
                    if let error = model.feedError { Problem(error: error, platform: .INSTAGRAM) { Task { await model.retry() } } } else if model.loading { if model.posts.isEmpty { FeedWaiting() } else { ProgressView().controlSize(.large).padding(30) } }
                    else if model.ended, !model.posts.isEmpty { VStack(spacing: 12) { Text("Bạn đã xem hết").font(.headline); Button("Tải lại bảng tin") { Task { await model.refresh() } }.buttonStyle(.bordered).buttonBorderShape(.capsule) }.padding(24) }
                }
            }
            .padding(.top, room.wide ? 20 : 0).padding(.bottom, 24).scrollTargetLayout()
        }
        .scrollPosition(id: $middle, anchor: .center)
        .refreshable { await model.refresh() }
    }

    /// What an account is good for, while there is none.
    private var promises: some View {
        VStack(alignment: .leading, spacing: 22) {
            Hint(symbol: "circle.dashed", title: "Story của người bạn theo dõi", text: "Xem lần lượt từng người, kéo lên để lưu.")
            Hint(symbol: "rectangle.stack", title: "Bảng tin không quảng cáo", text: "Bấm đúp vào bài để tải.")
            Hint(symbol: "lock.fill", title: "Trang riêng tư bạn được xem", text: "Mở được trong app nếu tài khoản của bạn đã theo dõi.")
        }
        .padding(28).frame(maxHeight: .infinity)
    }

    /// Videos start by themselves only where that costs nothing, and not under the viewer.
    private var mayPlay: Bool { downloads.wifi && downloads.online && router.viewer == nil && router.tab == .instagram && !ProcessInfo.processInfo.isLowPowerModeEnabled }

    private func header(_ account: Account) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Instagram").font(.system(.largeTitle, weight: .black)).tracking(-0.8).accessibilityAddTraits(.isHeader)
            Text("@\(account.username), không quảng cáo").font(.subheadline).opacity(0.9)
            HStack(spacing: 10) {
                FieldButton(title: "Đang theo dõi", symbol: "person.2.fill") { router.push(.people(followers: false)) }
                FieldButton(title: "Người theo dõi", symbol: "person.fill") { router.push(.people(followers: true)) }
            }
        }
        .foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading).padding(20).padding(.bottom, 6)
    }

    /// Who has a story: all at once where there is room, otherwise in a row.
    @ViewBuilder private var tray: some View {
        if let tray = model.tray, !tray.isEmpty {
            if room.wide { LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 10)], spacing: 18) { faces(tray) }.padding(.horizontal, 20) } else {
                ScrollView(.horizontal, showsIndicators: false) { LazyHStack(alignment: .top, spacing: 14) { faces(tray) }.padding(.horizontal, 18) }.frame(height: 110)
            }
        }
    }
    private func faces(_ tray: [Person]) -> some View {
        ForEach(tray) { person in
            Button { Task { await model.stories(person, router) } } label: {
                VStack(spacing: 6) {
                    Avatar(address: person.avatar, platform: .INSTAGRAM, size: 70, ring: person.storyAt > Watched.shared.until(person)).overlay { if model.opening == person.id { ProgressView().tint(.white).frame(width: 70, height: 70).background(.black.opacity(0.45), in: .circle) } }
                    Text(person.username).font(.caption).lineLimit(1).frame(width: 80)
                }
            }
            .buttonStyle(Press()).zoomSource("tray \(person.username.lowercased())", space).accessibilityLabel("Story của \(person.username)")
            .contextMenu { Button("Mở trang", systemImage: "person.crop.circle") { router.push(.profile(.INSTAGRAM, person.username)) } }
        }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Instagram").font(.system(.largeTitle, weight: .black)).tracking(-0.8)
            Text("Đăng nhập để xem story và bảng tin ngay trong app, không có quảng cáo, và lưu được mọi thứ đang xem.").font(.body)
            Button { router.login = .INSTAGRAM } label: { Text("Đăng nhập Instagram").font(.headline).foregroundStyle(Platform.INSTAGRAM.field.base).frame(maxWidth: .infinity, minHeight: 52).background(.white, in: .capsule) }.buttonStyle(Press())
            Text("Mật khẩu chỉ nhập trên trang của Instagram, app không thấy.").font(.footnote).opacity(0.85)
        }
        .foregroundStyle(.white).padding(22).padding(.vertical, 16)
    }
}

/// Where the first posts will be.
private struct FeedWaiting: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) { Circle().frame(width: 36, height: 36); Capsule().frame(width: 130, height: 14); Spacer() }.padding(.horizontal, 4)
            RoundedRectangle(cornerRadius: 20, style: .continuous).frame(height: 420)
        }
        .foregroundStyle(Paint.quiet).pulse().padding(.horizontal, 16).accessibilityElement().accessibilityLabel("Đang tải bảng tin")
    }
}

/// Those the account follows, or who follow it.
struct PeopleView: View {
    let followers: Bool
    @Environment(Router.self) private var router
    @State private var people: [Person] = []
    @State private var next: String?
    @State private var text = ""
    @State private var error: AppError?
    @State private var loading = true
    @Environment(Pages.self) private var pages

    var body: some View {
        List {
            ForEach(people) { person in
                Button { router.push(.profile(.INSTAGRAM, person.username)) } label: {
                    HStack(spacing: 14) {
                        Avatar(address: person.avatar, platform: .INSTAGRAM, size: 48, ring: nil)
                        VStack(alignment: .leading, spacing: 2) { Text(person.username).font(.headline); if !person.name.isEmpty { Text(person.name).font(.subheadline).foregroundStyle(.secondary) } }
                        Spacer()
                        if person.isPrivate { Image(systemName: "lock.fill").foregroundStyle(.tertiary).accessibilityLabel("Riêng tư") }
                        let pinned = pages.page(.INSTAGRAM, person.username) != nil
                        Button { pin(person, pinned) } label: { Image(systemName: pinned ? "pin.fill" : "pin").foregroundStyle(pinned ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary)).frame(width: 44, height: 44).contentShape(.rect) }.buttonStyle(Press()).accessibilityLabel(pinned ? "Bỏ ghim \(person.username)" : "Ghim \(person.username)").sensoryFeedback(.impact, trigger: pinned)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .swipeActions(edge: .leading) { let pinned = pages.page(.INSTAGRAM, person.username) != nil; Button(pinned ? "Bỏ ghim" : "Ghim", systemImage: pinned ? "pin.slash.fill" : "pin.fill") { pin(person, pinned) }.tint(pinned ? .gray : Platform.INSTAGRAM.field.base) }
                .onAppear { if person.id == people.last?.id, next != nil, !loading, error == nil { Task { await load(next) } } }
            }
            if let error { Problem(error: error, platform: .INSTAGRAM) { Task { await load(next) } }.listRowSeparator(.hidden) } else if loading { ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden) }
        }
        .listStyle(.plain).readable().navigationTitle(followers ? "Người theo dõi" : "Đang theo dõi")
        .searchable(text: $text, prompt: "Tìm theo tên").textInputAutocapitalization(.never).autocorrectionDisabled()
        .overlay { if people.isEmpty, !loading, error == nil { ContentUnavailableView.search(text: text) } }
        .task(id: "\(text) \(router.logins)") {
            if !text.isEmpty { guard (try? await Task.sleep(for: .seconds(0.7))) != nil else { return } }
            (people, next) = ([], nil)
            await load(nil)
        }
    }

    private func pin(_ person: Person, _ pinned: Bool) {
        if pinned { return pages.unpin(.INSTAGRAM, person.username) }
        let profile = Profile(platform: .INSTAGRAM, id: person.id, username: person.username, name: person.name, avatar: person.avatar, isPrivate: person.isPrivate)
        if !pages.pin(person.username, profile, nil) { router.say("Đã đủ \(PinnedPage.max) trang. Hãy bỏ ghim bớt.", "pin.slash.fill", bad: true) }
    }

    private func load(_ cursor: String?) async {
        (loading, error) = (true, nil)
        do {
            let page = try await Hub.shared.media.instagram.people(followers: followers, query: text.trimmingCharacters(in: .whitespaces), cursor: cursor)
            people = (people + page.people).unique(\.id)
            next = page.next
        } catch {
            guard let problem = AppError.of(error) else { return } // another search took over
            self.error = problem
        }
        loading = false
    }
}
