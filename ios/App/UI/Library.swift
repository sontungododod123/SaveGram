import Photos
import QuickLook
import SwiftUI

/// Everything the app has saved that is still on the iPhone, or with `album` what is there of one page.
struct LibraryView: View {
    struct Album: Hashable { var platform: Platform; var username: String }
    var album: Album?
    @Environment(Downloads.self) private var downloads
    @Environment(Gallery.self) private var gallery
    @Environment(Settings.self) private var settings
    @Environment(Pages.self) private var pages
    @Environment(Router.self) private var router
    @Environment(\.accent) private var accent
    @State private var type: MediaType?
    @State private var liked = false
    @State private var text = ""
    @AppStorage("order") private var order = Order.page
    @AppStorage("inside") private var inside = Order.month
    @State private var picking = false
    @State private var picked = Set<Int>()
    @State private var open: Opened?
    @State private var listen: URL?
    @State private var sharing: Shared?
    @State private var flow: Flow?
    @State private var looking = false
    @State private var gone = false
    @State private var busy = false
    @Namespace private var space
    /// The one all screens share.
    @Environment(\.space) private var wide
    private struct Opened: Identifiable { var id: Int; var rows: [DownloadTask] }
    private struct Flow: Identifiable { let id = UUID(); var rows: [DownloadTask] }

    private var sorted: Order { album != nil ? inside : picking && order == .page ? .month : order } // files are chosen, not pages
    @Environment(\.room) private var room
    /// How many times as wide as an iPhone it is here.
    private var times: Int { max(1, Int((room.width / 390).rounded())) }
    private var columns: Int { [2, 3, 4, 6][settings.now.cells] * times }

