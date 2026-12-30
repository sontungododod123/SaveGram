import BackgroundTasks
import Foundation
import UIKit
import UserNotifications

/// Everything behind the screens, once.
@MainActor final class Hub {
    static let shared: Hub = {
        #if DEBUG
        Demo.prepare()
        #endif
        return Hub()
    }()
    let settings = Settings(), accounts: Accounts, jar: Jar, web: WebHost, gate: Gate, media: Media
    let downloads: Downloads, pages: Pages, gallery = Gallery(), fetcher = Fetcher(), updates = Updates(), saver = Saver()
    private let island = Island()

    private init() {
        #if DEBUG
        accounts = Accounts(Demo.on ? [Account(platform: .INSTAGRAM, userId: "1", username: "sao.dem", cookie: "", active: true)] : nil)
        #else
        accounts = Accounts()
        #endif
        jar = Jar(accounts)
        web = WebHost(accounts, jar)
        gate = Gate(settings)
        media = Media(Http(jar), web, gate, accounts, jar, settings)
        downloads = Downloads(media, settings, saver, fetcher, jar, disk: Disk("downloads.json"))
        pages = Pages(media, disk: Disk("pages.json"), told: Disk("changes.json"))
        downloads.onIdle = { [weak self] in Task { await self?.tellDone() } }
        downloads.onChange = { [weak self] in self.map { $0.island.show($0.downloads) } }
        // Here and not on a screen: there is none when iOS wakes the app for files that have arrived.
        Task { await downloads.start() }
    }

    func flush() { downloads.flush(); pages.flush() }

    /// Files that were finished while nobody was looking.
    private func tellDone() async {
        let round = downloads.round
        guard round.saved + round.failed > 0, UIApplication.shared.applicationState == .background else { return }
        let content = UNMutableNotificationContent()
        content.title = round.saved > 0 ? "Đã tải xong \(round.saved) file" : "Tải không thành công"
        content.body = round.failed > 0 ? "\(round.failed) file bị lỗi, bấm để xem" : "Có trong album \(Saver.album) của app Ảnh"
        content.userInfo = ["open": round.failed > 0 ? "queue" : "library"]
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "done", content: content, trigger: nil))
    }

    // MARK: Looking at the pinned pages by itself

    static let watch = "com.savegram.pages"

    /// iOS decides when, and only now and then: this merely says from when on.
    func schedule() {
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.watch)
        guard settings.now.watchHours > 0, !pages.all.isEmpty else { return }
        let request = BGAppRefreshTaskRequest(identifier: Self.watch)
        request.earliestBeginDate = .now + TimeInterval(settings.now.watchHours * 3600)
        try? BGTaskScheduler.shared.submit(request)
    }

    private var due: Date { .now - TimeInterval(settings.now.watchHours) * 3600 * 3 / 4 }

    /// When the app is opened.
    func checkDue() async { if settings.now.watchHours > 0 { await pages.check(stories: settings.now.checkStories, before: due) } }

    /// In the background. TikTok needs a page that runs, and those stand still there.
    func checkUnseen() async {
        schedule()
        let known = Set(pages.changes.map(\.id))
        await pages.check(stories: settings.now.checkStories, before: due, only: [.INSTAGRAM, .FACEBOOK])
        pages.flush()
        let found = pages.changes.filter { !known.contains($0.id) && !$0.seen }
        guard !found.isEmpty else { return }
        let lines = Self.lines(found), content = UNMutableNotificationContent()
        content.title = lines.count == 1 ? "Trang đã ghim có thay đổi" : "\(lines.count) trang đã ghim có thay đổi"
        // Whoever locks the app does not want its pages named on the outside.
        if !settings.now.locked { content.body = lines.prefix(4).joined(separator: "\n") }
        content.sound = .default
        content.userInfo = ["open": "changes"]
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "changes", content: content, trigger: nil))
    }

    /// One line for each page: "@name: 2 bài mới, đổi tiểu sử".
    static func lines(_ found: [PageChange]) -> [String] {
        found.unique { "\($0.platform.rawValue) \($0.username.lowercased())" }.map { first in
            let mine = found.filter { $0.platform == first.platform && $0.username.lowercased() == first.username.lowercased() }
            return "@\(first.username): " + ChangeKind.allCases.compactMap { kind in let count = mine.filter { $0.kind == kind }.count; return count > 0 ? kind.words(count) : nil }.joined(separator: ", ")
        }
    }
}
