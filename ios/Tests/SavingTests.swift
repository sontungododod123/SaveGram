import AVFoundation
import Photos
import XCTest
@testable import SaveGram

/// The way from a finished transfer into Photos, with real files. The simulator has been given access to Photos beforehand.
@MainActor final class SavingTests: XCTestCase {
    private func folder() -> URL { let url = URL.temporaryDirectory.appending(path: UUID().uuidString); try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true); return url }

    private func queue(_ media: Media? = nil) -> Downloads {
        let settings = Settings(), accounts = Accounts([]), jar = Jar(accounts), gate = Gate(settings, store: UserDefaults(suiteName: UUID().uuidString)!)
        gate.pace = 0
        return Downloads(media ?? Media(Http(jar), WebHost(accounts, jar), gate, accounts, jar, settings), settings, Saver(), Fetcher(background: false), jar, disk: Disk("downloads.json", folder: folder()))
    }
    private func item(_ id: String, _ type: MediaType, _ index: Int = 0, audio: String? = nil) -> MediaItem {
        MediaItem(platform: .INSTAGRAM, postId: id, index: index, username: "nasa", type: type, variants: [Variant(url: "https://localhost/never", width: 64, height: 64, audioURL: audio)], sourceURL: "https://www.instagram.com/p/\(id)/", takenAt: 1_700_000_000)
    }
    private func finish(_ downloads: Downloads, _ seconds: Double = 40) async {
        let end = Date.now + seconds
        while downloads.active.contains(where: { $0.status != .FAILED }), .now < end { try? await Task.sleep(for: .milliseconds(100)) }
    }
    /// Puts the file of the first row where a transfer would have left it, as that is where the queue looks first.
    private func place(_ data: Data, _ part: String, _ downloads: Downloads) throws { try data.write(to: Fetcher.done("\(downloads.tasks[0].id).\(part)")) }

    private func picture() -> Data { UIGraphicsImageRenderer(size: CGSize(width: 64, height: 64)).jpegData(withCompressionQuality: 0.9) { UIColor.purple.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 64, height: 64)) } }

    private func film() async throws -> URL {
        let url = folder().appending(path: "film.mp4"), writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: 128, AVVideoHeightKey: 128])
        let frames = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: nil)
        writer.add(input)
        writer.startWriting()
        writer.startSession(atSourceTime: .zero)
        for i in 0..<30 {
            var buffer: CVPixelBuffer?
            CVPixelBufferCreate(nil, 128, 128, kCVPixelFormatType_32BGRA, nil, &buffer)
            while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(5)) }
            frames.append(buffer!, withPresentationTime: CMTime(value: CMTimeValue(i), timescale: 30))
        }
        input.markAsFinished()
        await writer.finishWriting()
        return url
    }
    private func sound() throws -> URL {
        let url = folder().appending(path: "sound.m4a"), format = AVAudioFormat(standardFormatWithSampleRate: 44_100, channels: 1)!
        let file = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 1])
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 44_100)!
        buffer.frameLength = 44_100
        for i in 0..<44_100 { buffer.floatChannelData![0][i] = sinf(Float(i) * 0.06) * 0.3 }
        try file.write(from: buffer)
        return url
    }

    func testPictureGoesToPhotos() async throws {
        let downloads = queue(), id = UUID().uuidString
        XCTAssertEqual(downloads.begin(downloads.plan([MediaPost(platform: .INSTAGRAM, id: id, username: "nasa", sourceURL: "", items: [item(id, .IMAGE)])])), 1)
        try place(picture(), "part", downloads)
        await downloads.start()
        await finish(downloads)
        let row = try XCTUnwrap(downloads.tasks.first)
        XCTAssertEqual(row.status, .DONE, "\(String(describing: row.error))")
        let asset = try XCTUnwrap(PHAsset.fetchAssets(withLocalIdentifiers: [try XCTUnwrap(row.assetId)], options: nil).firstObject)
        XCTAssertEqual(asset.creationDate?.timeIntervalSince1970, 1_700_000_000)
        XCTAssertEqual(PHAssetResource.assetResources(for: asset).first?.originalFilename, row.fileName)
        XCTAssertFalse(FileManager.default.fileExists(atPath: Fetcher.done("\(row.id).part").path(percentEncoded: false)))
        // Known from now on, also after the app was closed.
        XCTAssertEqual(downloads.enqueue([DownloadTask(item(id, .IMAGE), nil)]), 0)
        // In the one album for all.
        let options = PHFetchOptions()
        options.predicate = NSPredicate(format: "title = %@", Saver.album)
        let album = try XCTUnwrap(PHAssetCollection.fetchAssetCollections(with: .album, subtype: .albumRegular, options: options).firstObject)
        XCTAssertTrue(PHAsset.fetchAssets(in: album, options: nil).contains(asset))
    }

    func testSoundAndPictureAreJoined() async throws {
        let downloads = queue(), id = UUID().uuidString, film = try await film(), sound = try sound()
        downloads.enqueue([DownloadTask(item(id, .VIDEO, audio: "https://localhost/never"), item(id, .VIDEO, audio: "https://localhost/never").variants[0])])
        try place(Data(contentsOf: film), "part", downloads)
        try place(Data(contentsOf: sound), "sound", downloads)
        await downloads.start()
        await finish(downloads)
        let row = try XCTUnwrap(downloads.tasks.first)
        XCTAssertEqual(row.status, .DONE, "\(String(describing: row.error))")
        let asset = try XCTUnwrap(PHAsset.fetchAssets(withLocalIdentifiers: [try XCTUnwrap(row.assetId)], options: nil).firstObject)
        XCTAssertEqual(asset.mediaType, .video)
        XCTAssertEqual(asset.duration, 1, accuracy: 0.15)

        // And the sound comes out of it again.
        let mixed = folder().appending(path: "mixed.mp4"), out = folder().appending(path: "out.m4a")
        try await Saver.join(film, sound, to: mixed)
        try await Saver.sound(of: AVURLAsset(url: mixed), to: out)
        XCTAssertEqual(FileKind.of(out, .AUDIO), .m4a)

        // A part of it has both, is as long as was asked for, and can be looked at from its first moment on.
        let part = folder().appending(path: "part.mp4"), shot = folder().appending(path: "shot.jpg"), quiet = folder().appending(path: "quiet.mp4")
        try await Saver.cut(AVURLAsset(url: mixed), 0.3...0.8, to: part)
        let length = try await AVURLAsset(url: part).load(.duration).seconds, tracks = try await AVURLAsset(url: part).load(.tracks).map(\.mediaType)
        XCTAssertEqual(length, 0.5, accuracy: 0.1)
        XCTAssertEqual(Set(tracks), [.video, .audio])
        try await Saver.frame(of: AVURLAsset(url: part), at: 0, to: shot)
        XCTAssertEqual(FileKind.of(shot, .IMAGE), .jpg)
        try await Saver.silent(AVURLAsset(url: mixed), to: quiet)
        let left = try await AVURLAsset(url: quiet).load(.tracks).map(\.mediaType)
        XCTAssertEqual(left, [.video])
        do { try await Saver.sound(of: AVURLAsset(url: film), to: out); XCTFail("silent film has no sound") } catch { XCTAssertEqual((error as? AppError)?.kind, .NO_AUDIO) }
    }

    func testErrorPageIsNotSaved() async throws {
        let downloads = queue()
        downloads.enqueue([DownloadTask(item("x", .IMAGE), item("x", .IMAGE).variants[0])])
        try place(Data("<html>nope</html>".utf8), "part", downloads)
        await downloads.start()
        await finish(downloads)
        XCTAssertEqual(downloads.tasks.first?.status, .FAILED)
        XCTAssertEqual(downloads.tasks.first?.error, .PARSE)
        XCTAssertFalse(downloads.saved.contains(item("x", .IMAGE).key))
    }

    /// The transfer that goes on in the background, from the project's own server.
    func testBackgroundTransfer() async throws {
        let request = URLRequest(url: URL(string: "https://raw.githubusercontent.com/sontungododod123/SaveGram/main/README.md")!), fetcher = Hub.shared.fetcher
        let file = try await fetcher.fetch(request, as: "test.part")
        defer { try? FileManager.default.removeItem(at: file) }
        XCTAssertTrue(try String(contentsOf: file, encoding: .utf8).contains("SaveGram"))
        do { _ = try await fetcher.fetch(URLRequest(url: URL(string: "https://raw.githubusercontent.com/sontungododod123/SaveGram/main/none")!), as: "none.part"); XCTFail("404 is no file") } catch { XCTAssertEqual((error as? HttpStatus)?.code, 404) }
    }

    /// The queue of the app itself, which nobody but the app may start: from the tap to the video in Photos.
    func testAppDownloadsByItself() async throws {
        let downloads = Hub.shared.downloads, id = UUID().uuidString
        var video = item(id, .VIDEO)
        video.variants = [Variant(url: "https://raw.githubusercontent.com/sontungododod123/SaveGram/main/ios/Tests/film.mp4", width: 320, height: 240)]
        XCTAssertEqual(downloads.begin(downloads.plan([MediaPost(platform: .INSTAGRAM, id: id, username: "nasa", sourceURL: "", items: [video])])), 1)
        let end = Date.now + 120
        while downloads.tasks.contains(where: { $0.mediaKey == video.key && [.QUEUED, .RUNNING].contains($0.status) }), .now < end { try await Task.sleep(for: .milliseconds(100)) }
        let row = try XCTUnwrap(downloads.tasks.first { $0.mediaKey == video.key })
        XCTAssertEqual(row.status, .DONE, "\(String(describing: row.error))")
        XCTAssertEqual(PHAsset.fetchAssets(withLocalIdentifiers: [try XCTUnwrap(row.assetId)], options: nil).firstObject?.mediaType, .video)
    }

    func testPauseAndRemove() async throws {
        let downloads = queue()
        downloads.enqueue([DownloadTask(item("a", .IMAGE), nil), DownloadTask(item("b", .VIDEO), nil)])
        downloads.pauseAll()
        XCTAssertEqual(downloads.tasks.map(\.status), [.PAUSED, .PAUSED])
        let ids = downloads.tasks.map(\.id)
        downloads.remove(ids[0])
        XCTAssertEqual(downloads.tasks.map(\.id), [ids[1]])
        downloads.removeAll()
        XCTAssertTrue(downloads.active.isEmpty)
        // The next one must not take over what a removed one has left of its file.
        downloads.enqueue([DownloadTask(item("c", .IMAGE), nil)])
        XCTAssertGreaterThan(downloads.tasks[0].id, ids[1])
    }

    /// What the download buttons show, and that they start again what stands still.
    func testButtonsKnowWhatIsOnItsWay() {
        let downloads = queue(), one = item("a", .IMAGE), two = item("a", .VIDEO, 1)
        XCTAssertNil(downloads.going([one]))
        downloads.enqueue([DownloadTask(one, nil)])
        XCTAssertEqual(downloads.going([one]), 0)
        XCTAssertNil(downloads.going([one, two]), "the second one can still be asked for")
        var whole = one
        (whole.index, whole.files) = (MediaItem.wholePost, 2)
        XCTAssertEqual(downloads.going([whole]), 0)
        downloads.pauseAll()
        XCTAssertNil(downloads.going([one]))
        XCTAssertEqual(downloads.enqueue([DownloadTask(one, nil), DownloadTask(two, nil)]), 2)
        XCTAssertEqual(downloads.tasks.map(\.status), [.QUEUED, .QUEUED])
        XCTAssertEqual(downloads.enqueue([DownloadTask(one, nil)]), 0)
    }

    func testPlanSkipsWhatIsSaved() {
        let downloads = queue(), one = item("a", .IMAGE), two = item("a", .VIDEO, 1)
        var saved = DownloadTask(one, nil)
        saved.status = .DONE
        XCTAssertEqual(downloads.restore([saved]), 1)
        let plan = downloads.plan([MediaPost(platform: .INSTAGRAM, id: "a", username: "nasa", sourceURL: "", items: [one, two])])
        XCTAssertEqual(plan.new.map(\.mediaKey), [two.key])
        // Came from a backup, so its file is not on this phone.
        XCTAssertEqual(plan.again.map(\.mediaKey), [one.key])
        XCTAssertEqual(downloads.begin(plan, again: true), 2)
    }

    func testBackupKeepsLoginsLocked() throws {
        let sealed = try Backup.seal(Data("phiên".utf8), "mật khẩu dài")
        XCTAssertEqual(try Backup.unseal(sealed, "mật khẩu dài".decomposedStringWithCanonicalMapping), Data("phiên".utf8))
        XCTAssertThrowsError(try Backup.unseal(sealed, "mật khẩu sai")) { XCTAssertEqual(($0 as? Backup.NeedsPassword)?.wrong, true) }
    }

    func testPagesTellWhatIsNew() {
        let old = Profile(platform: .INSTAGRAM, id: "1", username: "nasa", name: "NASA", bio: "cũ")
        func post(_ id: String, _ at: Int) -> MediaPost { MediaPost(platform: .INSTAGRAM, id: id, username: "nasa", takenAt: at, sourceURL: "", items: []) }
        var page = PinnedPage("nasa", old)
        page.note(old, [post("1", 10)], nil)
        page.visited([post("1", 10)])
        XCTAssertEqual(page.new(in: [post("2", 20), post("1", 10), post("0", 5)]).map(\.id), ["2"])
        var now = old
        now.bio = "mới"
        XCTAssertEqual(page.changes(to: now, [], nil, at: 1).map(\.kind), [.BIO])
        XCTAssertTrue(page.changes(to: old, [], nil, at: 1).isEmpty)
    }
}
