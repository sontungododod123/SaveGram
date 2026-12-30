import Foundation
import Observation

/// The pinned pages and what has changed on them.
@MainActor @Observable final class Pages {
    private(set) var all: [PinnedPage] = []
    /// Latest first.
    private(set) var changes: [PageChange] = []
    /// How far a check has come, while one is running.
    private(set) var checking: (done: Int, of: Int)?

    @ObservationIgnored private let media: Media
    @ObservationIgnored private let disk: Disk<[PinnedPage]>
    @ObservationIgnored private let told: Disk<[PageChange]>
    /// The top of a page's list as the last check saw it, and its stories if those were wanted.
    @ObservationIgnored private var looks: [String: (posts: [MediaPost], stories: [MediaPost]?)] = [:]
    /// Until when nobody asks by itself who has a story, as that did not work.
    @ObservationIgnored private var trayRest = Date.distantPast
    @ObservationIgnored private var stopped = false

    init(_ media: Media, disk: Disk<[PinnedPage]>, told: Disk<[PageChange]>) {
        (self.media, self.disk, self.told) = (media, disk, told)
        all = disk.load() ?? []
        changes = told.load() ?? []
    }

    var unseen: Int { changes.filter { !$0.seen }.count }
    func page(_ platform: Platform, _ username: String) -> PinnedPage? { all.first { $0.isOf(platform, username) } }
    func flush() { disk.flush(); told.flush() }

    /// False when there is no room for another one.
    func pin(_ username: String, _ profile: Profile, _ posts: [MediaPost]?) -> Bool {
        guard all.count < PinnedPage.max else { return false }
        guard page(profile.platform, username) == nil else { return true }
        var page = PinnedPage(username, profile)
        if let posts { page.note(profile, posts, nil); page.visited(posts) }
        all.append(page)
        disk.save(all)
        return true
    }

    func unpin(_ platform: Platform, _ username: String) {
        guard let page = page(platform, username) else { return }
        looks[page.id] = nil
        all.removeAll { $0.id == page.id }
        changes.removeAll { page.isOf($0.platform, $0.username) }
        save()
    }

    func move(_ from: IndexSet, _ to: Int) { all.move(fromOffsets: from, toOffset: to); disk.save(all) }

    /// Somebody looks at the page. Returns the ids of the posts that are new to them.
    func visit(_ username: String, _ profile: Profile, _ posts: [MediaPost]) -> Set<String> {
        guard let old = page(profile.platform, username) else { return [] }
        tell(old.changes(to: profile, posts, nil, at: Date.now.ms))
        see(old, stories: false)
        edit(old) { $0.note(profile, posts, nil); $0.visited(posts) }
        return Set(old.new(in: posts).map(\.id))
    }

    func visitStories(_ platform: Platform, _ username: String, _ stories: [MediaPost]) -> Set<String> {
        guard let old = page(platform, username) else { return [] }
        see(old, stories: true)
        edit(old) { $0.visitedStories(stories) }
        return Set(old.newStories(stories).map(\.id))
    }

    /// What is new on `page`, besides posts and stories also a new name, picture and so on.
    func newOn(_ page: PinnedPage) -> Int { page.fresh + page.freshStories + changes.filter { !$0.seen && $0.kind != .POST && $0.kind != .STORY && page.isOf($0.platform, $0.username) }.count }
    /// Ends a check after the page that is being looked at.
    func stop() { stopped = true }

    func seeChanges() { for i in changes.indices { changes[i].seen = true }; told.save(changes) }

    /// Looks at the pages that were last checked before `before`, all of them if that is nil because somebody asked. Returns what went wrong.
    @discardableResult func check(stories: Bool, before: Date? = nil, only: Set<Platform> = Set(Platform.allCases)) async -> AppError? {
        guard checking == nil else { return nil }
        // Started by itself: a page that wants to be shown to somebody has to wait until that person asks.
        return await WebHost.$unasked.withValue(before != nil) { await round(stories, before, only) }
    }

    private func round(_ stories: Bool, _ before: Date?, _ only: Set<Platform>) async -> AppError? {
        let due = all.filter { only.contains($0.platform) && Date(ms: $0.checkedAt) < before ?? .distantFuture }.sorted { $0.checkedAt < $1.checkedAt }
        guard !due.isEmpty else { return nil }
        checking = (0, due.count)
        stopped = false
        defer { checking = nil }
        changes.removeAll { Date(ms: $0.at) < .now - 60 * 86_400 }
        var problem: AppError?, tray: [String: Person]?
        if due.contains(where: { $0.platform == .INSTAGRAM }), before == nil || Date.now > trayRest {
            do { tray = Dictionary(try await media.instagram.tray(fresh: before == nil).map { ($0.username.lowercased(), $0) }) { $1 } } catch {
                guard let error = AppError.of(error) else { return nil }
                if error.kind == .NETWORK { return error }
                trayRest = .now + 3600
                if error.kind == .RATE_LIMITED || error.kind == .CHECKPOINT { problem = error }
            }
        }
        if let tray {
            for page in due where page.platform == .INSTAGRAM {
                if let person = tray[page.username.lowercased()] { hear(page, person.avatar) { $0.newStories(of: person) } } else if !stories { edit(page) { $0.freshStories = 0 } } // gone after a day
            }
        }
        // Told to slow down, everything else on Instagram has to wait as well.
        return await look(problem == nil ? due : due.filter { $0.platform != .INSTAGRAM }, stories, Set((tray ?? [:]).keys)) ?? problem
    }

