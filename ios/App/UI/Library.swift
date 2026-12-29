import AVKit
import Photos
import QuickLook
import SwiftUI

/// Everything the app has saved that is still on the iPhone.
struct LibraryView: View {
    @Environment(Downloads.self) private var downloads
    @Environment(Gallery.self) private var gallery
    @Environment(Router.self) private var router
    @Environment(\.accent) private var accent
    @State private var type: MediaType?
    @State private var platform: Platform?
    @State private var liked = false
    @State private var text = ""
    @State private var picking = false
    @State private var picked = Set<Int>()
    @State private var open: Int?
    @State private var listen: URL?
    @State private var sharing: Shared?
    @State private var busy = false
    struct Shared: Identifiable { let id = UUID(); var urls: [URL] }

    private var rows: [DownloadTask] {
        let words = text.trimmingCharacters(in: .whitespaces).plain
        return downloads.history.filter { row in
            !row.thrown && (type == nil || row.type == type) && (platform == nil || row.platform == platform)
                && (words.isEmpty || row.username.plain.has(words) || row.caption.plain.has(words))
                && (row.assetId.map { gallery.assets[$0].map { !liked || $0.isFavorite } ?? false } ?? (!liked && row.file.map { FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) } ?? false))
        }
    }

    var body: some View {
        let rows = rows, pictures = rows.filter { $0.type != .AUDIO }, sounds = rows.filter { $0.type == .AUDIO }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                filters
                if PHPhotoLibrary.authorizationStatus(for: .readWrite) == .limited {
                    Text("App chỉ được xem một phần thư viện Ảnh, nên file cũ có thể không hiện ở đây.").font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 20)
                }
                if !sounds.isEmpty {
                    VStack(spacing: 0) { ForEach(sounds) { row in SoundRow(row: row, picked: picking ? picked.contains(row.id) : nil) { picking ? toggle(row) : (listen = row.file) } } }
                }
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 3), spacing: 2) {
                    ForEach(pictures) { row in cell(row) }
                }
            }
            .padding(.top, 4)
        }
        .overlay { if rows.isEmpty { empty } }
        .navigationTitle("Thư viện").searchable(text: $text, prompt: "Tên người đăng hoặc caption")
        .toolbar {
            if !rows.isEmpty || picking {
                ToolbarItem(placement: .topBarTrailing) { Button(picking ? "Xong" : "Chọn") { withAnimation { picking.toggle(); picked = [] } } }
            }
        }
        .toolbar(picking ? .hidden : .automatic, for: .tabBar)
        .safeAreaInset(edge: .bottom) { if picking { actions(rows) } }
        .task(id: downloads.history.count) { await gallery.look(for: downloads.history.compactMap(\.assetId)) }
        .fullScreenCover(item: Binding { open.map { Opened(id: $0) } } set: { open = $0?.id }) { one in
            AssetPager(rows: pictures, start: one.id)
        }
        .quickLookPreview($listen)
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
    }
    private struct Opened: Identifiable { var id: Int }

    private var filters: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Chip(title: "Ảnh", symbol: "photo", on: type == .IMAGE) { type = type == .IMAGE ? nil : .IMAGE }
                Chip(title: "Video", symbol: "video.fill", on: type == .VIDEO) { type = type == .VIDEO ? nil : .VIDEO }
                Chip(title: "Âm thanh", symbol: "waveform", on: type == .AUDIO) { type = type == .AUDIO ? nil : .AUDIO }
                Chip(title: "Yêu thích", symbol: "heart.fill", on: liked) { liked.toggle() }
                ForEach(Platform.allCases) { one in Chip(title: one.label, symbol: one.symbol, on: platform == one) { platform = platform == one ? nil : one } }
            }
            .padding(.horizontal, 16)
        }
    }

    private func toggle(_ row: DownloadTask) { if picked.remove(row.id) == nil { picked.insert(row.id) } }

    private func cell(_ row: DownloadTask) -> some View {
        let on = picked.contains(row.id), asset = row.assetId.flatMap { gallery.assets[$0] }
        return Button { picking ? toggle(row) : (open = row.id) } label: {
            Saved(asset: asset).aspectRatio(1, contentMode: .fit)
                .overlay(alignment: .bottomTrailing) { if let asset, asset.mediaType == .video { Length(seconds: Int(asset.duration.rounded())).padding(6) } }
                .overlay(alignment: .bottomLeading) { if asset?.isFavorite == true { Image(systemName: "heart.fill").font(.footnote).foregroundStyle(Paint.heart).shadow(radius: 2).padding(8) } }
                .overlay { if on { Rectangle().fill(accent.field.base.opacity(0.35)) } }
                .overlay(alignment: .topLeading) { if picking { Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette).foregroundStyle(.white, on ? accent.field.base : .black.opacity(0.25)).padding(6) } }
        }
        .buttonStyle(Press()).accessibilityLabel("\(row.type == .VIDEO ? "Video" : "Ảnh") của \(row.username)").accessibilityAddTraits(on ? .isSelected : [])
    }

    private var empty: some View {
        let none = downloads.history.isEmpty
        return ContentUnavailableView {
            Label(none ? "Chưa tải gì" : "Không có file nào khớp", systemImage: none ? "square.stack" : "line.3.horizontal.decrease.circle")
        } description: { Text(none ? "Ảnh và video bạn tải sẽ hiện ở đây, và nằm trong album SaveGram của app Ảnh." : "Có thể file đã bị xoá khỏi app Ảnh.") } actions: {
            if none { Button("Dán link đầu tiên") { router.tab = .home }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule) }
        }
    }

    private func actions(_ rows: [DownloadTask]) -> some View {
        let mine = rows.filter { picked.contains($0.id) }
        return HStack(spacing: 10) {
            BigButton(title: mine.isEmpty ? "Chưa chọn file nào" : "Chia sẻ \(mine.count) file", symbol: "square.and.arrow.up", busy: busy) {
                Task { busy = true; let urls = await files(mine); busy = false; if urls.isEmpty { router.say("Không đọc được file", "exclamationmark.triangle.fill", bad: true) } else { sharing = Shared(urls: urls) } }
            }
            Button { Task { if await delete(mine) { picking = false; picked = [] } } } label: { Image(systemName: "trash").font(.headline).foregroundStyle(.red).frame(width: 52, height: 52).background(Paint.quiet, in: .circle) }.buttonStyle(Press()).accessibilityLabel("Xoá")
        }
        .disabled(mine.isEmpty).opacity(mine.isEmpty ? 0.5 : 1).padding(.horizontal, 16).padding(.vertical, 10).background(.bar)
    }

    private func files(_ rows: [DownloadTask]) async -> [URL] {
        var urls: [URL] = []
        for row in rows { if let url = await Library.file(row, gallery) { urls.append(url) } }
        return urls
    }
    private func delete(_ rows: [DownloadTask]) async -> Bool { await Library.delete(rows, gallery, downloads) }
}

