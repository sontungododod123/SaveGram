import AVFoundation
import Photos
import SwiftUI

/// Saved pictures and videos in full, and what can be made of them.
struct AssetPager: View {
    let rows: [DownloadTask]
    let start: Int
    var space: Namespace.ID?
    @Environment(\.dismiss) private var dismiss
    @Environment(Gallery.self) private var gallery
    @Environment(Downloads.self) private var downloads
    @Environment(Router.self) private var router
    @State private var at: Int?
    @State private var bare = false
    @State private var sharing: Shared?
    @State private var telling: DownloadTask?
    @State private var cutting: DownloadTask?
    @State private var busy = false
    @State private var pull: CGFloat = 0
    @State private var held = false
    @State private var near = false
    @State private var playing = Playing()
    @Environment(\.room) private var room

    var body: some View {
        // What is deleted here leaves the pages, too.
        let left = rows.filter { $0.assetId.map { gallery.assets[$0] != nil } ?? false }, row = left.first { $0.id == at }
        ZStack {
            Color.black.opacity(fade(500, 0.6)).ignoresSafeArea()
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 0) {
                    ForEach(left) { one in
                        AssetPage(asset: one.assetId.flatMap { gallery.assets[$0] }, front: one.id == at, playing: playing, onTap: tapped, onNear: { if one.id == at { near = $0 } }).containerRelativeFrame([.horizontal, .vertical]).contentShape(.rect)
                            .modifier(Maybe(on: one.type == .VIDEO, then: Skips { playing.seek(playing.time + $0) }))
                            .onTapGesture { if one.type == .VIDEO { tapped() } }
                            .accessibilityElement().accessibilityLabel(one.type == .VIDEO ? "Video của \(one.username)" : "Ảnh của \(one.username)")
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging).scrollPosition(id: $at).clipped().padding(room.beside).ignoresSafeArea().offset(y: pull).scaleEffect(fade(2500, 0.15))
            .onHold { on in
                playing.hurry(on)
                if on { held = true } else { Task { try? await Task.sleep(for: .seconds(0.15)); held = false } } // the lifted finger is no tap
            }
            if let row, !bare { chrome(row).opacity(pull < 0 ? 0 : fade(120, 1)).animation(.easeOut(duration: 0.15), value: pull < 0).transition(.opacity) }
            UpHint(pull: pull, symbol: "info", words: "xem thông tin")
            if held, playing.going { Label("2×", systemImage: "forward.fill").font(.subheadline.weight(.bold)).foregroundStyle(.white).padding(.horizontal, 16).padding(.vertical, 9).glass().frame(maxHeight: .infinity, alignment: .top).padding(.top, 70) }
        }
        .modifier(PullAway(pull: $pull, near: near, up: { telling = row }) { dismiss() })
        .preferredColorScheme(.dark).statusBarHidden(bare).presentationBackground(.clear).interactiveDismissDisabled().notes(below: 56)
        .modifier(ZoomTo(id: at ?? start, space: space))
        .onAppear { if at == nil { at = start }; try? AVAudioSession.sharedInstance().setCategory(.playback) }
        .onDisappear { playing.stop() }
        .onChange(of: at) { near = false }
        .onChange(of: left.count) { _, count in if count == 0 { dismiss() } else if !left.contains(where: { $0.id == at }) { at = left.first?.id } }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .sheet(item: $telling) { row in InfoSheet(row: row, asset: row.assetId.flatMap { gallery.assets[$0] }) }
        .fullScreenCover(item: $cutting) { row in CutView(row: row).notes(below: 44) }
        .onChange(of: cutting) { _, now in if now != nil { playing.pause() } }
        .sensoryFeedback(.selection, trigger: at)
    }
    private func tapped() { if !held { withAnimation(.easeOut(duration: 0.2)) { bare.toggle() } } }
    /// From 1 down to `1 - most` as the page is pulled away.
    private func fade(_ distance: Double, _ most: Double) -> Double { 1.0 - min(most, max(0, Double(pull)) / distance) }

