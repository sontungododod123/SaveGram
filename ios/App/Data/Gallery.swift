import Observation
import Photos

/// Which of the saved files are still in Photos.
@MainActor @Observable final class Gallery: NSObject, PHPhotoLibraryChangeObserver {
    private(set) var assets: [String: PHAsset] = [:]
    @ObservationIgnored private var ids: [String] = []
    @ObservationIgnored private var watching = false

    static var mayLook: Bool { [.authorized, .limited].contains(PHPhotoLibrary.authorizationStatus(for: .readWrite)) }

    nonisolated static func existing(_ ids: [String]) -> Set<String> {
        guard !ids.isEmpty, [.authorized, .limited].contains(PHPhotoLibrary.authorizationStatus(for: .readWrite)) else { return [] }
        var here = Set<String>()
        PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil).enumerateObjects { asset, _, _ in here.insert(asset.localIdentifier) }
        return here
    }

    func look(for ids: [String]) async {
        self.ids = ids
        guard Self.mayLook else { assets = [:]; return }
        if !watching { watching = true; PHPhotoLibrary.shared().register(self) }
        let found = try? await off { () -> [String: PHAsset] in
            var found: [String: PHAsset] = [:]
            PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil).enumerateObjects { asset, _, _ in found[asset.localIdentifier] = asset }
            return found
        }
        if let found, ids == self.ids { assets = found }
    }

    nonisolated func photoLibraryDidChange(_ change: PHChange) { Task { @MainActor in await look(for: ids) } }

    /// iOS asks the person itself, and keeps the files under "Recently Deleted" for 30 days. False when they said no.
    func delete(_ assets: [PHAsset]) async -> Bool {
        do { try await PHPhotoLibrary.shared().performChanges { PHAssetChangeRequest.deleteAssets(assets as NSArray) }; return true } catch { return false }
    }
    func like(_ asset: PHAsset, _ on: Bool) async { await like([asset], on) }
    func like(_ assets: [PHAsset], _ on: Bool) async { try? await PHPhotoLibrary.shared().performChanges { for asset in assets { PHAssetChangeRequest(for: asset).isFavorite = on } } }
}
