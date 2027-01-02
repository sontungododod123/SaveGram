import SwiftUI

/// Everything that was downloaded, day by day, also what is gone from the iPhone since.
struct HistoryView: View {
    @Environment(Downloads.self) private var downloads
    @Environment(Gallery.self) private var gallery
    @Environment(Router.self) private var router
    @State private var text = ""
    @State private var platform: Platform?
    @State private var telling: DownloadTask?
    @State private var sharing: Shared?
    @State private var sure = false

    var body: some View {
        let words = text.trimmingCharacters(in: .whitespaces).plain
        let failed = downloads.active.filter { $0.status == .FAILED }.reversed()
        let rows = (failed + downloads.history).filter { (platform == nil || $0.platform == platform) && $0.has(words) }
        List {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) { ForEach(Platform.allCases) { one in Chip(title: one.label, symbol: one.symbol, on: platform == one) { withAnimation { platform = platform == one ? nil : one } } } }
            }
            .listRowSeparator(.hidden)
            ForEach(rows.grouped { Say.nearDay(Date(ms: $0.finishedAt > 0 ? $0.finishedAt : $0.createdAt)) }, id: \.key) { day in
                Section { ForEach(day.all) { row($0) } } header: { Text(day.key).font(.headline).foregroundStyle(.primary) }
            }
        }
        .listStyle(.plain).readable().navigationTitle("Lịch sử tải").navigationBarTitleDisplayMode(.inline)
        .searchable(text: $text, prompt: "Tên, caption hoặc tên file")
        .overlay { if rows.isEmpty { ContentUnavailableView(words.isEmpty && platform == nil ? "Chưa tải gì" : "Không có gì khớp", systemImage: "clock") } }
        .toolbar { if !downloads.history.isEmpty { ToolbarItem(placement: .topBarTrailing) { Button("Xoá hết", systemImage: "trash") { sure = true } } } }
        .confirmationDialog("Xoá lịch sử tải?", isPresented: $sure, titleVisibility: .visible) { Button("Xoá lịch sử", role: .destructive) { downloads.clearHistory() } } message: { Text("Thư viện trong app sẽ trống. File trong app Ảnh không bị xoá.") }
        .task(id: downloads.history.count) { await gallery.look(for: downloads.history.compactMap(\.assetId)) }
        .sheet(item: $telling) { row in InfoSheet(row: row, asset: row.assetId.flatMap { gallery.assets[$0] }) }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
    }

    private func row(_ row: DownloadTask) -> some View {
        let here = !Library.here([row], gallery).isEmpty, bad = row.status == .FAILED
        return HStack(spacing: 14) {
            Group {
                if row.type == .AUDIO { ZStack { row.platform.field.base; Image(systemName: "waveform").font(.headline).foregroundStyle(.white) } }
                else if let asset = row.assetId.flatMap({ gallery.assets[$0] }) { Saved(asset: asset, side: 200) } else { Remote(address: row.thumbnailUrl, side: 200) }
            }
            .frame(width: 54, height: 54).clipShape(.rect(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text("@" + row.username).font(.headline).lineLimit(1)
                if !row.caption.isEmpty { Text(row.caption).font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
                Text(bad ? (row.error ?? .UNKNOWN).text : here ? "\(row.type.label), \(Say.size(row.totalBytes)), \(Say.clock(Date(ms: row.finishedAt)))" : "Không còn trên iPhone này").font(.footnote).foregroundStyle(bad ? .red : .secondary).lineLimit(2)
            }
            Spacer(minLength: 0)
            Menu { choices(row, here, bad) } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44).contentShape(.rect) }.accessibilityLabel("Thêm")
        }
        .contentShape(.rect).onTapGesture { telling = row }.accessibilityAddTraits(.isButton)
        .swipeActions(edge: .leading) {
            if bad { Button("Thử lại", systemImage: "arrow.clockwise") { downloads.resume(row.id) }.tint(Paint.good) }
            else if here { Button("Chia sẻ", systemImage: "square.and.arrow.up") { share(row) }.tint(.blue) }
            else if let post = again(row), !row.mediaKey.has("#") { Button("Tải lại", systemImage: "arrow.down") { router.queued(downloads.enqueue([post], replacing: [row.mediaKey])) }.tint(Paint.good) }
        }
        .swipeActions { Button(bad ? "Huỷ" : "Bỏ khỏi lịch sử", systemImage: "xmark", role: .destructive) { bad ? downloads.remove(row.id) : downloads.hide(row.id) } }
    }

    private func share(_ row: DownloadTask) { Task { if let url = await Library.file(row, gallery) { sharing = .init(urls: [url]) } } }

    @ViewBuilder private func choices(_ row: DownloadTask, _ here: Bool, _ bad: Bool) -> some View {
        if bad { Button("Thử lại", systemImage: "arrow.clockwise") { downloads.resume(row.id) } }
        if here { Button("Chia sẻ", systemImage: "square.and.arrow.up") { share(row) } }
        // Parts and copies that were made here cannot be fetched.
        if !here, !bad, !row.mediaKey.has("#"), let post = again(row) { Button("Tải lại", systemImage: "arrow.down.circle") { router.queued(downloads.enqueue([post], replacing: [row.mediaKey])) } }
        Button("Mở trang @\(row.username)", systemImage: "person.crop.circle") { router.push(.profile(row.platform, row.username)) }
        if let url = URL(string: row.sourceUrl) { Link(destination: url) { Label("Mở link gốc", systemImage: "arrow.up.forward.app") } }
        if !row.caption.isEmpty { Button("Chép caption", systemImage: "text.quote") { UIPasteboard.general.string = row.caption; router.say("Đã chép caption") } }
        Button("Chép link", systemImage: "link") { UIPasteboard.general.string = row.sourceUrl; router.say("Đã chép link") }
        if here { Button("Xoá file", systemImage: "trash", role: .destructive) { Task { _ = await Library.delete([row], gallery, downloads) } } }
        if !bad { Button("Bỏ khỏi lịch sử", systemImage: "xmark", role: .destructive) { downloads.hide(row.id) } }
    }

    /// The same file once more. Its address is asked for when its turn comes.
    private func again(_ row: DownloadTask) -> DownloadTask? {
        guard LinkParser.parse(row.sourceUrl) != nil else { return nil }
        var new = row
        (new.status, new.url, new.audioUrl, new.outputUri, new.fileName, new.finishedAt, new.createdAt, new.hidden, new.thrown, new.ahead) = (.QUEUED, "", nil, nil, nil, 0, Date.now.ms, false, false, false)
        return new
    }
}