    private func chrome(_ row: DownloadTask) -> some View {
        let asset = row.assetId.flatMap { gallery.assets[$0] }, all = room.free >= 372 // six buttons, one below the other
        return VStack {
            HStack(spacing: 12) {
                if room.column == nil { close }
                VStack(alignment: .leading, spacing: 1) { Text("@" + row.username).font(.headline).lineLimit(1); Text(row.takenAt > 0 ? Say.day(Date(timeIntervalSince1970: TimeInterval(row.takenAt))) : row.platform.label).font(.caption).opacity(0.8) }
                Spacer()
                if room.column == nil { info(row) }
            }
            Spacer()
            VStack(spacing: 10) {
                if row.type == .VIDEO { PlayingControls(playing: playing).padding(.horizontal, 14).padding(.top, 10).padding(.bottom, 2).glass(.rect(cornerRadius: 26)) }
                if !all { HStack(spacing: 12) { keys(row, asset); Spacer(); delete(row) } }
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 6).overlay { if room.column != nil { ColumnKeys { close; info(row); Spacer(); if all { keys(row, asset); delete(row) } } } }.foregroundStyle(.white)
        .background {
            VStack { LinearGradient(colors: [.black.opacity(0.5), .clear], startPoint: .top, endPoint: .bottom).frame(height: 130); Spacer(); LinearGradient(colors: [.clear, .black.opacity(0.5)], startPoint: .top, endPoint: .bottom).frame(height: 190) }
                .ignoresSafeArea().allowsHitTesting(false)
        }
    }

    private var close: some View { button("xmark", "Đóng") { dismiss() } }
    private func info(_ row: DownloadTask) -> some View { button("info", "Thông tin") { telling = row } }
    private func delete(_ row: DownloadTask) -> some View { button("trash", "Xoá") { Task { _ = await Library.delete([row], gallery, downloads) } } }
    @ViewBuilder private func keys(_ row: DownloadTask, _ asset: PHAsset?) -> some View {
        button("square.and.arrow.up", "Chia sẻ") { Task { await share(row) } }
        button(asset?.isFavorite == true ? "heart.fill" : "heart", "Yêu thích") { if let asset { Task { await gallery.like(asset, !asset.isFavorite) } } }
        tools(row)
    }

    private func tools(_ row: DownloadTask) -> some View {
        Menu {
            if row.type == .VIDEO {
                Section {
                    Button("Cắt video", systemImage: "scissors") { cutting = row }
                    Button("Lưu khung hình này", systemImage: "photo.badge.arrow.down") { let time = playing.time; make("Đã lưu khung hình") { try await Library.derive(row, "\(Int(time * 1000))ms", .IMAGE, .jpg, .shared) { try await Saver.frame(of: $0, at: time, to: $1) } } }
                    Button("Lưu bản không tiếng", systemImage: "speaker.slash") { make("Đã lưu bản không tiếng") { try await Library.derive(row, "muted", .VIDEO, .mp4, .shared) { try await Saver.silent($0, to: $1) } } }
                    Button("Tách âm thanh", systemImage: "waveform") { sound(row) }
                }
            }
            Section {
                Button("Đăng lại", systemImage: "arrow.2.squarepath") { repost(row) }
                if !row.caption.isEmpty { Button("Chép caption", systemImage: "text.quote") { UIPasteboard.general.string = row.caption; router.say("Đã chép caption") } }
                Button("Mở trang @\(row.username)", systemImage: "person.crop.circle") { dismiss(); router.open(row.platform, row.username) }
                if let url = URL(string: row.sourceUrl) { Link(destination: url) { Label("Mở trong \(row.platform.label)", systemImage: "arrow.up.forward.app") } }
            }
        } label: { Group { if busy { ProgressView().tint(.white) } else { Image(systemName: "ellipsis").font(.headline) } }.frame(width: 46, height: 46).glass(.circle) }.disabled(busy).accessibilityLabel("Công cụ")
    }

    private func button(_ symbol: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.headline).contentTransition(.symbolEffect(.replace)).frame(width: 46, height: 46).glass(.circle) }.accessibilityLabel(label)
    }

    private func share(_ row: DownloadTask) async {
        busy = true
        defer { busy = false }
        if let url = await Library.file(row, gallery) { playing.pause(); sharing = .init(urls: [url]) } else { router.say("Không đọc được file", "exclamationmark.triangle.fill", bad: true) }
    }
    private func repost(_ row: DownloadTask) { Repost.copy(row); router.say("Đã chép caption, dán vào ô nội dung", "doc.on.clipboard.fill"); Task { await share(row) } }

    private func make(_ done: String, _ work: @escaping () async throws -> Void) {
        busy = true
        Task {
            do { try await work(); router.say(done) } catch { router.say((AppError.of(error) ?? AppError(.UNKNOWN)).kind.text, "exclamationmark.triangle.fill", bad: true) }
            busy = false
        }
    }
    private func sound(_ row: DownloadTask) {
        let key = MediaItem.key(row.platform, row.postId, row.itemIndex, .AUDIO)
        if !Library.here(downloads.tasks.filter { $0.mediaKey == key && $0.status == .DONE }, gallery).isEmpty { return router.say("Đã có âm thanh của video này") }
        make("Đã tách âm thanh") { try await Library.derive(row, "sound", .AUDIO, .m4a, .shared) { try await Saver.sound(of: $0, to: $1) } }
    }
}

/// Files for the share sheet.
struct Shared: Identifiable { let id = UUID(); var urls: [URL] }

