import SwiftUI

struct QueueView: View {
    @Environment(Downloads.self) private var downloads
    @State private var sure = false

    var body: some View {
        let rows = downloads.active
        List {
            if downloads.waitsForWifi { Label("Đang chờ Wi-Fi. Bạn có thể tắt “Chỉ tải bằng Wi-Fi” trong Cài đặt.", systemImage: "wifi.exclamationmark").font(.footnote).foregroundStyle(.secondary) }
            else if !downloads.online { Label("Không có mạng. App tự tải tiếp khi có lại.", systemImage: "wifi.slash").font(.footnote).foregroundStyle(.secondary) }
            ForEach(rows) { row in QueueRow(task: row, progress: downloads.progress[row.id]) }
        }
        .listStyle(.plain)
        .overlay { if rows.isEmpty { ContentUnavailableView("Hàng đợi trống", systemImage: "checkmark.circle", description: Text("File đã tải nằm trong Thư viện và app Ảnh.")) } }
        .navigationTitle(rows.isEmpty ? "Hàng đợi" : "\(rows.count) file")
        .toolbar {
            if !rows.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Button("Tiếp tục tất cả", systemImage: "play.fill") { downloads.resumeAll() }
                        Button("Tạm dừng tất cả", systemImage: "pause.fill") { downloads.pauseAll() }
                        Button("Huỷ tất cả", systemImage: "xmark", role: .destructive) { sure = true }
                    } label: { Image(systemName: "ellipsis") }.accessibilityLabel("Thêm")
                }
            }
        }
        .confirmationDialog("Huỷ \(rows.count) file đang chờ?", isPresented: $sure, titleVisibility: .visible) { Button("Huỷ tất cả", role: .destructive) { downloads.removeAll() } }
    }
}

private struct QueueRow: View {
    let task: DownloadTask
    let progress: Progress?
    @Environment(Downloads.self) private var downloads
    var body: some View {
        HStack(spacing: 14) {
            Remote(address: task.thumbnailUrl, side: 200).frame(width: 54, height: 54).clipShape(.rect(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 4) {
                Text("@" + task.username).font(.headline).lineLimit(1)
                if task.status == .RUNNING { ProgressView(value: progress?.fraction ?? 0).animation(.easeOut(duration: 0.3), value: progress) }
                Text(line).monospacedDigit().font(.footnote).foregroundStyle(task.status == .FAILED ? .red : .secondary).lineLimit(3)
            }
            Spacer(minLength: 0)
            let going = task.status == .RUNNING || task.status == .QUEUED
            Button { going ? downloads.pause(task.id) : downloads.resume(task.id) } label: {
                Image(systemName: going ? "pause.fill" : task.status == .FAILED ? "arrow.clockwise" : "play.fill").frame(width: 44, height: 44).background(Paint.quiet, in: .circle)
            }
            .buttonStyle(Press()).accessibilityLabel(going ? "Tạm dừng" : task.status == .FAILED ? "Thử lại" : "Tiếp tục")
        }
        .swipeActions { Button("Huỷ", systemImage: "xmark", role: .destructive) { downloads.remove(task.id) } }
    }
    private var line: String {
        switch task.status {
        case .RUNNING: if let progress { Say.size(progress.bytes) + (progress.total > 0 ? " / " + Say.size(progress.total) : "") } else { task.itemIndex < 0 ? "Đang mở bài" : "Đang chuẩn bị" }
        case .PAUSED: "Đã tạm dừng"
        case .FAILED: task.error?.text ?? ErrorKind.UNKNOWN.text
        default: "Đang chờ"
        }
    }
}

/// What was different on the pinned pages, day by day.
struct ChangesView: View {
    @Environment(Pages.self) private var pages
    @Environment(Router.self) private var router
    @State private var unseen = Set<String>()

    /// Posts or stories that were found in the same look are told together.
    private struct Told: Identifiable { var changes: [PageChange]; var id: String { changes[0].id } }
    private var told: [Told] {
        pages.changes.grouped { change in "\(change.platform.rawValue) \(change.username.lowercased()) \(change.kind.rawValue) " + (change.kind == .POST || change.kind == .STORY ? "\(change.at)" : change.ref) }.map { Told(changes: $0.all) }
    }

