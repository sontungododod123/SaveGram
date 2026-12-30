import LocalAuthentication
import SwiftUI
import UserNotifications

enum Route: Hashable {
    case links([String])
    case profile(Platform, String)
    case highlight(Platform, Highlight)
    case changes
    case queue
    case people(followers: Bool)
    case album(LibraryView.Album)
    case history
    case clean
}

enum Tab: Hashable { case home, instagram, library, settings }

/// Where the person is, and what lies on top of it.
@MainActor @Observable final class Router {
    var tab = Tab.home
    var paths: [Tab: [Route]] = [:]
    var login: Platform?
    /// Counts logins, so that screens which were refused something ask again.
    var logins = 0
    var viewer: Shown?
    private(set) var note: Note?
    struct Note: Equatable { let id = UUID(); var text: String; var symbol: String; var bad = false }
    /// Posts to look at in full, and the one to begin with.
    /// `after` are those whose stories come next.
    struct Shown: Identifiable { let id = UUID(); var posts: [MediaPost]; var start: String; var story = false; var after: [Person] = [] }
    /// The person asked for the copied link while the app was not in front, where it cannot be read.
    @ObservationIgnored private var wantsCopied = false

    func push(_ route: Route, in tab: Tab? = nil) {
        if let tab { self.tab = tab }
        paths[self.tab, default: []].append(route)
    }

    func say(_ text: String, _ symbol: String = "checkmark.circle.fill", bad: Bool = false) {
        let new = Note(text: text, symbol: symbol, bad: bad)
        withAnimation(.spring(response: 0.4, dampingFraction: 0.8)) { note = new }
        UINotificationFeedbackGenerator().notificationOccurred(bad ? .error : .success)
        UIAccessibility.post(notification: .announcement, argument: text)
        Task { try? await Task.sleep(for: .seconds(2.6)); if note == new { withAnimation { note = nil } } }
    }
    func queued(_ count: Int) { count > 0 ? say("Đã thêm \(count) file vào hàng đợi", "arrow.down.circle.fill") : say("Tất cả đã được tải trước đó") }

    /// iOS asks the person before it hands the copied text over.
    func takeCopied(now: Bool? = nil) {
        guard now ?? (UIApplication.shared.applicationState == .active) else {
            wantsCopied = true
            Task { try? await Task.sleep(for: .seconds(0.7)); if UIApplication.shared.applicationState == .active { becameActive() } } // it may have been in front all along
            return
        }
        guard UIPasteboard.general.hasStrings || UIPasteboard.general.hasURLs, let text = UIPasteboard.general.string ?? UIPasteboard.general.url?.absoluteString else { return say("Chưa có link nào được chép", "doc.on.clipboard", bad: true) }
        open(text, .shared)
    }
    func becameActive() { if wantsCopied { wantsCopied = false; takeCopied(now: true) } }

    /// Links that came from outside, or were pasted.
    func open(_ text: String, _ hub: Hub) {
        let links = LinkParser.findAll(text)
        guard !links.isEmpty else { return say("Không thấy link TikTok, Instagram hay Facebook nào", "link.badge.plus", bad: true) }
        hub.settings.now.remember(links)
        viewer = nil
        login = nil
        tab = .home
        // A page opens as a page, anything else shows what is in it.
        if links.count == 1, case .profile(let platform, let name)? = LinkParser.parse(links[0]) { push(.profile(platform, name)) } else { push(.links(links)) }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        TakeCopied.act = { SaveGramApp.router.takeCopied() }
        return true
    }
    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        if let item = options.shortcutItem { SceneDelegate.open(item) }
        let scene = UISceneConfiguration(name: nil, sessionRole: session.role)
        scene.delegateClass = SceneDelegate.self
        return scene
    }
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession id: String, completionHandler: @escaping () -> Void) {
        Hub.shared.fetcher.onSettled = {
            // The files that just arrived still have to go to Photos.
            Task { @MainActor in try? await Task.sleep(for: .seconds(6)); Hub.shared.flush(); completionHandler() }
        }
    }
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let place = response.notification.request.content.userInfo["open"] as? String
        await MainActor.run {
            switch place {
            case "changes": SaveGramApp.router.push(.changes, in: .home)
            case "queue": SaveGramApp.router.push(.queue, in: .home)
            case "library": SaveGramApp.router.tab = .library
            default: break
            }
        }
    }
}

/// What a long press on the icon of the app offers.
final class SceneDelegate: NSObject, UIWindowSceneDelegate {
    func windowScene(_ scene: UIWindowScene, performActionFor item: UIApplicationShortcutItem, completionHandler: @escaping (Bool) -> Void) { Self.open(item); completionHandler(true) }
    static func open(_ item: UIApplicationShortcutItem) {
        let router = SaveGramApp.router
        switch item.type {
        case "copied": router.takeCopied(now: false)
        case "library": router.tab = .library
        case "changes": router.push(.changes, in: .home)
        default: break
        }
    }
}