    var body: some View {
        // Everything of this screen, what passes the filters, and that in groups.
        let all = Library.here(album.map { one in downloads.history.filter { $0.platform == one.platform && $0.username.lowercased() == one.username.lowercased() } } ?? downloads.history, gallery)
        let words = text.trimmingCharacters(in: .whitespaces).plain
        let rows = all.filter { row in (type == nil || row.type == type) && (!liked || isLiked(row)) && row.has(words) }
        let groups = shelves(rows, sorted), order = groups.flatMap(\.files)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                if !all.isEmpty {
                    if words.isEmpty {
                        let more = album == nil && !picking
                        if room.wide { HStack(spacing: 0) { summary(all); if more { VStack(spacing: 14) { tools(all) }.frame(width: room.width - room.left(0.5)) } } } else { summary(all); if more { tools(all) } }
                    } else { tags(all, words) }
                    bar(order)
                }
                if PHPhotoLibrary.authorizationStatus(for: .readWrite) == .limited {
                    Text("App chỉ được xem một phần thư viện Ảnh, nên file cũ có thể không hiện ở đây.").font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 20)
                }
                if sorted == .page { albums(groups) } else { ForEach(groups) { shelf($0, order) } }
            }
            .padding(.vertical, 8)
        }
        .onPinch { step in
            guard sorted != .page else { return }
            withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { settings.now.cells = min(3, max(0, settings.now.cells - step)) }
        }
        .sensoryFeedback(.selection, trigger: settings.now.cells)
        .overlay { if rows.isEmpty { empty(all.isEmpty) } }
        .navigationTitle(album.map { "@" + $0.username } ?? "Thư viện").navigationBarTitleDisplayMode(album == nil ? .automatic : .inline)
        .searchable(text: $text, prompt: "Tên, caption, #hashtag hoặc tên file")
        .toolbar { bars(all) }.navigationBarBackButtonHidden(picking)
        .toolbar(picking ? .hidden : .automatic, for: .tabBar)
        .safeAreaInset(edge: .bottom) { if picking { actions(order) } }
        .task(id: downloads.history.count) { await gallery.look(for: downloads.history.compactMap(\.assetId)) }
        .fullScreenCover(item: $open) { one in AssetPager(rows: one.rows, start: one.id, space: space).measured() }
        .fullScreenCover(item: $flow) { FeedView(rows: $0.rows).measured() }
        .fullScreenCover(isPresented: $looking) { RecapView(period: period).measured() }
        .quickLookPreview($listen)
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .alert("Lấy lại file đã xoá", isPresented: $gone) {
            Button("Mở app Ảnh") { if let url = URL(string: "photos-redirect://") { UIApplication.shared.open(url) } }
            Button("Đóng", role: .cancel) {}
        } message: { Text("iPhone giữ ảnh và video đã xoá trong 30 ngày, và chỉ app Ảnh mới mở lại được: vào Bộ sưu tập, Tiện ích, Đã xoá gần đây.") }
    }

    private func isLiked(_ row: DownloadTask) -> Bool { row.assetId.flatMap { gallery.assets[$0]?.isFavorite } ?? false }
    private func toggle(_ row: DownloadTask) { if picked.remove(row.id) == nil { picked.insert(row.id) } }
    private func stop() { withAnimation { picking = false; picked = [] } }

    // MARK: Above the files

    /// How much there is, and of what. The parts are buttons that show only their kind.
    private func summary(_ all: [DownloadTask]) -> some View {
        let used = Dictionary(grouping: all, by: \.type).mapValues { $0.reduce(0) { $0 + $1.totalBytes } }, total = used.values.reduce(0, +), kinds = [MediaType.IMAGE, .VIDEO, .AUDIO].filter { used[$0] != nil }
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 14) {
                if let album { Avatar(address: pages.page(album.platform, album.username)?.avatarUrl ?? all.first?.thumbnailUrl, platform: album.platform, size: 54) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(Say.size(total)).font(.system(.largeTitle, weight: .black)).monospacedDigit().contentTransition(.numericText())
                    Text("\(Say.number(all.count)) file" + (album == nil && Self.free > 0 ? ", iPhone còn trống \(Say.size(Self.free))" : "")).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                if let album { Button("Mở trang") { router.push(.profile(album.platform, album.username)) }.buttonStyle(.bordered).buttonBorderShape(.capsule) }
            }
            GeometryReader { area in
                let room = area.size.width - CGFloat(max(0, kinds.count - 1)) * 2
                HStack(spacing: 2) {
                    ForEach(kinds, id: \.self) { kind in
                        // Never so narrow that it cannot be seen.
                        Rectangle().fill(kind.paint.opacity(type == nil || type == kind ? 1 : 0.25)).frame(width: max(6, room * CGFloat(used[kind] ?? 0) / CGFloat(max(1, total))))
                    }
                }
            }
            .frame(height: 12).clipShape(.capsule).accessibilityHidden(true).animation(.easeOut(duration: 0.25), value: type)
            HStack(spacing: 8) {
                ForEach(kinds, id: \.self) { kind in
                    Button { withAnimation(.easeOut(duration: 0.2)) { type = type == kind ? nil : kind } } label: {
                        HStack(spacing: 8) {
                            RoundedRectangle(cornerRadius: 3).fill(kind.paint).frame(width: 12, height: 12)
                            VStack(alignment: .leading, spacing: 0) { Text(kind.label).font(.subheadline.weight(.semibold)); Text(Say.size(used[kind] ?? 0)).font(.caption).foregroundStyle(.secondary) }
                        }
                        .padding(.horizontal, 12).frame(minHeight: 48).background(type == kind ? Paint.quiet : .clear, in: .rect(cornerRadius: 14)).contentShape(.rect)
                    }
                    .buttonStyle(Press()).accessibilityAddTraits(type == kind ? .isSelected : [])
                }
            }
            .padding(.leading, -12)
        }
        .padding(.horizontal, 20)
    }
    private static var free: Int { ((try? URL.documentsDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage).flatMap { $0 }).map(Int.init) ?? 0 }

    /// Hashtags that fit what is being typed.
    @ViewBuilder private func tags(_ all: [DownloadTask], _ words: String) -> some View {
        let word = words.hasPrefix("#") ? String(words.dropFirst()) : words
        let found = all.flatMap { hashtags($0.caption) }.filter { $0.plain.has(word) && $0.plain != words }.grouped { $0.lowercased() }.stable { $0.all.count > $1.all.count }.prefix(10)
        if !found.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 8) { ForEach(found, id: \.key) { tag in Chip(title: tag.all[0], on: false) { text = tag.all[0] } } }.padding(.horizontal, 16) }
        }
    }

    private var period: Period { .at(.now) }

    @ViewBuilder private func tools(_ all: [DownloadTask]) -> some View {
        let count = downloads.tasks.filter { $0.status == .DONE && (period.from.ms..<period.end.ms).contains($0.finishedAt) }.count, new = settings.now.recapSeen != period.key && count >= Recap.enough
        if new {
            Button { looking = true } label: {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Nhìn lại \(period.words)").font(.title2.weight(.black))
                    Text("Bạn đã lưu \(Say.number(count)) file").font(.subheadline.weight(.medium)).opacity(0.9)
                }
                .foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading).padding(20)
                .background { ZStack { accent.field.base; RadialGradient(colors: [accent.field.two.opacity(0.8), .clear], center: .bottomTrailing, startRadius: 0, endRadius: 220); RadialGradient(colors: [accent.field.one.opacity(0.6), .clear], center: .topTrailing, startRadius: 0, endRadius: 160) } }
                .clipShape(.rect(cornerRadius: 24, style: .continuous))
            }
            .buttonStyle(Press()).swipeAway("Ẩn") { withAnimation(.spring(response: 0.4, dampingFraction: 0.85)) { settings.now.recapSeen = period.key } }.padding(.horizontal, 16)
        }
        HStack(spacing: 8) {
            tool("Dọn nhanh", "sparkles") { router.push(.clean) }
            if !new, count >= Recap.enough { tool("Nhìn lại", "calendar") { looking = true } }
            tool("Lịch sử", "clock.arrow.circlepath") { router.push(.history) }
        }
        .padding(.horizontal, 16)
    }
    private func tool(_ title: String, _ symbol: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 7) { Image(systemName: symbol).font(.subheadline.weight(.semibold)).foregroundStyle(.tint); Text(title).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7) }
                .frame(maxWidth: .infinity, minHeight: 48).padding(.horizontal, 8).background(Paint.quiet, in: .rect(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(Press())
    }

    private func bar(_ rows: [DownloadTask]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Button { flow = Flow(rows: rows) } label: { Label("Lướt", systemImage: "play.fill").font(.subheadline.weight(.bold)).foregroundStyle(.white).padding(.horizontal, 16).frame(minHeight: 36).background(accent.field.base, in: .capsule).frame(minHeight: 44).contentShape(.rect) }
                    .buttonStyle(Press()).disabled(rows.isEmpty)
                Menu {
                    Picker("Sắp xếp", selection: album == nil ? $order : $inside) { ForEach(album == nil ? Order.allCases : [.month, .size], id: \.self) { Label($0.label, systemImage: $0.symbol).tag($0) } }
                    if sorted != .page { Picker("Cỡ ô", selection: Bindable(settings).now.cells) { ForEach(0..<4, id: \.self) { Text("\([2, 3, 4, 6][$0] * times) cột").tag($0) } } }
                } label: { HStack(spacing: 6) { Image(systemName: sorted.symbol).imageScale(.small); Text(sorted.label); Image(systemName: "chevron.down").font(.caption2.weight(.bold)) }.font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(minHeight: 36).foregroundStyle(Color.primary).background(Paint.quiet, in: .capsule).frame(minHeight: 44).contentShape(.rect) }
                Chip(title: "Yêu thích", symbol: "heart.fill", on: liked) { withAnimation(.easeOut(duration: 0.2)) { liked.toggle() } }
            }
            .padding(.horizontal, 16)
        }
    }

    @ToolbarContentBuilder private func bars(_ all: [DownloadTask]) -> some ToolbarContent {
        ToolbarItemGroup(placement: .topBarTrailing) {
            // With a symbol each, so that iOS can stand them in the column of an iPhone Duo.
            if picking { Button("Xong", systemImage: "checkmark") { stop() } } else if !all.isEmpty {
                Menu("File cũ", systemImage: "clock.arrow.circlepath") {
                    Button("Lịch sử tải", systemImage: "clock.arrow.circlepath") { router.push(.history) }
                    Button("Lấy lại file đã xoá", systemImage: "trash.slash") { gone = true }
                }
                Button("Chọn", systemImage: "checkmark.circle") { withAnimation { picking = true } }
            } else { Button("Lịch sử tải", systemImage: "clock.arrow.circlepath") { router.push(.history) } }
        }
    }

    // MARK: The files

    private func albums(_ groups: [Shelf]) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 14), count: 2 * times), spacing: 20) {
            ForEach(groups) { one in
                Button { if let first = one.files.first { router.push(.album(.init(platform: first.platform, username: first.username))) } } label: { AlbumCard(shelf: one, avatar: one.files.first.flatMap { pages.page($0.platform, $0.username)?.avatarUrl }) }.buttonStyle(Press()).zoomSource("album \(one.id)", wide)
                    .scrollTransition(.interactive) { $0.opacity(1 - abs($1.value) * 0.35).scaleEffect(1 - abs($1.value) * 0.05) }
                    .contextMenu {
                        Button("Lướt", systemImage: "play.fill") { flow = Flow(rows: one.files) }
                        Button("Chia sẻ \(one.files.count) file", systemImage: "square.and.arrow.up") { share(one.files) }
                        Button("Xoá \(one.files.count) file", systemImage: "trash", role: .destructive) { Task { _ = await Library.delete(one.files, gallery, downloads) } }
                    }
            }
        }
        .padding(.horizontal, 16)
    }

    @ViewBuilder private func shelf(_ one: Shelf, _ order: [DownloadTask]) -> some View {
        let pictures = one.files.filter { $0.type != .AUDIO }, sounds = one.files.filter { $0.type == .AUDIO }
        VStack(alignment: .leading, spacing: 10) {
            if !one.title.isEmpty {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 1) { Text(one.title).font(.title3.weight(.heavy)).accessibilityAddTraits(.isHeader); Text("\(one.files.count) file, \(Say.size(one.bytes))").font(.footnote).foregroundStyle(.secondary) }
                    Spacer()
                    if picking {
                        let ids = Set(one.files.map(\.id)), whole = ids.isSubset(of: picked)
                        Button(whole ? "Bỏ chọn" : "Chọn hết") { picked = whole ? picked.subtracting(ids) : picked.union(ids) }.font(.subheadline.weight(.semibold)).frame(minHeight: 44)
                    }
                }
                .padding(.horizontal, 20)
            }
            if !sounds.isEmpty { VStack(spacing: 0) { ForEach(sounds) { row in SoundRow(row: row, picked: picking ? picked.contains(row.id) : nil) { picking ? toggle(row) : (listen = row.file) } } } }
            if !pictures.isEmpty {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: columns), spacing: 2) { ForEach(pictures) { cell($0, order) } }
                    .stroke(pictures.map(\.id), columns: columns, ratio: 1, on: picking, picked: $picked)
            }
        }
    }

    private func cell(_ row: DownloadTask, _ order: [DownloadTask]) -> some View {
        let on = picked.contains(row.id), asset = row.assetId.flatMap { gallery.assets[$0] }, small = columns > 4
        return Button { picking ? toggle(row) : (open = Opened(id: row.id, rows: order.filter { $0.type != .AUDIO })) } label: {
            Saved(asset: asset, side: columns < 3 ? 700 : 400).aspectRatio(1, contentMode: .fit)
                .overlay(alignment: .bottomTrailing) { if !small, let asset, asset.mediaType == .video { Length(seconds: Int(asset.duration.rounded())).padding(6) } }
                .overlay(alignment: .bottomLeading) { if asset?.isFavorite == true { Image(systemName: "heart.fill").font(small ? .caption2 : .footnote).foregroundStyle(Paint.heart).shadow(radius: 2).padding(small ? 4 : 8) } }
                .overlay { if on { Rectangle().fill(accent.field.base.opacity(0.35)) } }
                .overlay(alignment: .topLeading) { if picking { PickMark(on: on) } }
        }
        .buttonStyle(Press()).zoomSource(row.id, space)
        .contextMenu {
            if !picking {
                Button("Chọn", systemImage: "checkmark.circle") { withAnimation { picking = true; picked = [row.id] } }
                Button("Chia sẻ", systemImage: "square.and.arrow.up") { share([row]) }
                if let asset { Button(asset.isFavorite ? "Bỏ thích" : "Yêu thích", systemImage: asset.isFavorite ? "heart.slash" : "heart") { Task { await gallery.like(asset, !asset.isFavorite) } } }
                Button("Mở trang @\(row.username)", systemImage: "person.crop.circle") { router.push(.profile(row.platform, row.username)) }
                Button("Xoá", systemImage: "trash", role: .destructive) { Task { _ = await Library.delete([row], gallery, downloads) } }
            }
        } preview: { Peek(asset: asset) }
        .accessibilityLabel("\(row.type == .VIDEO ? "Video" : "Ảnh") của \(row.username)").accessibilityAddTraits(on ? .isSelected : [])
    }

    private func empty(_ none: Bool) -> some View {
        ContentUnavailableView {
            Label(none ? "Chưa tải gì" : "Không có file nào khớp", systemImage: none ? "square.stack" : "line.3.horizontal.decrease.circle")
        } description: { Text(none ? "Ảnh và video bạn tải sẽ hiện ở đây, và nằm trong album \(Saver.album) của app Ảnh." : "Thử bỏ bớt bộ lọc hoặc tìm từ khác.") } actions: {
            if none, album == nil { Button("Dán link đầu tiên") { router.tab = .home }.filled() }
        }
    }

    private func actions(_ rows: [DownloadTask]) -> some View {
        let mine = rows.filter { picked.contains($0.id) }, assets = mine.compactMap { $0.assetId.flatMap { gallery.assets[$0] } }, like = assets.contains { !$0.isFavorite }
        return HStack(spacing: 10) {
            BigButton(title: mine.isEmpty ? "Chưa chọn file nào" : "Chia sẻ \(mine.count) file, \(Say.size(mine.reduce(0) { $0 + $1.totalBytes }))", symbol: "square.and.arrow.up", busy: busy) { share(mine) }
            round(like || assets.isEmpty ? "heart" : "heart.slash", like ? "Yêu thích" : "Bỏ thích") { Task { await gallery.like(assets, like); router.say(like ? "Đã thêm vào Yêu thích" : "Đã bỏ khỏi Yêu thích", "heart.fill"); stop() } }.disabled(assets.isEmpty)
            round("trash", "Xoá", .red) { Task { if await Library.delete(mine, gallery, downloads) { stop() } } }
        }
        .disabled(mine.isEmpty).opacity(mine.isEmpty ? 0.5 : 1).padding(.horizontal, 16).padding(.vertical, 10).background(.bar)
    }
    private func round(_ symbol: String, _ label: String, _ color: Color = .primary, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.headline).foregroundStyle(color).frame(width: 52, height: 52).background(Paint.quiet, in: .circle) }.buttonStyle(Press()).accessibilityLabel(label)
    }

    private func share(_ rows: [DownloadTask]) {
        Task { busy = true; let urls = await Library.files(rows, gallery); busy = false; if urls.isEmpty { router.say("Không đọc được file", "exclamationmark.triangle.fill", bad: true) } else { sharing = Shared(urls: urls) } }
    }
}