    var body: some View {
        List {
            ForEach(told.grouped { Say.nearDay(Date(ms: $0.changes[0].at)) }, id: \.key) { day in
                Section { ForEach(day.all) { entry($0) } } header: { Text(day.key).font(.headline).foregroundStyle(.primary) }
            }
        }
        .listStyle(.plain).navigationTitle("Thông báo")
        .overlay { if pages.changes.isEmpty { ContentUnavailableView("Chưa có thay đổi nào", systemImage: "bell", description: Text("Ghim một trang, app sẽ báo ở đây khi trang đó có bài mới, story mới hoặc đổi thông tin.")) } }
        .refreshable { await pages.check(stories: Hub.shared.settings.now.checkStories) }
        .onAppear { unseen.formUnion(pages.changes.filter { !$0.seen }.map(\.id)); pages.seeChanges() }
        .onChange(of: pages.unseen) { _, now in if now > 0 { unseen.formUnion(pages.changes.filter { !$0.seen }.map(\.id)); pages.seeChanges() } }
    }

    private func entry(_ told: Told) -> some View {
        let change = told.changes[0]
        return Button { router.push(.profile(change.platform, change.username)) } label: {
            HStack(alignment: .top, spacing: 14) {
                Avatar(address: pages.page(change.platform, change.username)?.avatarUrl, platform: change.platform, size: 50, ring: nil)
                    .overlay(alignment: .bottomTrailing) { Image(systemName: change.kind.symbol).font(.system(size: 10, weight: .bold)).foregroundStyle(.white).frame(width: 22, height: 22).background(change.platform.field.base, in: .circle).overlay { Circle().stroke(Color(uiColor: .systemBackground), lineWidth: 2) }.offset(x: 4, y: 4) }
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline) { Text("@" + change.username).font(.headline).lineLimit(1); Spacer(minLength: 8); Text(Say.ago(Date(ms: change.at))).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                    let words = change.kind.words(told.changes.count)
                    Text(words.prefix(1).uppercased() + words.dropFirst()).font(.subheadline)
                    details(told)
                }
                if told.changes.contains(where: { unseen.contains($0.id) }) { Circle().fill(Paint.news).frame(width: 10, height: 10).padding(.top, 6).accessibilityLabel("Chưa xem") }
            }
            .padding(.vertical, 4)
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private func details(_ told: Told) -> some View {
        let change = told.changes[0]
        switch change.kind {
        case .POST: HStack(spacing: 4) { ForEach(told.changes.prefix(4)) { one in Remote(address: one.picture, side: 300).frame(width: 60, height: 78).clipShape(.rect(cornerRadius: 10, style: .continuous)) } }.padding(.top, 4)
        case .STORY: EmptyView()
        case .PICTURE: Remote(address: change.picture, side: 300).frame(width: 90, height: 90).clipShape(.circle).padding(.top, 4)
        case .HIGHLIGHT: Text(change.after).font(.footnote.weight(.semibold))
        default:
            let words = difference(change.before, change.after)
            VStack(alignment: .leading, spacing: 4) {
                Self.marked(words.gone, gone: true).font(.footnote).foregroundStyle(.secondary).lineLimit(5)
                Self.marked(words.come, gone: false).font(.subheadline).lineLimit(8)
            }
            .padding(.top, 2)
        }
    }
    /// The words that make the difference stand out.
    private static func marked(_ words: [(word: String, new: Bool)], gone: Bool) -> Text {
        var text = AttributedString()
        for (i, one) in words.enumerated() {
            var part = AttributedString(one.word)
            if one.new { if gone { part.strikethroughStyle = Text.LineStyle.single; part.foregroundColor = Color.red } else { part.font = Font.subheadline.bold(); part.foregroundColor = Paint.good } }
            text += (i > 0 ? AttributedString(" ") : AttributedString()) + part
        }
        return Text(text)
    }
}

private extension ChangeKind {
    var symbol: String {
        switch self { case .POST: "square.grid.2x2.fill"; case .STORY: "circle.dashed"; case .HIGHLIGHT, .HIGHLIGHT_TITLE: "star.fill"; case .CAPTION, .BIO, .NAME: "pencil"; case .PICTURE: "person.fill" }
    }
}