@MainActor enum Library {
    /// The file itself, for other apps.
    static func file(_ row: DownloadTask, _ gallery: Gallery) async -> URL? {
        if let file = row.file { return file }
        guard let asset = row.assetId.flatMap({ gallery.assets[$0] }) else { return nil }
        let parts = PHAssetResource.assetResources(for: asset)
        guard let part = parts.first(where: { $0.type == .photo || $0.type == .video }) ?? parts.first else { return nil }
        let folder = URL.temporaryDirectory.appending(path: "share-\(row.id)"), url = folder.appending(path: FileNamer.sanitize(row.fileName ?? part.originalFilename)), options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        try? FileManager.default.removeItem(at: folder)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        do { try await PHAssetResourceManager.default().writeData(for: part, toFile: url, options: options); return url } catch { return nil }
    }

    static func delete(_ rows: [DownloadTask], _ gallery: Gallery, _ downloads: Downloads) async -> Bool {
        let assets = rows.compactMap { $0.assetId.flatMap { gallery.assets[$0] } }
        if !assets.isEmpty { guard await gallery.delete(assets) else { return false } }
        for row in rows { if let file = row.file { try? FileManager.default.removeItem(at: file) } }
        downloads.thrown(Set(rows.map(\.id)))
        return true
    }
}

private struct SoundRow: View {
    let row: DownloadTask
    let picked: Bool?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: "waveform").font(.headline).foregroundStyle(.white).frame(width: 46, height: 46).background(row.platform.field.base, in: .rect(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 2) { Text(row.caption.isEmpty ? "@" + row.username : row.caption).font(.headline).lineLimit(1); Text("@\(row.username), \(Say.size(row.totalBytes))").font(.footnote).foregroundStyle(.secondary) }
                Spacer()
                Image(systemName: picked == nil ? "play.fill" : picked == true ? "checkmark.circle.fill" : "circle").foregroundStyle(.tint)
            }
            .padding(.horizontal, 20).padding(.vertical, 8).contentShape(.rect)
        }
        .buttonStyle(Press())
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    let urls: [URL]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: urls, applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

/// Saved pictures and videos in full.
struct AssetPager: View {
    let rows: [DownloadTask]
    let start: Int
    @Environment(\.dismiss) private var dismiss
    @Environment(Gallery.self) private var gallery
    @Environment(Downloads.self) private var downloads
    @Environment(Router.self) private var router
    @State private var at: Int?
    @State private var bare = false
    @State private var sharing: LibraryView.Shared?
    @State private var pull: CGFloat = 0