    /// Counts the stories that `new` names and tells them.
    private func hear(_ page: PinnedPage, _ picture: String?, _ new: (PinnedPage) -> [String]) {
        guard let now = self.page(page.platform, page.username) else { return }
        let ids = new(now)
        tell(ids.map { PageChange(page, .STORY, $0, Date.now.ms, picture: picture) })
        edit(page) { $0.freshStories = ids.count }
    }

    /// Tells what is different on `page` and remembers how it is now. `posts` is nil where they are kept from us.
    private func learn(_ page: PinnedPage, _ profile: Profile, _ posts: [MediaPost]?, _ highlights: [Highlight]?) {
        guard let now = self.page(page.platform, page.username) else { return } // unpinned while the answer was on its way
        let at = Date.now.ms, new = posts.map(now.new) ?? []
        tell(new.map { PageChange(page, .POST, $0.id, at, after: $0.caption, picture: $0.thumbnail) } + now.changes(to: profile, posts ?? [], highlights, at: at))
        edit(page) {
            $0.note(profile, posts ?? [], highlights)
            if let posts { if $0.seen == nil { $0.visited(posts) } else { $0.fresh = new.count } }
            $0.checkedAt = at
        }
    }

    /// Of the Instagram pages in `heard` it is known already whether they have new stories.
    private func look(_ pages: [PinnedPage], _ stories: Bool, _ heard: Set<String>) async -> AppError? {
        var closed = Set<Platform>(), withoutAccount = Set<Platform>(), problem: AppError?
        for (index, page) in pages.enumerated() where !closed.contains(page.platform) && !stopped {
            checking = (index, pages.count)
            let extractor = media.of(page.platform)
            do {
                let profile = try await extractor.profile(page.username) { _ in }
                if profile.isPrivate { learn(page, profile, nil, nil); continue }
                let posts = try await extractor.page(profile, .posts, nil).posts
                looks[page.id] = (posts, nil)
                learn(page, profile, posts, try await extractor.highlightsAtHand(profile))
                if !stories || withoutAccount.contains(page.platform) || page.platform == .INSTAGRAM && heard.contains(page.username.lowercased()) { continue }
                do {
                    let told = try await extractor.page(profile, .story, nil).posts
                    looks[page.id] = (posts, told)
                    hear(page, told.last?.thumbnail) { $0.newStories(told).map(\.id) }
                } catch let error as AppError where error.kind == .LOGIN_REQUIRED || error.kind == .LOGGED_OUT {
                    withoutAccount.insert(page.platform) // posts can still be seen
                    problem = problem ?? error
                }
            } catch {
                guard let error = AppError.of(error) else { return problem }
                if error.kind == .NETWORK { return error }
                // One page that is gone says nothing about the others. Anything else would only be asked for in vain, or cost the account.
                if [.DELETED, .PRIVATE, .PARSE, .UNKNOWN, .BAD_LINK].contains(error.kind) { edit(page) { $0.checkedAt = Date.now.ms }; continue }
                closed.insert(page.platform)
                problem = problem ?? error
            }
        }
        return problem
    }

    /// Everything new on all pages, for one tap on "download".
    func news() async -> (posts: [MediaPost], problem: AppError?) {
        let waiting = all.filter { $0.fresh + $0.freshStories > 0 }
        // Looked at since without the stories, it has to be asked for them again.
        let unknown = waiting.filter { page in looks[page.id].map { page.freshStories > 0 && $0.stories == nil } ?? true }
        checking = unknown.isEmpty ? nil : (0, unknown.count)
        stopped = false
        let problem = unknown.isEmpty ? nil : await look(unknown, waiting.contains { $0.freshStories > 0 }, [])
        checking = nil
        return (all.flatMap { page in looks[page.id].map { page.new(in: $0.posts) + page.newStories($0.stories ?? []) } ?? [] }, problem)
    }

    /// The person has taken what `news` found.
    func visitAll() {
        for page in all {
            guard let look = looks[page.id] else { continue }
            if page.fresh > 0 { see(page, stories: false); edit(page) { $0.visited(look.posts) } }
            // What could not be read has not been fetched either, so it stays new.
            if page.freshStories > 0, let stories = look.stories { see(page, stories: true); edit(page) { $0.visitedStories(stories) } }
        }
    }

    /// Pages of a backup. Returns how many were new.
    func restore(_ pages: [PinnedPage], _ news: [PageChange]) -> Int {
        // The name becomes part of an address that is opened with the person's account.
        let name = Rx(#"(?!\.+$)[A-Za-z0-9_.-]{1,100}"#)
        let new = Array(pages.filter { name.fits($0.username) && page($0.platform, $0.username) == nil }.unique(\.id).prefix(PinnedPage.max - all.count))
        all += new
        tell(news.filter { change in new.contains { $0.isOf(change.platform, change.username) } })
        save()
        return new.count
    }

    private func edit(_ page: PinnedPage, _ change: (inout PinnedPage) -> Void) {
        guard let i = all.firstIndex(where: { $0.id == page.id }) else { return }
        change(&all[i])
        disk.save(all)
    }
    private func see(_ page: PinnedPage, stories: Bool) {
        for i in changes.indices where page.isOf(changes[i].platform, changes[i].username) && (changes[i].kind == .STORY) == stories { changes[i].seen = true }
        told.save(changes)
    }
    private func tell(_ new: [PageChange]) {
        let known = Set(changes.map(\.id)), added = new.filter { !known.contains($0.id) }
        guard !added.isEmpty else { return }
        changes = (added + changes).sorted { $0.at > $1.at }
        told.save(changes)
    }
    private func save() { disk.save(all); told.save(changes) }
}