extension Order {
    var label: String { switch self { case .page: "Theo trang"; case .month: "Theo tháng"; case .size: "Nặng nhất" } }
    var symbol: String { switch self { case .page: "person.crop.square"; case .month: "calendar"; case .size: "arrow.down.to.line" } }
}
extension MediaType {
    var label: String { switch self { case .IMAGE: "Ảnh"; case .VIDEO: "Video"; case .AUDIO: "Âm thanh" } }
    /// Apart from each other also for those who see colours differently, on white and on black.
    var paint: Color { switch self { case .IMAGE: Color(light: 0x6D4AFF, dark: 0x9B82FF); case .VIDEO: Color(light: 0xE8590C, dark: 0xE8702F); case .AUDIO: Color(light: 0x008A78, dark: 0x1FAE9C) } }
}

/// A saved picture or video as large as it fits, in its own proportions.
private struct Peek: View {
    let asset: PHAsset?
    var body: some View {
        let ratio = asset.map { CGFloat(max(1, $0.pixelWidth)) / CGFloat(max(1, $0.pixelHeight)) } ?? 1
        Saved(asset: asset, side: 1100).frame(width: min(320, 420 * ratio), height: min(420, 320 / ratio)).overlay { if asset?.mediaType == .video { PlayMark() } }
    }
}

