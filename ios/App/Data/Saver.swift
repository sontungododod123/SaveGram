import AVFoundation
import Photos
import UIKit

/// Puts finished files into Photos, in one album for all, and sound into the folder of the app.
@MainActor final class Saver {
    static var album: String { let name = Hub.shared.settings.now.folder.trimmingCharacters(in: .whitespacesAndNewlines); return name.isEmpty ? "SaveGram" : name }

    static func access() async -> PHAuthorizationStatus {
        let now = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        return now == .notDetermined ? await PHPhotoLibrary.requestAuthorization(for: .readWrite) : now
    }

    /// Takes `file` along. Returns the name and where it is.
    func publish(_ file: URL, _ kind: FileKind, _ task: DownloadTask, template: String, mark: String = "") async throws -> (name: String, uri: String) {
        let base = FileNamer.name(template, platform: task.platform, username: task.username, takenAt: task.takenAt, id: task.postId, index: task.itemIndex) + mark
        // All files of a post are from the same second. One apart, Photos shows them in their order.
        let date = task.takenAt > 0 ? Date(timeIntervalSince1970: TimeInterval(task.takenAt - max(0, task.itemIndex))) : nil
        if task.type == .AUDIO { return try keep(file, base, kind.rawValue) }
        let name = "\(base).\(kind.rawValue)"
        do { return (name, "ph:" + (try await add(file, name, task.type, date))) } catch {
            // Photos does not take every picture the platforms serve.
            guard task.type == .IMAGE, (error as? AppError) == nil, let data = UIImage(contentsOfFile: file.path(percentEncoded: false))?.jpegData(compressionQuality: 0.95) else { throw error }
            let jpeg = file.deletingPathExtension().appendingPathExtension("made.jpg")
            try data.write(to: jpeg)
            defer { try? FileManager.default.removeItem(at: jpeg) }
            return ("\(base).jpg", "ph:" + (try await add(jpeg, "\(base).jpg", .IMAGE, date)))
        }
    }

    private func keep(_ file: URL, _ base: String, _ ending: String) throws -> (name: String, uri: String) {
        var name = "\(base).\(ending)", number = 2
        while FileManager.default.fileExists(atPath: URL.documentsDirectory.appending(path: name).path(percentEncoded: false)) { name = "\(base)_\(number).\(ending)"; number += 1 }
        try FileManager.default.copyItem(at: file, to: .documentsDirectory.appending(path: name))
        return (name, "file:" + name)
    }

    /// Returns the identifier of the new picture or video.
    func add(_ file: URL, _ name: String, _ type: MediaType, _ date: Date?) async throws -> String {
        let access = await Self.access()
        guard access == .authorized || access == .limited else { throw AppError(.STORAGE, "no access to Photos") }
        // An album can only be looked for with full access. Without it the files are in Photos all the same.
        let album = access == .authorized ? try await Self.findAlbum() : nil
        var id = ""
        try await PHPhotoLibrary.shared().performChanges {
            let request = PHAssetCreationRequest.forAsset(), options = PHAssetResourceCreationOptions()
            options.originalFilename = name
            request.addResource(with: type == .VIDEO ? .video : .photo, fileURL: file, options: options)
            if let date { request.creationDate = date }
            guard let made = request.placeholderForCreatedAsset else { return }
            id = made.localIdentifier
            if let album { PHAssetCollectionChangeRequest(for: album)?.addAssets([made] as NSArray) }
        }
        guard !id.isEmpty else { throw AppError(.STORAGE, "Photos gave no identifier") }
        return id
    }

    private static func findAlbum() async throws -> PHAssetCollection? {
        let album = Self.album
        func find() -> PHAssetCollection? {
            let options = PHFetchOptions()
            options.predicate = NSPredicate(format: "title = %@", album)
            return PHAssetCollection.fetchAssetCollections(with: .album, subtype: .albumRegular, options: options).firstObject
        }
        if let known = find() { return known }
        try? await PHPhotoLibrary.shared().performChanges { PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: album) }
        return find()
    }

    // MARK: Without encoding anything again

    static func join(_ video: URL, _ sound: URL, to out: URL) async throws {
        try await export([(AVURLAsset(url: video), .video), (AVURLAsset(url: sound), .audio)], .mp4, out)
    }
    static func sound(of video: AVAsset, to out: URL) async throws { try await export([(video, .audio)], .m4a, out) }
    static func silent(_ video: AVAsset, to out: URL) async throws { try await export([(video, .video)], .mp4, out) }

    /// The part between two times. It begins exactly there: what a decoder needs from before comes along, marked as not to be shown.
    static func cut(_ video: AVAsset, _ part: ClosedRange<Double>, to out: URL) async throws {
        let sound = try await video.loadTracks(withMediaType: .audio).isEmpty ? [] : [(video, AVMediaType.audio)]
        try await export([(video, .video)] + sound, .mp4, out, part: CMTimeRange(start: CMTime(seconds: part.lowerBound, preferredTimescale: 600), end: CMTime(seconds: part.upperBound, preferredTimescale: 600)))
    }

    /// What the video shows at a time, as a picture.
    static func frame(of video: AVAsset, at seconds: Double, to out: URL) async throws {
        let maker = AVAssetImageGenerator(asset: video)
        maker.appliesPreferredTrackTransform = true
        (maker.requestedTimeToleranceBefore, maker.requestedTimeToleranceAfter) = (CMTime(value: 1, timescale: 10), .zero)
        guard let data = UIImage(cgImage: try await maker.image(at: CMTime(seconds: seconds, preferredTimescale: 600)).image).jpegData(compressionQuality: 0.95) else { throw AppError(.UNKNOWN) }
        try data.write(to: out)
    }

    private static func export(_ parts: [(AVAsset, AVMediaType)], _ type: AVFileType, _ out: URL, part: CMTimeRange? = nil) async throws {
        let mix = AVMutableComposition()
        var length = CMTime.positiveInfinity
        for (asset, kind) in parts {
            guard let track = try await asset.loadTracks(withMediaType: kind).first else { throw AppError(kind == .audio ? .NO_AUDIO : .PARSE) }
            var range = try await track.load(.timeRange)
            if let part { range = range.intersection(part) }
            guard let copy = mix.addMutableTrack(withMediaType: kind, preferredTrackID: kCMPersistentTrackID_Invalid) else { throw AppError(.UNKNOWN) }
            length = min(length, range.duration)
            try copy.insertTimeRange(CMTimeRange(start: range.start, duration: length), of: track, at: .zero)
            if kind == .video { copy.preferredTransform = try await track.load(.preferredTransform) }
        }
        try? FileManager.default.removeItem(at: out)
        guard let export = AVAssetExportSession(asset: mix, presetName: AVAssetExportPresetPassthrough) else { throw AppError(.UNKNOWN) }
        export.outputURL = out
        export.outputFileType = type
        await export.export()
        guard export.status == .completed else { throw export.error ?? AppError(.UNKNOWN, "export") }
    }
}
