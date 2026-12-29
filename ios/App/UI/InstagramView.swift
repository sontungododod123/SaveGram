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
            router.viewer = .init(posts: all, start: (all.first { $0.takenAt > person.watchedAt } ?? first).id, story: true)
        } catch { if let error = AppError.of(error) { router.say(error.kind.text, "exclamationmark.triangle.fill", bad: true) } }
    }
}

struct InstagramView: View {
    @Environment(Accounts.self) private var accounts
    @Environment(Router.self) private var router
    @State private var model = InstagramModel()
    @State private var high = true

    var body: some View {
        let account = accounts.active(.INSTAGRAM)
        ScrollView {
            LazyVStack(spacing: 26) {
                if let account { header(account).tellsTop($high) } else { welcome.tellsTop($high) }
                if let error = model.trayError { Problem(error: error, platform: .INSTAGRAM) { Task { await model.refresh() } } }
                if account != nil, model.trayError?.kind != .RATE_LIMITED {
                    ForEach(model.posts) { post in PostCard(post: post, all: model.posts).onAppear { if post.id == model.posts.suffix(3).first?.id { Task { await model.more() } } } }
                    if let error = model.feedError { Problem(error: error, platform: .INSTAGRAM) { Task { await model.retry() } } } else if model.loading { ProgressView().controlSize(.large).padding(30) }
                }
            }
            .padding(.bottom, 24)
        }
        .refreshable { await model.refresh() }
        .coloredTop(high)
        .task(id: "\(account?.id ?? "") \(router.logins)") { await model.start(account?.userId) }
    }

    private func header(_ account: Account) -> some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 14) {
                Text("Instagram").font(.system(.largeTitle, weight: .black)).tracking(-0.8).accessibilityAddTraits(.isHeader)
                Text("@\(account.username), không quảng cáo").font(.subheadline).opacity(0.9)
                HStack(spacing: 10) {
                    FieldButton(title: "Đang theo dõi", symbol: "person.2.fill") { router.push(.people(followers: false)) }
                    FieldButton(title: "Người theo dõi", symbol: "person.fill") { router.push(.people(followers: true)) }
                }
            }
            .foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading).padding(20).padding(.bottom, 6).background { FieldBackground(field: Platform.INSTAGRAM.field) }
            if let tray = model.tray, !tray.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 14) {
                        ForEach(tray) { person in
                            Button { Task { await model.stories(person, router) } } label: {
                                VStack(spacing: 6) {
                                    Avatar(address: person.avatar, platform: .INSTAGRAM, size: 70, ring: person.storyAt > person.watchedAt).overlay { if model.opening == person.id { ProgressView().tint(.white).frame(width: 70, height: 70).background(.black.opacity(0.45), in: .circle) } }
                                    Text(person.username).font(.caption).lineLimit(1).frame(width: 80)
                                }
                            }
                            .buttonStyle(Press()).accessibilityLabel("Story của \(person.username)")
                            .contextMenu { Button("Mở trang", systemImage: "person.crop.circle") { router.push(.profile(.INSTAGRAM, person.username)) } }
                        }
                    }
                    .padding(.horizontal, 18)
                }
                .frame(height: 110)
            }
        }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Instagram").font(.system(.largeTitle, weight: .black)).tracking(-0.8)
            Text("Đăng nhập để xem story và bảng tin ngay trong app, không có quảng cáo, và lưu được mọi thứ đang xem.").font(.body)
            Button { router.login = .INSTAGRAM } label: { Text("Đăng nhập Instagram").font(.headline).foregroundStyle(Platform.INSTAGRAM.field.base).frame(maxWidth: .infinity, minHeight: 52).background(.white, in: .capsule) }.buttonStyle(Press())
            Text("Mật khẩu chỉ nhập trên trang của Instagram, app không thấy.").font(.footnote).opacity(0.85)
        }
        .foregroundStyle(.white).padding(22).padding(.vertical, 16).background { FieldBackground(field: Platform.INSTAGRAM.field) }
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

    var body: some View {
        List {
            ForEach(people) { person in
                Button { router.push(.profile(.INSTAGRAM, person.username)) } label: {
                    HStack(spacing: 14) {
                        Avatar(address: person.avatar, platform: .INSTAGRAM, size: 48, ring: nil)
                        VStack(alignment: .leading, spacing: 2) { Text(person.username).font(.headline); if !person.name.isEmpty { Text(person.name).font(.subheadline).foregroundStyle(.secondary) } }
                        Spacer()
                        if person.isPrivate { Image(systemName: "lock.fill").foregroundStyle(.tertiary).accessibilityLabel("Riêng tư") }
                    }
                }
                .buttonStyle(.plain).onAppear { if person.id == people.last?.id, next != nil, !loading, error == nil { Task { await load(next) } } }
            }
            if let error { Problem(error: error, platform: .INSTAGRAM) { Task { await load(next) } }.listRowSeparator(.hidden) } else if loading { ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden) }
        }
        .listStyle(.plain).navigationTitle(followers ? "Người theo dõi" : "Đang theo dõi")
        .searchable(text: $text, prompt: "Tìm theo tên").textInputAutocapitalization(.never).autocorrectionDisabled()
        .overlay { if people.isEmpty, !loading, error == nil { ContentUnavailableView.search(text: text) } }
        .task(id: "\(text) \(router.logins)") {
            if !text.isEmpty { guard (try? await Task.sleep(for: .seconds(0.7))) != nil else { return } }
            (people, next) = ([], nil)
            await load(nil)
        }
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