    var body: some View {
        // What is deleted here leaves the pages, too.
        let left = rows.filter { $0.assetId.map { gallery.assets[$0] != nil } ?? false }, row = left.first { $0.id == at }
        ZStack {
            Color.black.opacity(fade(500, 0.6)).ignoresSafeArea()
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 0) {
                    ForEach(left) { one in
                        AssetPage(asset: one.assetId.flatMap { gallery.assets[$0] }, front: one.id == at).containerRelativeFrame([.horizontal, .vertical]).onTapGesture { withAnimation(.easeOut(duration: 0.2)) { bare.toggle() } }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging).scrollPosition(id: $at).ignoresSafeArea().offset(y: pull)
            if let row, !bare { chrome(row).opacity(fade(120, 1)) }
        }
        .simultaneousGesture(DragGesture(minimumDistance: 24).onChanged { if abs($0.translation.height) > abs($0.translation.width) * 1.5 || pull > 0 { pull = max(0, $0.translation.height) } }
            .onEnded { drag in if pull > 120 { dismiss() } else { withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { pull = 0 } } })
        .preferredColorScheme(.dark).statusBarHidden(bare).presentationBackground(.clear)
        .onAppear { if at == nil { at = start }; try? AVAudioSession.sharedInstance().setCategory(.playback) }
        .onChange(of: left.count) { _, count in if count == 0 { dismiss() } else if !left.contains(where: { $0.id == at }) { at = left.first?.id } }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
    }

    /// From 1 down to `1 - most` as the page is pulled away.
    private func fade(_ distance: Double, _ most: Double) -> Double { 1.0 - min(most, abs(Double(pull)) / distance) }

    private func chrome(_ row: DownloadTask) -> some View {
        let asset = row.assetId.flatMap { gallery.assets[$0] }
        return VStack {
            HStack(spacing: 12) {
                button("xmark", "Đóng") { dismiss() }
                VStack(alignment: .leading, spacing: 1) { Text("@" + row.username).font(.headline).lineLimit(1); Text(row.takenAt > 0 ? Say.day(Date(timeIntervalSince1970: TimeInterval(row.takenAt))) : row.platform.label).font(.caption).opacity(0.8) }
                Spacer()
            }
            Spacer()
            HStack(spacing: 14) {
                button("square.and.arrow.up", "Chia sẻ") { Task { if let url = await Library.file(row, gallery) { sharing = .init(urls: [url]) } } }
                button(asset?.isFavorite == true ? "heart.fill" : "heart", "Yêu thích") { if let asset { Task { await gallery.like(asset, !asset.isFavorite) } } }
                if row.type == .VIDEO { button("waveform", "Tách âm thanh") { Task { await sound(row) } } }
                button("person.crop.circle", "Mở trang") { dismiss(); router.push(.profile(row.platform, row.username)) }
                Spacer()
                button("trash", "Xoá") { Task { _ = await Library.delete([row], gallery, downloads) } }
            }
        }
        .foregroundStyle(.white).padding(.horizontal, 14).padding(.vertical, 6)
    }
    private func button(_ symbol: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.headline).frame(width: 46, height: 46).glass(.circle) }.accessibilityLabel(label)
    }

    private func sound(_ row: DownloadTask) async {
        let key = MediaItem.key(row.platform, row.postId, row.itemIndex, .AUDIO)
        if downloads.tasks.contains(where: { $0.mediaKey == key && $0.status == .DONE && $0.file.map { FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) } == true }) { return router.say("Đã có âm thanh của video này") }
        guard let video = await Library.file(row, gallery) else { return }
        let out = URL.temporaryDirectory.appending(path: "sound-\(row.id).m4a")
        do {
            try await Saver.sound(of: AVURLAsset(url: video), to: out)
            var made = row
            (made.mediaKey, made.type, made.extractAudio, made.finishedAt, made.hidden) = (key, .AUDIO, true, Date.now.ms, false)
            made.totalBytes = (try? out.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            let saved = try await Hub.shared.saver.publish(out, .m4a, made, template: Hub.shared.settings.now.nameTemplate)
            (made.fileName, made.outputUri) = (saved.name, saved.uri)
            downloads.made(made)
            router.say("Đã tách âm thanh")
        } catch { router.say((AppError.of(error) ?? AppError(.UNKNOWN)).kind.text, "exclamationmark.triangle.fill", bad: true) }
    }
}

private struct AssetPage: View {
    let asset: PHAsset?
    let front: Bool
    @State private var image: UIImage?
    @State private var player: AVPlayer?
    var body: some View {
        ZStack {
            if let player, front { VideoPlayer(player: player).onAppear { player.play() }.onDisappear { player.pause() } }
            else if let image { Zoom { Image(uiImage: image).resizable().aspectRatio(contentMode: .fit) } } else { ProgressView().tint(.white) }
        }
        .task(id: "\(asset?.localIdentifier ?? "") \(front)") {
            guard let asset else { return }
            if asset.mediaType == .video {
                guard front else { player = nil; return }
                let options = PHVideoRequestOptions()
                options.isNetworkAccessAllowed = true
                let item = await withCheckedContinuation { (done: CheckedContinuation<AVPlayerItem?, Never>) in PHImageManager.default().requestPlayerItem(forVideo: asset, options: options) { item, _ in done.resume(returning: item) } }
                if !Task.isCancelled, let item { player = AVPlayer(playerItem: item) }
            } else if image == nil {
                let options = PHImageRequestOptions()
                options.deliveryMode = .highQualityFormat
                options.isNetworkAccessAllowed = true
                image = await withCheckedContinuation { done in
                    PHImageManager.default().requestImage(for: asset, targetSize: CGSize(width: 2600, height: 2600), contentMode: .aspectFit, options: options) { image, _ in done.resume(returning: image) }
                }
            }
        }
    }
}
