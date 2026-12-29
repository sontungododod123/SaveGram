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
                Text(line).font(.footnote).foregroundStyle(task.status == .FAILED ? .red : .secondary).lineLimit(3)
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

/// What was different on the pinned pages.
struct ChangesView: View {
    @Environment(Pages.self) private var pages
    @Environment(Router.self) private var router
    @State private var unseen = Set<String>()

    var body: some View {
        List(pages.changes) { change in
            Button { router.push(.profile(change.platform, change.username)) } label: {
                HStack(alignment: .top, spacing: 14) {
                    ZStack(alignment: .bottomTrailing) {
                        Remote(address: change.picture ?? pages.page(change.platform, change.username)?.avatarUrl, side: 200).frame(width: 54, height: 54).clipShape(.rect(cornerRadius: 12, style: .continuous))
                        Image(systemName: change.platform.symbol).font(.system(size: 9, weight: .bold)).foregroundStyle(.white).frame(width: 20, height: 20).background(change.platform.field.base, in: .circle).offset(x: 5, y: 5)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        Text("@\(change.username) ").font(.headline) + Text(title(change)).font(.subheadline)
                        if !change.before.isEmpty { Text(change.before).font(.footnote).strikethrough().foregroundStyle(.tertiary).lineLimit(2) }
                        if !change.after.isEmpty { Text(change.after).font(.footnote).foregroundStyle(.secondary).lineLimit(3) }
                        Text(Say.ago(Date(ms: change.at))).font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                    if unseen.contains(change.id) { Circle().fill(Paint.news).frame(width: 10, height: 10).padding(.top, 6).accessibilityLabel("Chưa xem") }
                }
            }
            .buttonStyle(.plain)
        }
        .listStyle(.plain).navigationTitle("Thông báo")
        .overlay { if pages.changes.isEmpty { ContentUnavailableView("Chưa có thay đổi nào", systemImage: "bell", description: Text("Ghim một trang, app sẽ báo ở đây khi trang đó có bài mới, story mới hoặc đổi thông tin.")) } }
        .refreshable { await pages.check(stories: Hub.shared.settings.now.checkStories) }
        .onAppear { unseen.formUnion(pages.changes.filter { !$0.seen }.map(\.id)); pages.seeChanges() }
        .onChange(of: pages.unseen) { _, now in if now > 0 { unseen.formUnion(pages.changes.filter { !$0.seen }.map(\.id)); pages.seeChanges() } }
    }
    private func title(_ change: PageChange) -> String {
        switch change.kind {
        case .POST: "có bài mới"
        case .STORY: "có story mới"
        case .HIGHLIGHT: "có highlight mới"
        case .HIGHLIGHT_TITLE: "đổi tên một highlight"
        case .CAPTION: "sửa caption"
        case .BIO: "đổi tiểu sử"
        case .NAME: "đổi tên hiển thị"
        case .PICTURE: "đổi ảnh đại diện"
        }
    }
}