enum Repost {
    static func text(_ row: DownloadTask) -> String { (row.caption.isEmpty ? "" : row.caption + "\n\n") + "Nguồn: @" + row.username }
    @MainActor static func copy(_ row: DownloadTask) { UIPasteboard.general.string = text(row) }
}

struct ShareSheet: UIViewControllerRepresentable {
    let urls: [URL]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: urls, applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

/// The page grows out of the picture with this id, and shrinks back into it.
struct ZoomTo: ViewModifier {
    let id: AnyHashable?, space: Namespace.ID?
    func body(content: Content) -> some View { if let id, let space { content.zoomTarget(id, space) } else { content } }
}

private struct AssetPage: View {
    let asset: PHAsset?
    let front: Bool
    let playing: Playing
    let onTap: () -> Void
    let onNear: (Bool) -> Void
    @State private var image: UIImage?
    var body: some View {
        ZStack {
            if asset?.mediaType == .video {
                Saved(asset: asset, side: 1200, fit: true)
                if front { Screen(player: playing.player, floats: true) }
            } else if let image { Zoom(onTap: onTap, front: front, onNear: onNear) { Image(uiImage: image).resizable().aspectRatio(contentMode: .fit) } } else { Saved(asset: asset, side: 600, fit: true) }
        }
        .task(id: "\(asset?.localIdentifier ?? "") \(front)") {
            guard let asset else { return }
            if asset.mediaType == .video { if front { await playing.load(asset); if !Task.isCancelled { playing.play() } } } else if image == nil { image = await Library.image(asset, 2600) }
        }
        .onChange(of: front) { _, now in if !now { playing.pause() } }
    }
}

/// Everything known about a saved file.
struct InfoSheet: View {
    let row: DownloadTask
    var asset: PHAsset?
    @Environment(Router.self) private var router
    var body: some View {
        NavigationStack {
            List {
                Section {
                    line("Người đăng", "@" + row.username)
                    line("Nền tảng", row.platform.label)
                    if row.takenAt > 0 { line("Ngày đăng", Say.moment(Date(timeIntervalSince1970: TimeInterval(row.takenAt)))) }
                    line("Ngày tải", Say.moment(Date(ms: row.finishedAt)))
                }
                Section {
                    if let name = row.fileName { line("Tên file", name) }
                    if row.totalBytes > 0 { line("Dung lượng", Say.size(row.totalBytes)) }
                    if let asset {
                        line("Kích thước", "\(asset.pixelWidth) × \(asset.pixelHeight)")
                        if asset.duration > 0 { line("Thời lượng", Say.length(Int(asset.duration.rounded()))) }
                    }
                }
                if !row.caption.isEmpty { Section("Caption") { Text(row.caption).textSelection(.enabled); Button("Chép caption", systemImage: "text.quote") { UIPasteboard.general.string = row.caption; router.say("Đã chép caption") } } }
                if let url = URL(string: row.sourceUrl) { Section { Button("Chép link", systemImage: "link") { UIPasteboard.general.string = row.sourceUrl; router.say("Đã chép link") }; Link(destination: url) { Label("Mở trong \(row.platform.label)", systemImage: "arrow.up.forward.app") } } }
            }
            .navigationTitle("Thông tin").navigationBarTitleDisplayMode(.inline).barsOnTop()
        }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
    }
    private func line(_ label: String, _ value: String) -> some View { LabeledContent(label) { Text(value).textSelection(.enabled).multilineTextAlignment(.trailing) } }
}

// MARK: - Cutting

/// Keeps one part of a video. Nothing is encoded again, so it takes a moment and looks the same.
struct CutView: View {
    let row: DownloadTask
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accent) private var accent
    @Environment(Gallery.self) private var gallery
    @Environment(Router.self) private var router
    @State private var playing = Playing()
    @State private var strip: [UIImage] = []
    @State private var from = 0.0
    @State private var to = 0.0
    @State private var busy = false
    private static let least = 1.0