@main struct SaveGramApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate
    @Environment(\.scenePhase) private var phase
    @MainActor static let router = Router()
    private let hub = Hub.shared
    @State private var opening = Hub.shared.settings.now.curtain && !UIAccessibility.isReduceMotionEnabled

    var body: some Scene {
        WindowGroup {
            Root().overlay { if opening { Curtain { opening = false } } }.environment(Self.router).environment(hub.settings).environment(hub.accounts).environment(hub.downloads).environment(hub.pages)
                .environment(hub.gallery).environment(hub.updates).environment(\.accent, hub.settings.now.accent).environment(\.locale, Say.vietnamese)
                .tint(hub.settings.now.accent.tint).preferredColorScheme(hub.settings.now.theme.scheme)
                .onOpenURL { url in
                    guard url.scheme == "savegram", let text = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "text" })?.value else { return }
                    Self.router.open(text, hub)
                }
        }
        .onChange(of: phase, initial: true) { _, now in
            Door.shared.phase(now, locked: hub.settings.now.locked)
            switch now {
            case .active:
                hub.downloads.pump()
                Self.router.becameActive()
                Task { await hub.updates.look(); await hub.checkDue() }
            case .background:
                hub.flush()
                hub.schedule()
            default: break
            }
        }
        .backgroundTask(.appRefresh(Hub.watch)) { await Hub.shared.checkUnseen() }
    }
}

struct Root: View {
    @Environment(Router.self) private var router
    @Environment(Downloads.self) private var downloads
    @Environment(Pages.self) private var pages

    var body: some View {
        @Bindable var router = router
        TabView(selection: $router.tab) {
            Stack(tab: .home) { HomeView() }.tabItem { Label("Tải", systemImage: "arrow.down.circle.fill") }.tag(Tab.home)
                .badge(downloads.active.filter { $0.status != .PAUSED }.count)
            Stack(tab: .instagram) { InstagramView() }.tabItem { Label("Instagram", systemImage: "camera.fill") }.tag(Tab.instagram)
            Stack(tab: .library) { LibraryView() }.tabItem { Label("Thư viện", systemImage: "square.stack.fill") }.tag(Tab.library)
            Stack(tab: .settings) { SettingsView() }.tabItem { Label("Cài đặt", systemImage: "gearshape.fill") }.tag(Tab.settings)
        }
        .overlay(alignment: .top) {
            if let note = router.note {
                Label(note.text, systemImage: note.symbol).font(.subheadline.weight(.semibold)).foregroundStyle(note.bad ? Color.red : .primary)
                    .padding(.horizontal, 18).padding(.vertical, 12).glass().shadow(color: .black.opacity(0.12), radius: 12, y: 4)
                    .padding(.horizontal, 24).padding(.top, 4).transition(.move(edge: .top).combined(with: .opacity)).accessibilityHidden(true)
            }
        }
        .sheet(item: $router.login) { platform in LoginView(platform: platform) }
        .fullScreenCover(item: $router.viewer) { shown in PostPager(shown: shown) }
        .sensoryFeedback(.selection, trigger: router.tab)
    }
}

private struct Stack<Content: View>: View {
    let tab: Tab
    @ViewBuilder let content: Content
    @Environment(Router.self) private var router
    var body: some View {
        NavigationStack(path: Binding { router.paths[tab] ?? [] } set: { router.paths[tab] = $0 }) {
            content.navigationDestination(for: Route.self) { route in
                switch route {
                case .links(let links): ResultView(links: links)
                case .profile(let platform, let name): ProfileView(platform: platform, username: name)
                case .highlight(let platform, let highlight): HighlightView(platform: platform, highlight: highlight)
                case .changes: ChangesView()
                case .queue: QueueView()
                case .people(let followers): PeopleView(followers: followers)
                case .album(let album): LibraryView(album: album)
                case .history: HistoryView()
                case .clean: CleanView()
                }
            }
        }
    }
}

/// Keeps others out while the app is locked, and its content out of the app switcher. In a window of its own, above sheets and everything else.
@MainActor @Observable final class Door {
    static let shared = Door()
    private(set) var open = false
    @ObservationIgnored private var window: UIWindow?
    @ObservationIgnored private var left: Date?
    @ObservationIgnored private var asking = false

    func phase(_ phase: ScenePhase, locked: Bool) {
        guard locked else { open = true; return hide() }
        switch phase {
        case .active:
            if let left, -left.timeIntervalSinceNow > 60 { open = false }
            left = nil
            if open { hide() } else { show(); if !asking { Task { await ask() } } }
        case .inactive: if !asking { show() }
        case .background: left = left ?? .now; show()
        @unknown default: break
        }
    }

    func ask() async {
        guard !asking, !open else { return }
        asking = true
        defer { asking = false }
        let context = LAContext()
        // Without a passcode on the phone there is nothing to ask for.
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { open = true; return hide() }
        if (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Mở khoá SaveGram")) == true { open = true; hide() }
    }

    /// Before the lock is switched on: whoever cannot open it would be locked out.
    static func proves() async -> Bool {
        let context = LAContext()
        return (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Bật khoá ứng dụng")) == true
    }

    private func show() {
        guard window == nil, let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        let new = UIWindow(windowScene: scene)
        new.rootViewController = UIHostingController(rootView: DoorView())
        new.windowLevel = .alert + 1
        new.isHidden = false
        window = new
    }
    private func hide() { window?.isHidden = true; window = nil }
}

private struct DoorView: View {
    var body: some View {
        ZStack {
            Accent.VIOLET.field.base.ignoresSafeArea()
            VStack(spacing: 22) {
                Image(systemName: "arrow.down.to.line").font(.system(size: 56, weight: .black)).foregroundStyle(.white)
                Text("SaveGram").font(.largeTitle.weight(.black)).foregroundStyle(.white)
                if !Door.shared.open { FieldButton(title: "Mở khoá", symbol: "faceid") { Task { await Door.shared.ask() } }.padding(.top, 30) }
            }
        }
    }
}
