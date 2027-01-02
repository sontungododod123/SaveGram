import SwiftUI

/// Going through what takes space with one thumb: right keeps, left deletes. Nothing is gone before the end.
struct CleanView: View {
    enum Pile: String, CaseIterable, Identifiable { case heavy, twins, old; var id: Self { self } }
    private static let most = 200
    @Environment(Downloads.self) private var downloads
    @Environment(Gallery.self) private var gallery
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var piles: [Pile: [DownloadTask]] = [:]
    @State private var pile: Pile?
    /// What was decided so far, in the order of the pile: true to delete.
    @State private var decided: [Bool] = []
    @State private var over = false
    /// Taken out of the heap again at the end.
    @State private var rescued = Set<Int>()
    @State private var slide: CGSize = .zero
    @State private var busy = false
    /// A card is on its way out.
    @State private var flying = false
    @Environment(\.room) private var room

    var body: some View {
        Group { if let pile, let files = piles[pile] { if over || decided.count >= files.count { review(files) } else { deck(files) } } else { choice } }
            .navigationTitle("Dọn nhanh").navigationBarTitleDisplayMode(.inline)
            .toolbar { if pile != nil, !over { ToolbarItem(placement: .topBarTrailing) { Button("Xong", systemImage: "checkmark") { withAnimation { over = true } }.disabled(decided.isEmpty) } } }
            .toolbar(pile == nil ? .automatic : .hidden, for: .tabBar)
            .task { if piles.isEmpty { await sort() } }
    }

    private func sort() async {
        await gallery.look(for: downloads.history.compactMap(\.assetId))
        let files = Library.here(downloads.history, gallery)
        piles[.heavy] = Array(files.stable { $0.totalBytes > $1.totalBytes }.prefix(Self.most))
        piles[.old] = Array(files.reversed().prefix(Self.most))
        piles[.twins] = await twins(files) { await Library.fingerprint($0, gallery) }
    }