private struct AlbumCard: View {
    let shelf: Shelf
    let avatar: String?
    @Environment(Gallery.self) private var gallery
    var body: some View {
        let covers = Array(shelf.files.filter { $0.type != .AUDIO }.prefix(3))
        VStack(alignment: .leading, spacing: 8) {
            Color.clear.aspectRatio(1.05, contentMode: .fit).overlay {
                GeometryReader { area in
                    HStack(spacing: 2) {
                        if covers.isEmpty { Rectangle().fill(shelf.platform?.field.base ?? .gray).overlay { Image(systemName: "waveform").font(.largeTitle.weight(.bold)).foregroundStyle(.white) } }
                        if let first = covers.first { cover(first, 700) }
                        if covers.count == 3 { VStack(spacing: 2) { cover(covers[1], 300); cover(covers[2], 300) }.frame(width: (area.size.width - 2) / 3) }
                    }
                }
            }
            .clipShape(.rect(cornerRadius: 18, style: .continuous))
            HStack(spacing: 8) {
                if let platform = shelf.platform { if let avatar { Avatar(address: avatar, platform: platform, size: 26) } else { Image(systemName: platform.symbol).font(.footnote.weight(.bold)).foregroundStyle(platform.tint).frame(width: 20) } }
                VStack(alignment: .leading, spacing: 1) { Text(shelf.title).font(.headline).lineLimit(1); Text("\(shelf.files.count) file, \(Say.size(shelf.bytes))").font(.caption).foregroundStyle(.secondary).lineLimit(1) }
            }
        }
        .contentShape(.rect).accessibilityElement(children: .combine)
    }
    private func cover(_ row: DownloadTask, _ side: CGFloat) -> some View { Saved(asset: row.assetId.flatMap { gallery.assets[$0] }, side: side) }
}

struct SoundRow: View {
    let row: DownloadTask
    var picked: Bool?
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
