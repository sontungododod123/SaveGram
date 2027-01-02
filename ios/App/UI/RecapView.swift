import SwiftUI

/// What was saved in a month or a year, told like a story.
struct RecapView: View {
    let period: Period
    private enum Page: Hashable { case cover, amount, page, time, tags, sum }
    private static let stay = 5.5
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accent) private var accent
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Downloads.self) private var downloads
    @Environment(Gallery.self) private var gallery
    @Environment(Settings.self) private var settings
    @Environment(Pages.self) private var pinned
    @State private var recap: Recap?
    @State private var pictures: [UIImage] = []
    @State private var at = 0
    @State private var told = 0.0
    @State private var held = false
    @State private var sharing: Shared?
    @State private var pull: CGFloat = 0
    @Environment(\.room) private var room

    private var pages: [Page] {
        guard let recap else { return [] }
        return recap.hashtags.isEmpty ? [.cover, .amount, .page, .time, .sum] : [.cover, .amount, .page, .time, .tags, .sum]
    }

    var body: some View {
        ZStack {
            if let recap, pages.indices.contains(at) {
                let page = pages[at]
                Backdrop(field: page == .page ? recap.pages[0].platform.field : accent.field, turn: at).ignoresSafeArea()
                Group {
                    switch page {
                    case .cover: cover(recap)
                    case .amount: amount(recap)
                    case .page: favourite(recap)
                    case .time: Months(recap: recap)
                    case .tags: tags(recap)
                    case .sum: sum(recap)
                    }
                }
                .foregroundStyle(.white).id(at).transition(still ? .opacity : .opacity.combined(with: .offset(y: 26)))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).padding(.horizontal, 28).padding(.top, 70)
            } else { Color.black.ignoresSafeArea() }
        }
        .contentShape(.rect)
        .onTapGesture { place in if !held { go(place.x < room.width / 3 ? -1 : 1) } }
        .onHold { on in if on { held = true } else { Task { try? await Task.sleep(for: .seconds(0.15)); held = false } } }
        .overlay(alignment: .top) { top }
        .simultaneousGesture(DragGesture(minimumDistance: 30).onEnded { drag in
            let way = drag.translation
            if abs(way.width) > 50, abs(way.width) > abs(way.height) * 1.5 { go(way.width < 0 ? 1 : -1) }
        })
        .offset(y: pull).scaleEffect(1 - min(0.15, pull / 1500))
        .modifier(PullAway(pull: $pull) { dismiss() })
        .preferredColorScheme(.dark).statusBarHidden().presentationBackground(.clear).notes(below: 72)
        .task {
            recap = Recap(downloads.tasks, period) { row in row.assetId.flatMap { gallery.assets[$0]?.isFavorite } ?? false }
            guard let recap else { return dismiss() }
            settings.now.recapSeen = period.key
            for asset in recap.pictures.lazy.compactMap({ $0.assetId.flatMap { gallery.assets[$0] } }).prefix(6) { if let image = await Library.image(asset, 500) { pictures.append(image) } }
        }
        .task(id: "\(at) \(held || pull > 0) \(sharing == nil) \(recap == nil)") {
            // The last page stays until somebody closes it.
            guard recap != nil, !held, pull == 0, sharing == nil, at < pages.count - 1, !UIAccessibility.isVoiceOverRunning else { return }
            while told < 1 { guard (try? await Task.sleep(for: .milliseconds(50))) != nil else { return }; told += 0.05 / Self.stay }
            go(1)
        }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .sensoryFeedback(.selection, trigger: at)
        .accessibilityAction(named: "Trang sau") { go(1) }.accessibilityAction(named: "Trang trước") { go(-1) }
    }

    private func go(_ step: Int) {
        guard pages.indices.contains(at + step) else { if step < 0 { told = 0 }; return }
        withAnimation(.easeOut(duration: 0.4)) { at += step; told = 0 }
    }

    private var top: some View {
        VStack(spacing: 10) {
            HStack(spacing: 4) {
                ForEach(pages.indices, id: \.self) { i in
                    GeometryReader { area in Capsule().fill(.white.opacity(0.3)).overlay(alignment: .leading) { Capsule().fill(.white).frame(width: area.size.width * (i < at ? 1 : i == at ? (i == pages.count - 1 ? 1 : told) : 0)) } }.frame(height: 3)
                }
            }
            .accessibilityHidden(true)
            HStack { Spacer(); Button { dismiss() } label: { Image(systemName: "xmark").font(.headline).foregroundStyle(.white).frame(width: 46, height: 46).glass(.circle) }.accessibilityLabel("Đóng") }
        }
        .padding(.horizontal, 14).padding(.top, 8)
    }

    private func title(_ text: String) -> some View { Text(text).font(.title2.weight(.bold)).opacity(0.9) }

    private func cover(_ recap: Recap) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            title("SaveGram của bạn")
            Text("Nhìn lại\n\(recap.period.words)").font(.system(size: 54, weight: .black)).tracking(-1.5).minimumScaleFactor(0.6)
            Text("Giữ màn hình để dừng, bấm hoặc vuốt để xem tiếp.").font(.subheadline).opacity(0.8)
        }
        .frame(maxHeight: .infinity, alignment: .bottomLeading).padding(.bottom, 60)
    }

    private func amount(_ recap: Recap) -> some View {
        VStack(alignment: .leading, spacing: 18) {
            title("Bạn đã lưu")
            CountUp(to: recap.files).font(.system(size: 92, weight: .black)).tracking(-3).minimumScaleFactor(0.5).lineLimit(1)
            Text("file, tổng cộng \(Say.size(recap.bytes))").font(.title3.weight(.semibold))
            VStack(alignment: .leading, spacing: 8) {
                ForEach([MediaType.IMAGE, .VIDEO, .AUDIO].filter { recap.kinds[$0] != nil }, id: \.self) { kind in Text("\(Say.number(recap.kinds[kind] ?? 0)) \(kind.label.lowercased())").font(.title3) }
                Text("từ \(recap.pages.count) trang").font(.title3)
            }
            .opacity(0.9).padding(.top, 10)
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }

    private func favourite(_ recap: Recap) -> some View {
        let first = recap.pages[0], rest = Array(recap.pages.dropFirst().prefix(4))
        return VStack(alignment: .leading, spacing: 20) {
            title("Trang bạn lưu nhiều nhất")
            HStack(spacing: 18) {
                Remote(address: pinned.page(first.platform, first.username)?.avatarUrl, side: 300).frame(width: 84, height: 84).overlay { if pinned.page(first.platform, first.username)?.avatarUrl == nil { ZStack { first.platform.field.two; Image(systemName: first.platform.symbol).font(.title.weight(.bold)) } } }.clipShape(.circle).overlay { Circle().stroke(.white, lineWidth: 3) }
                VStack(alignment: .leading, spacing: 2) { Text("@" + first.username).font(.title.weight(.black)).lineLimit(1).minimumScaleFactor(0.6); Text("\(first.files) file").font(.title3.weight(.semibold)).opacity(0.9) }
            }
            VStack(alignment: .leading, spacing: 14) {
                ForEach(rest, id: \.username) { page in
                    VStack(alignment: .leading, spacing: 5) {
                        HStack { Text("@" + page.username).lineLimit(1); Spacer(); Text("\(page.files)").monospacedDigit() }.font(.headline)
                        GeometryReader { area in Capsule().fill(.white.opacity(0.85)).frame(width: max(8, area.size.width * CGFloat(page.files) / CGFloat(max(1, first.files)))) }.frame(height: 8)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .padding(.top, 10)
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }

    private func tags(_ recap: Recap) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            title("Hashtag bạn gặp nhiều nhất").padding(.bottom, 8)
            ForEach(Array(recap.hashtags.prefix(6).enumerated()), id: \.element.name) { i, tag in
                HStack(alignment: .firstTextBaseline) { Text(tag.name).font(.system(size: CGFloat(40 - i * 4), weight: .black)).lineLimit(1).minimumScaleFactor(0.5); Spacer(); Text("\(tag.posts) bài").font(.subheadline.weight(.semibold)).opacity(0.85) }.accessibilityElement(children: .combine)
            }
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }

    private func sum(_ recap: Recap) -> some View {
        VStack(spacing: 22) {
            Card(recap: recap, pictures: pictures, field: accent.field).clipShape(.rect(cornerRadius: 28, style: .continuous)).shadow(color: .black.opacity(0.25), radius: 24, y: 10)
            Button { share(recap) } label: { Label("Chia sẻ", systemImage: "square.and.arrow.up").font(.headline).foregroundStyle(accent.field.base).frame(maxWidth: .infinity, minHeight: 54).background(.white, in: .capsule) }.buttonStyle(Press())
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }

    private func share(_ recap: Recap) {
        let maker = ImageRenderer(content: Card(recap: recap, pictures: pictures, field: accent.field).foregroundStyle(.white).frame(width: 360))
        maker.scale = 3
        let file = URL.temporaryDirectory.appending(path: "SaveGram \(recap.period.key).png")
        guard let data = maker.uiImage?.pngData(), (try? data.write(to: file)) != nil else { return }
        sharing = Shared(urls: [file])
    }

    /// The whole of it on one card, also to be given away.
    private struct Card: View {
        let recap: Recap, pictures: [UIImage], field: Field
        var body: some View {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 2) { Text(recap.period.words.prefix(1).uppercased() + recap.period.words.dropFirst()).font(.title.weight(.black)); Text("với SaveGram").font(.subheadline.weight(.semibold)).opacity(0.85) }
                if !pictures.isEmpty {
                    Grid(horizontalSpacing: 4, verticalSpacing: 4) {
                        ForEach(0..<(pictures.count + 2) / 3, id: \.self) { line in
                            GridRow { ForEach(0..<3, id: \.self) { i in Color.clear.aspectRatio(1, contentMode: .fit).overlay { if pictures.indices.contains(line * 3 + i) { Image(uiImage: pictures[line * 3 + i]).resizable().aspectRatio(contentMode: .fill) } }.clipShape(.rect(cornerRadius: 10)) } }
                        }
                    }
                }
                HStack(alignment: .top, spacing: 20) {
                    fact("\(Say.number(recap.files))", "file")
                    fact("\(recap.pages.count)", "trang")
                    fact("@" + recap.pages[0].username, "lưu nhiều nhất")
                }
            }
            .padding(22).frame(maxWidth: .infinity, alignment: .leading)
            .background { ZStack { field.base; RadialGradient(colors: [field.two.opacity(0.85), .clear], center: .bottomTrailing, startRadius: 0, endRadius: 420); RadialGradient(colors: [field.one.opacity(0.6), .clear], center: .topTrailing, startRadius: 0, endRadius: 260) } }
        }
        private func fact(_ value: String, _ label: String) -> some View { VStack(alignment: .leading, spacing: 0) { Text(value).font(.title3.weight(.black)).lineLimit(1).minimumScaleFactor(0.6); Text(label).font(.caption).opacity(0.85) } }
    }

    /// When most was saved. The bars grow one after the other.
    private struct Months: View {
        let recap: Recap
        @State private var up = false
        var body: some View {
            let most = max(1, recap.steps.max() ?? 1)
            VStack(alignment: .leading, spacing: 20) {
                Text("Bận rộn nhất").font(.title2.weight(.bold)).opacity(0.9)
                Text(recap.period.name(recap.best)).font(.system(size: 52, weight: .black)).tracking(-1.5)
                Text("\(recap.steps[recap.best]) file").font(.title3.weight(.semibold))
                HStack(alignment: .bottom, spacing: recap.period.year ? 6 : 2) {
                    ForEach(recap.steps.indices, id: \.self) { i in
                        VStack(spacing: 6) {
                            UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4).fill(.white.opacity(i == recap.best ? 1 : 0.45)).frame(height: up ? max(3, 190 * CGFloat(recap.steps[i]) / CGFloat(most)) : 3)
                                .animation(.spring(response: 0.6, dampingFraction: 0.75).delay(Double(i) * 0.4 / Double(recap.steps.count)), value: up)
                            if recap.period.year { Text("\(i + 1)").font(.caption2.weight(.semibold)).opacity(0.8) }
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
                .frame(height: 220, alignment: .bottom)
                .accessibilityElement().accessibilityLabel(recap.steps.enumerated().filter { $0.element > 0 }.map { "\(recap.period.name($0.offset)): \($0.element) file" }.joined(separator: ", "))
                if !recap.period.year { HStack { Text("Ngày 1"); Spacer(); Text("Ngày \(recap.steps.count)") }.font(.caption.weight(.semibold)).opacity(0.8) }
            }
            .frame(maxHeight: .infinity, alignment: .center).onAppear { up = true }
        }
    }

    private struct CountUp: View {
        let to: Int
        @State private var now = 0
        var body: some View { Text(Say.number(now)).monospacedDigit().contentTransition(.numericText(value: Double(now))).accessibilityLabel(Say.number(to)).task { try? await Task.sleep(for: .seconds(0.25)); withAnimation(.easeOut(duration: 1.1)) { now = to } } }
    }

    /// The lights move on with every page.
    private struct Backdrop: View {
        let field: Field, turn: Int
        var body: some View {
            GeometryReader { area in
                let reach = max(area.size.width, area.size.height), one = Angle.degrees(Double(turn) * 70 - 60).radians, two = Angle.degrees(Double(turn) * -55 + 120).radians
                ZStack {
                    field.base
                    Circle().fill(RadialGradient(colors: [field.two.opacity(0.85), .clear], center: .center, startRadius: 0, endRadius: reach * 0.45)).frame(width: reach, height: reach).offset(x: cos(two) * reach * 0.35, y: sin(two) * reach * 0.4)
                    Circle().fill(RadialGradient(colors: [field.one.opacity(0.6), .clear], center: .center, startRadius: 0, endRadius: reach * 0.4)).frame(width: reach, height: reach).offset(x: cos(one) * reach * 0.35, y: sin(one) * reach * 0.4)
                }
                .frame(width: area.size.width, height: area.size.height).clipped()
            }
            .animation(.easeInOut(duration: 1.2), value: turn)
        }
    }
}
