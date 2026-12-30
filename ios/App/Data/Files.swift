import AVFoundation
import CryptoKit
import Photos
import UIKit

/// What can be done with saved files.
@MainActor enum Library {
    /// The file itself, for other apps.
    static func file(_ row: DownloadTask, _ gallery: Gallery) async -> URL? {
        if let file = row.file { return file }
        guard let asset = row.assetId.flatMap({ gallery.assets[$0] }), let part = part(asset) else { return nil }
        let folder = URL.temporaryDirectory.appending(path: "share-\(row.id)"), url = folder.appending(path: FileNamer.sanitize(row.fileName ?? part.originalFilename)), options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        try? FileManager.default.removeItem(at: folder)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        do { try await PHAssetResourceManager.default().writeData(for: part, toFile: url, options: options); return url } catch { return nil }
    }
    static func files(_ rows: [DownloadTask], _ gallery: Gallery) async -> [URL] {
        var urls: [URL] = []
        for row in rows { if let url = await file(row, gallery) { urls.append(url) } }
        return urls
    }
    private static func part(_ asset: PHAsset) -> PHAssetResource? {
        let parts = PHAssetResource.assetResources(for: asset)
        return parts.first { $0.type == .photo || $0.type == .video } ?? parts.first
    }

    static func image(_ asset: PHAsset, _ side: CGFloat) async -> UIImage? {
        let options = PHImageRequestOptions()
        options.deliveryMode = .highQualityFormat
        options.isNetworkAccessAllowed = true
        return await withCheckedContinuation { done in
            PHImageManager.default().requestImage(for: asset, targetSize: CGSize(width: side, height: side), contentMode: .aspectFit, options: options) { image, _ in done.resume(returning: image) }
        }
    }

    /// True once they are gone. iOS asks the person itself.
    static func delete(_ rows: [DownloadTask], _ gallery: Gallery, _ downloads: Downloads) async -> Bool {
        let assets = rows.compactMap { $0.assetId.flatMap { gallery.assets[$0] } }
        if !assets.isEmpty { guard await gallery.delete(assets) else { return false } }
        for row in rows { if let file = row.file { try? FileManager.default.removeItem(at: file) } }
        downloads.thrown(Set(rows.map(\.id)))
        return true
    }

    /// Those of `rows` that are still on the iPhone.
    static func here(_ rows: [DownloadTask], _ gallery: Gallery) -> [DownloadTask] {
        rows.filter { row in !row.thrown && (row.assetId.map { gallery.assets[$0] != nil } ?? row.file.map { FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) } ?? false) }
    }

    /// The same for equal files. Nil for one that lies in iCloud only.
    static func fingerprint(_ row: DownloadTask, _ gallery: Gallery) async -> String? {
        if let file = row.file { return await Task.detached { (try? Data(contentsOf: file, options: .mappedIfSafe)).map { SHA256.hash(data: $0).description } }.value }
        guard let part = row.assetId.flatMap({ gallery.assets[$0] }).flatMap(part) else { return nil }
        final class Sum: @unchecked Sendable { var hash = SHA256() } // PhotoKit hands over one piece after the other
        let sum = Sum()
        return await withCheckedContinuation { done in
            PHAssetResourceManager.default().requestData(for: part, options: nil) { sum.hash.update(data: $0) } completionHandler: { error in done.resume(returning: error == nil ? sum.hash.finalize().description : nil) }
        }
    }

    /// Something new made of a saved file, saved next to it. `mark` tells it apart in its name and in the list.
    @discardableResult static func derive(_ row: DownloadTask, _ mark: String, _ type: MediaType, _ kind: FileKind, _ hub: Hub, make: (AVURLAsset, URL) async throws -> Void) async throws -> DownloadTask {
        guard let source = await file(row, hub.gallery) else { throw AppError(.DELETED) }
        let out = URL.temporaryDirectory.appending(path: "made-\(row.id).\(kind.rawValue)")
        try? FileManager.default.removeItem(at: out)
        defer { try? FileManager.default.removeItem(at: out) }
        try await make(AVURLAsset(url: source), out)
        var made = row
        // The sound has the key of a downloaded one, so that it is not fetched as well.
        made.mediaKey = type == .AUDIO ? MediaItem.key(row.platform, row.postId, row.itemIndex, .AUDIO) : "\(row.mediaKey)#\(mark)"
        (made.type, made.extractAudio, made.finishedAt, made.hidden, made.thrown) = (type, type == .AUDIO, Date.now.ms, false, false)
        made.totalBytes = (try? out.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        let saved = try await hub.saver.publish(out, kind, made, template: hub.settings.now.nameTemplate, mark: type == .AUDIO ? "" : "_" + mark)
        (made.fileName, made.outputUri) = (saved.name, saved.uri)
        hub.downloads.made(made)
        return made
    }
}