    var body: some View {
        let length = playing.length
        VStack(spacing: 18) {
            HStack {
                Button("Huỷ") { dismiss() }.frame(minHeight: 44)
                Spacer()
                Text("Cắt video").font(.headline)
                Spacer()
                Button("Huỷ") {}.hidden().accessibilityHidden(true)
            }
            .padding(.horizontal, 20)
            Screen(player: playing.player).frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(.rect).onTapGesture { playing.toggle() }
                .overlay { if !playing.going { PlayMark().allowsHitTesting(false) } }.accessibilityLabel("Xem thử").accessibilityAddTraits(.isButton)
            Text("\(Say.exact(from)) – \(Say.exact(to))").font(.title3.weight(.bold)).monospacedDigit().contentTransition(.numericText())
                .accessibilityLabel("Giữ \(Say.exact(to - from))")
            film(length)
            BigButton(title: "Lưu đoạn \(Say.exact(to - from))", symbol: "scissors", busy: busy) { save() }.disabled(length < Self.least || to - from >= length - 0.05).padding(.horizontal, 16)
            Text("Video gốc vẫn còn. Chất lượng không đổi.").font(.footnote).foregroundStyle(.secondary)
        }
        .foregroundStyle(.white).padding(.vertical, 8).background(Color.black.ignoresSafeArea()).preferredColorScheme(.dark)
        .task {
            guard let asset = row.assetId.flatMap({ gallery.assets[$0] }) else { return dismiss() }
            await playing.load(asset)
            to = playing.length
            playing.play()
            if let film = playing.player.currentItem?.asset { await draw(film) }
        }
        .onChange(of: playing.time) { _, now in if playing.going, to > 0, now >= to || now < from - 0.3 { playing.seek(from) } }
        .onDisappear { playing.stop() }
        .sensoryFeedback(.selection, trigger: Int(from * 2) + Int(to * 2) * 10_000)
    }

    private func film(_ length: Double) -> some View {
        GeometryReader { area in
            let width = area.size.width - 40, start = length > 0 ? from / length * width : 0, end = length > 0 ? to / length * width : width, now = length > 0 ? min(max(playing.time, from), to) / length * width : 0
            ZStack(alignment: .leading) {
                HStack(spacing: 0) { ForEach(0..<8, id: \.self) { i in Group { if strip.indices.contains(i) { Image(uiImage: strip[i]).resizable().aspectRatio(contentMode: .fill) } else { Color.white.opacity(0.12) } }.frame(width: width / 8, height: 60).clipped() } }
                    .overlay(alignment: .leading) { Color.black.opacity(0.65).frame(width: max(0, start)) }.overlay(alignment: .trailing) { Color.black.opacity(0.65).frame(width: max(0, width - end)) }
                    .clipShape(.rect(cornerRadius: 10)).padding(.leading, 20)
                RoundedRectangle(cornerRadius: 12).strokeBorder(Color.white, lineWidth: 4).frame(width: max(0, end - start) + 40, height: 68).offset(x: start).allowsHitTesting(false)
                Capsule().fill(accent.field.one).frame(width: 4, height: 72).offset(x: 18 + now).allowsHitTesting(false)
                handle("chevron.compact.left", "Bắt đầu", from) { from = min(max(0, $0), to - Self.least); playing.seek(from) }.offset(x: start)
                    .gesture(drag(width, length) { from = min(max(0, $0), to - Self.least); playing.seek(from) })
                handle("chevron.compact.right", "Kết thúc", to) { to = max(min(length, $0), from + Self.least); playing.seek(to) }.offset(x: 20 + end)
                    .gesture(drag(width, length) { to = max(min(length, $0), from + Self.least); playing.seek(to) })
            }
            .coordinateSpace(.named("film"))
        }
        .frame(height: 72).padding(.horizontal, 16).disabled(length < Self.least)
    }

    private func drag(_ width: CGFloat, _ length: Double, _ move: @escaping (Double) -> Void) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named("film")).onChanged { playing.pause(); move((Double($0.location.x) - 20) / width * length) }.onEnded { _ in playing.seek(from); playing.play() }
    }
    private func handle(_ symbol: String, _ label: String, _ value: Double, _ move: @escaping (Double) -> Void) -> some View {
        Image(systemName: symbol).font(.title3.weight(.heavy)).foregroundStyle(.black).frame(width: 20, height: 68).background(.white, in: .rect(cornerRadius: 8)).padding(.horizontal, 12).contentShape(.rect).padding(.horizontal, -12)
            .accessibilityElement().accessibilityLabel(label).accessibilityValue(Say.exact(value)).accessibilityAdjustableAction { move(value + ($0 == .increment ? 0.5 : -0.5)) }
    }

    private func draw(_ film: AVAsset) async {
        let maker = AVAssetImageGenerator(asset: film)
        maker.appliesPreferredTrackTransform = true
        maker.maximumSize = CGSize(width: 240, height: 240)
        for i in 0..<8 {
            guard !Task.isCancelled, let image = try? await maker.image(at: CMTime(seconds: playing.length * (Double(i) + 0.5) / 8, preferredTimescale: 600)).image else { return }
            strip.append(UIImage(cgImage: image))
        }
    }

    private func save() {
        busy = true
        playing.pause()
        Task {
            do {
                let part = from...to
                try await Library.derive(row, "\(Int(from * 1000))-\(Int(to * 1000))ms", .VIDEO, .mp4, .shared) { try await Saver.cut($0, part, to: $1) }
                dismiss()
                router.say("Đã lưu đoạn cắt")
            } catch { router.say((AppError.of(error) ?? AppError(.UNKNOWN)).kind.text, "exclamationmark.triangle.fill", bad: true) }
            busy = false
        }
    }
}