    private var choice: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Vuốt phải để giữ, vuốt trái để xoá. Chỉ xoá khi bạn xác nhận ở cuối, và vẫn lấy lại được trong app Ảnh suốt 30 ngày.").font(.subheadline).foregroundStyle(.secondary).padding(.bottom, 8)
                ForEach(Pile.allCases) { one in
                    let files = piles[one]
                    Button { withAnimation { (pile, decided, rescued, over) = (one, [], [], false) } } label: {
                        HStack(spacing: 16) {
                            Image(systemName: one.symbol).font(.title2.weight(.semibold)).foregroundStyle(.tint).frame(width: 34)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(one.title).font(.headline)
                                Text(one.about).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.leading)
                                if let files { Text(files.isEmpty ? "Không có file nào" : "\(files.count) file, \(Say.size(files.reduce(0) { $0 + $1.totalBytes }))").font(.subheadline.weight(.semibold)).padding(.top, 2) }
                            }
                            Spacer(minLength: 0)
                            if files == nil { ProgressView() } else { Image(systemName: "chevron.right").foregroundStyle(.tertiary) }
                        }
                        .padding(18).background(Paint.quiet, in: .rect(cornerRadius: 22, style: .continuous))
                    }
                    .buttonStyle(Press()).disabled(files?.isEmpty != false)
                }
            }
            .padding(20)
        }
        .readable()
    }

    private func deck(_ files: [DownloadTask]) -> some View {
        let at = decided.count, row = files[at], freed = zip(files, decided).reduce(0) { $0 + ($1.1 ? $1.0.totalBytes : 0) }
        return VStack(spacing: 16) {
            VStack(spacing: 6) {
                ProgressView(value: Double(at), total: Double(files.count)).animation(.easeOut, value: at)
                HStack { Text("Còn \(files.count - at) file"); Spacer(); Text("Sẽ trống \(Say.size(freed))").foregroundStyle(freed > 0 ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary)) }.font(.subheadline.weight(.semibold)).monospacedDigit().contentTransition(.numericText())
            }
            GeometryReader { area in
                let width = area.size.width, share = max(-1, min(1, slide.width / (width * 0.3)))
                ZStack {
                    if files.indices.contains(at + 1) { Card(row: files[at + 1]).scaleEffect(0.93 + 0.07 * abs(share)).opacity(0.6 + 0.4 * abs(share)) }
                    Card(row: row).id(row.id)
                        .overlay(alignment: share < 0 ? .topTrailing : .topLeading) {
                            Text(share < 0 ? "Xoá" : "Giữ").font(.title.weight(.black)).foregroundStyle(.white).padding(.horizontal, 20).padding(.vertical, 8).background(share < 0 ? Color.red : Paint.good, in: .capsule).padding(20).opacity(abs(share))
                        }
                        .offset(slide).rotationEffect(.degrees(slide.width / 22), anchor: .bottom)
                        .gesture(DragGesture().onChanged { slide = $0.translation }.onEnded { drag in
                            let far = abs(drag.translation.width) > width * 0.3 || abs(drag.predictedEndTranslation.width) > width
                            if far { decide(drag.translation.width < 0) } else { withAnimation(.spring(response: 0.35, dampingFraction: 0.7)) { slide = .zero } }
                        })
                        .accessibilityLabel("\(row.type.label) của \(row.username), \(Say.size(row.totalBytes))")
                }
            }
            HStack(spacing: 14) {
                key("Xoá", "trash.fill", .red) { decide(true) }
                Button { guard !decided.isEmpty else { return }; withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { _ = decided.removeLast() } } label: { Image(systemName: "arrow.uturn.backward").font(.headline).frame(width: 56, height: 56).background(Paint.quiet, in: .circle) }.buttonStyle(Press()).disabled(decided.isEmpty).opacity(decided.isEmpty ? 0.4 : 1).accessibilityLabel("Hoàn tác")
                key("Giữ", "checkmark", Paint.good) { decide(false) }
            }
        }
        .padding(.horizontal, 20).padding(.vertical, 12).frame(maxWidth: 560)
        .sensoryFeedback(trigger: decided.count) { old, new in new > old ? (decided.last == true ? .impact(weight: .heavy) : .impact(weight: .light)) : .selection }
    }
    private func key(_ title: String, _ symbol: String, _ color: Color, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(title, systemImage: symbol).font(.headline).foregroundStyle(color).frame(maxWidth: .infinity, minHeight: 56).background(Paint.quiet, in: .capsule) }.buttonStyle(Press())
    }
    private func decide(_ delete: Bool) {
        guard !flying else { return } // the next card has not been seen yet
        flying = true
        withAnimation(.easeOut(duration: 0.2)) { slide = CGSize(width: delete ? -700 : 700, height: slide.height) } completion: { flying = false; slide = .zero; decided.append(delete) }
    }

    private func review(_ files: [DownloadTask]) -> some View {
        let heap = zip(files, decided).filter { $0.1 }.map { $0.0 }, going = heap.filter { !rescued.contains($0.id) }, bytes = going.reduce(0) { $0 + $1.totalBytes }
        return ScrollView {
            if heap.isEmpty { ContentUnavailableView("Bạn giữ lại tất cả", systemImage: "checkmark.circle", description: Text("Không có file nào bị xoá.")).padding(.top, 60) } else {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Xoá \(going.count) file này?").font(.title.weight(.heavy))
                    Text("Bấm vào file muốn giữ lại.").foregroundStyle(.secondary)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: room.cells), spacing: 4) {
                        ForEach(heap) { row in
                            let safe = rescued.contains(row.id)
                            Button { withAnimation { if rescued.remove(row.id) == nil { rescued.insert(row.id) } } } label: {
                                Thumb(row: row, side: 400).aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 12)).opacity(safe ? 0.35 : 1)
                                    .overlay { if safe { Label("Giữ", systemImage: "checkmark").font(.subheadline.weight(.bold)).foregroundStyle(Paint.good) } }
                            }
                            .buttonStyle(Press()).accessibilityLabel("\(row.type.label) của \(row.username)").accessibilityAddTraits(safe ? [] : .isSelected)
                        }
                    }
                }
                .padding(20)
            }
        }
        .safeAreaInset(edge: .bottom) {
            BigButton(title: going.isEmpty ? "Đóng" : "Xoá, trống thêm \(Say.size(bytes))", symbol: going.isEmpty ? "checkmark" : "trash.fill", busy: busy) {
                guard !going.isEmpty else { return dismiss() }
                Task { busy = true; if await Library.delete(going, gallery, downloads) { dismiss(); router.say("Đã dọn được \(Say.size(bytes))", "sparkles") }; busy = false }
            }
            .padding(.horizontal, 16).padding(.vertical, 10).background(.bar)
        }
    }

    private struct Thumb: View {
        let row: DownloadTask, side: CGFloat
        var fit = false
        @Environment(Gallery.self) private var gallery
        var body: some View { if row.type == .AUDIO { ZStack { row.platform.field.base; Image(systemName: "waveform").font(.largeTitle.weight(.bold)).foregroundStyle(.white) } } else { Saved(asset: row.assetId.flatMap { gallery.assets[$0] }, side: side, fit: fit) } }
    }
    private struct Card: View {
        let row: DownloadTask
        var body: some View {
            Thumb(row: row, side: 1100).overlay(alignment: .bottom) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) { Text("@" + row.username).font(.headline).lineLimit(1); Text(Say.day(Date(ms: row.finishedAt))).font(.footnote).opacity(0.85) }
                    Spacer()
                    Text(Say.size(row.totalBytes)).font(.title3.weight(.heavy)).monospacedDigit()
                }
                .foregroundStyle(.white).padding(18).padding(.top, 40).background { LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .top, endPoint: .bottom) }
            }
            .overlay { if row.type == .VIDEO { PlayMark() } }
            .clipShape(.rect(cornerRadius: 28, style: .continuous)).contentShape(.rect)
        }
    }
}

private extension CleanView.Pile {
    var title: String { switch self { case .heavy: "File nặng nhất"; case .twins: "File trùng nhau"; case .old: "Lưu từ lâu" } }
    var about: String { switch self { case .heavy: "Xoá vài file là trống được nhiều nhất."; case .twins: "Giống hệt một file khác. Bản cũ nhất không nằm ở đây."; case .old: "Những thứ lưu từ lâu, có thể không còn cần." } }
    var symbol: String { switch self { case .heavy: "scalemass.fill"; case .twins: "square.on.square"; case .old: "clock.fill" } }
}
