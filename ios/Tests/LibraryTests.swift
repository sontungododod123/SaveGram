import XCTest
@testable import SaveGram

/// What the library counts, groups and looks back at.
@MainActor final class LibraryTests: XCTestCase {
    private var calendar: Calendar = { var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: "Asia/Ho_Chi_Minh")!; return calendar }()
    private func day(_ year: Int, _ month: Int, _ day: Int) -> Date { calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 23, minute: 30))! }

    private func row(_ n: Int, _ date: Date, _ name: String = "nasa", _ caption: String = "", _ type: MediaType = .IMAGE, post: String? = nil, size: Int = 10) -> DownloadTask {
        var row = DownloadTask(MediaItem(platform: .TIKTOK, postId: post ?? "p\(n)", index: 0, username: name, type: type, variants: [], sourceURL: "", caption: caption), nil)
        (row.id, row.status, row.finishedAt, row.totalBytes, row.outputUri) = (n, .DONE, date.ms, size, "ph:\(n)")
        return row
    }

    func testPeriod() {
        func at(_ y: Int, _ m: Int, _ d: Int) -> String { Period.at(day(y, m, d), calendar).key }
        XCTAssertEqual([at(2026, 11, 5), at(2026, 12, 23), at(2027, 1, 20), at(2027, 1, 21), at(2027, 3, 31)], ["2026-10-01", "2026", "2026", "2026-12-01", "2027-02-01"])
        XCTAssertEqual(Period.at(day(2027, 3, 31), calendar).steps, 28)
    }

    func testRecap() throws {
        // Six files of one post have its caption six times, which is one meeting with the hashtag.
        let rows = (0..<6).map { row($0, day(2026, 3, 31), "Lan", "#Bien #bien", post: "album") } + (0..<4).map { row(10 + $0, day(2026, 12, 31), $0 == 0 ? "lan" : "minh", "#nui", $0 == 3 ? .AUDIO : .VIDEO) }
        let year = Period.at(day(2026, 12, 20), calendar), recap = try XCTUnwrap(Recap(rows + [row(99, day(2025, 12, 31))], year) { $0.id == 2 })
        XCTAssertEqual(recap.pages.map { "\($0.username) \($0.files)" }, ["Lan 7", "minh 3"])
        XCTAssertEqual([recap.steps[2], recap.steps[11], recap.best, recap.bytes], [6, 4, 2, 100])
        XCTAssertEqual(recap.hashtags.map { "\($0.name) \($0.posts)" }, ["#nui 4", "#bien 1"])
        XCTAssertEqual(recap.pictures.first?.id, 2)
        XCTAssertEqual(recap.pictures.count, 9) // a sound cannot be looked at
        XCTAssertNil(Recap(Array(rows.dropLast()), year))
    }

    /// What is listed here is about to be deleted, so one of each kind always has to stay.
    func testOldestTwinStays() async {
        func file(_ id: Int, _ size: Int, _ at: Int) -> DownloadTask { row(id, Date(ms: at), size: size) }
        let content = [1: "a", 2: "a", 3: "a", 4: "b", 5: "c"]
        var asked: [Int] = []
        let found = await twins([file(1, 5, 30), file(2, 5, 10), file(3, 5, 20), file(4, 5, 5), file(5, 7, 1), file(6, 9, 1), file(7, 9, 2), file(8, 0, 1), file(9, 0, 2)]) { asked.append($0.id); return content[$0.id] }
        XCTAssertEqual(found.map(\.id), [3, 1])
        XCTAssertFalse(asked.contains(5) || asked.contains(8), "only files with an equal size are read")
    }

    func testShelvesAndSearch() {
        let rows = [row(3, day(2026, 12, 2), "Nasa", "Đẹp quá #VuTru", size: 5), row(2, day(2026, 11, 3), "natgeo", size: 50), row(1, day(2026, 11, 1), "nasa", size: 20)]
        XCTAssertEqual(shelves(rows, .page, calendar).map { "\($0.title) \($0.files.count) \($0.bytes)" }, ["@Nasa 2 25", "@natgeo 1 50"])
        XCTAssertEqual(shelves(rows, .month, calendar).map { "\($0.title): \($0.files.count)" }, ["Tháng 12, 2026: 1", "Tháng 11, 2026: 2"])
        XCTAssertEqual(shelves(rows, .size, calendar)[0].files.map(\.id), [2, 1, 3])
        XCTAssertEqual(["dep", "#vutru", "@nat", "x"].map { word in rows.filter { $0.has(word) }.map(\.id) }, [[3], [3], [2], []])
    }

    func testFeedKeepsPostsTogether() {
        var second = row(2, day(2026, 1, 1), post: "a"), sound = row(3, day(2026, 1, 1), "nasa", "", .AUDIO, post: "a")
        second.itemIndex = 1; sound.itemIndex = 9
        let posts = FeedView.posts([second, row(4, day(2026, 1, 1), post: "b"), sound, row(1, day(2026, 1, 1), post: "a"), row(5, day(2026, 1, 1), "nasa", "", .AUDIO, post: "c")])
        XCTAssertEqual(posts.map { $0.files.map(\.id) }, [[1, 2], [4]])
        XCTAssertEqual(posts[0].sound?.id, 3)
    }

    func testDifferenceNamesTheNewWords() {
        let words = difference("Mở cửa 7h đến 22h", "Mở cửa 8h đến 22h mỗi ngày")
        XCTAssertEqual(words.gone.filter { $0.new }.map { $0.word }, ["7h"])
        XCTAssertEqual(words.come.filter { $0.new }.map { $0.word }, ["8h", "mỗi", "ngày"])
    }

    func testDatesFilterIncludesBothDays() {
        func post(_ id: String, _ date: Date) -> MediaPost { MediaPost(platform: .TIKTOK, id: id, username: "nasa", takenAt: Int(date.timeIntervalSince1970), sourceURL: "", items: []) }
        let here = Calendar.here, today = here.startOfDay(for: .now), posts = [post("new", today + 3600), post("edge", today - 86_400 * 2 + 60), post("old", today - 86_400 * 5)]
        XCTAssertEqual(Filter(from: today - 86_400 * 2 + 7200, to: .now).apply(posts, saved: []).map(\.id), ["new", "edge"])
        XCTAssertEqual(Filter(to: today - 86_400).apply(posts, saved: []).map(\.id), ["edge", "old"])
    }

    func testBackupFromAndroidBringsTheNewSettings() {
        let read = AppSettings.read(["folder": "Của tôi", "feedAuto": true, "cells": 9, "recapSeen": "2026", "curtain": false, "newsSeen": 27])
        XCTAssertEqual([read.folder, read.recapSeen, "\(read.feedAuto)", "\(read.cells)", "\(read.curtain)"], ["Của tôi", "2026", "true", "3", "false"])
    }
}
