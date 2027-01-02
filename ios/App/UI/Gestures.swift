import SwiftUI

/// A pan sideways on part of a screen that also scrolls up and down. It is UIKit's, as it has to agree with the scrolling and with the swipe that goes
/// back, which starts anywhere from iOS 26 on: it only begins in a direction that `may` allows, and leaves everything else to those two.
struct SidePan: UIViewRepresentable {
    /// 1 is on to the next, with the finger going left; -1 is back.
    let may: (Int) -> Bool
    let move: (CGFloat) -> Void
    /// How far the finger came, and its speed. A pan that was cut off ends with nothing.
    let end: (CGFloat, CGFloat) -> Void

    /// Lies behind the content and only tells where that is. The pan itself belongs to the list around it, which gets the touches.
    final class Place: UIView, UIGestureRecognizerDelegate {
        var pan: SidePan?
        private lazy var recognizer = UIPanGestureRecognizer(target: self, action: #selector(panned))

        override func didMoveToWindow() {
            super.didMoveToWindow()
            recognizer.view?.removeGestureRecognizer(recognizer)
            guard let window else { return }
            recognizer.delegate = self
            recognizer.maximumNumberOfTouches = 1
            var above = superview
            while let one = above, !(one is UIScrollView) { above = one.superview }
            (above ?? window).addGestureRecognizer(recognizer)
        }

        @objc private func panned() {
            let way = recognizer.translation(in: nil).x
            switch recognizer.state {
            case .began, .changed: pan?.move(way)
            case .ended: pan?.end(way, recognizer.velocity(in: nil).x)
            case .cancelled, .failed: pan?.end(0, 0)
            default: break
            }
        }

        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            // What begins at the edge goes back.
            guard bounds.contains(touch.location(in: self)), touch.location(in: nil).x > 24 else { return false }
            // A row that scrolls sideways itself keeps its touches.
            var view = touch.view
            while let one = view, one !== gesture.view {
                if let row = one as? UIScrollView, row.contentSize.width > row.bounds.width + 1 { return false }
                view = one.superview
            }
            return true
        }
        override func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            guard gesture === recognizer else { return super.gestureRecognizerShouldBegin(gesture) }
            let speed = recognizer.velocity(in: nil)
            return abs(speed.x) > abs(speed.y) * 1.4 && pan?.may(speed.x < 0 ? 1 : -1) == true
        }
        /// The list and the swipe back wait until this one has said no, which it does with the first move.
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
            guard other is UIPanGestureRecognizer, let its = other.view else { return false }
            return isDescendant(of: its)
        }
    }

    func makeUIView(context: Context) -> Place { let place = Place(); place.pan = self; return place }
    func updateUIView(_ place: Place, context: Context) { place.pan = self }
}

/// Pulled to the left a row shows what takes it away, pulled far it goes at once: what lists do, for rows and cards that are not in one.
private struct SwipeAway: ViewModifier {
    let title: String, symbol: String
    let act: () -> Void
    private static let open: CGFloat = 84
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var way: CGFloat = 0
    @State private var rest: CGFloat = 0
    @State private var width: CGFloat = 1

    func body(content: Content) -> some View {
        let far = -way > width * 0.55
        content
            .overlay { if rest != 0 { Color.clear.contentShape(.rect).onTapGesture { settle(0) } } }
            .offset(x: way)
            .background(alignment: .trailing) {
                if way < -8 {
                    Button(action: go) {
                        Image(systemName: symbol).font(.headline).foregroundStyle(.white).scaleEffect(far ? 1.25 : 1).animation(.spring(response: 0.25, dampingFraction: 0.6), value: far)
                            .frame(maxWidth: .infinity, maxHeight: .infinity).background(.red, in: .rect(cornerRadius: 20, style: .continuous))
                    }
                    .buttonStyle(.plain).frame(width: -way - 8).padding(.trailing, 8).padding(.vertical, 2).accessibilityHidden(true)
                }
            }
            .background { SidePan(may: { $0 > 0 || rest != 0 }, move: { way = min(0, rest + $0) }, end: ended) }
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .sensoryFeedback(.impact, trigger: far) { _, now in now }
            .accessibilityAction(named: title, act)
    }
    private func ended(_ moved: CGFloat, _ speed: CGFloat) {
        if moved == 0, speed == 0 { return settle(rest) } // cut off
        if -way > width * 0.55 || -way > Self.open && speed < -1400 { go() } else { settle(speed > 200 || -way < Self.open * 0.5 ? 0 : -Self.open) }
    }
    private func settle(_ to: CGFloat) { rest = to; withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) { way = to } }
    private func go() { withAnimation(still ? nil : .easeOut(duration: 0.18)) { way = -width - 20 } completion: { act() } }
}
extension View {
    func swipeAway(_ title: String, _ symbol: String = "xmark", _ act: @escaping () -> Void) -> some View { modifier(SwipeAway(title: title, symbol: symbol, act: act)) }
}

/// Pulling a page down closes it, and pulling it up does what `up` says. `pull` is how far it has come, less than nothing on the way up.
struct PullAway: ViewModifier {
    /// Up to here nothing happens when the finger is lifted.
    static let far: CGFloat = 64
    @Binding var pull: CGFloat
    /// Whether it closes. The system's own way for pages that grew out of a picture does not begin next to this gesture.
    var on = true
    /// Something is enlarged, and the finger moves it about.
    var near = false
    var up: (() -> Void)?
    let close: () -> Void
    @GestureState private var drag: DragGesture.Value?
    /// Whether this drag goes up or down, settled by its first move. One that began sideways turns the pages.
    @State private var upright: Bool?
    /// What `on` was when it began: the page may have become another one meanwhile.
    @State private var closes = false
    /// The finger was lifted, rather than the touch taken away by something else.
    @State private var lifted = false

    func body(content: Content) -> some View {
        content.simultaneousGesture(DragGesture(minimumDistance: 24).updating($drag) { now, state, _ in state = now }.onEnded { _ in lifted = true }, including: near ? .subviews : .all)
            .onChange(of: drag) { last, now in
                guard let now else { return finish(last) }
                let way = now.translation
                if upright == nil { (upright, closes, lifted) = (abs(way.height) > abs(way.width) * 1.5, on, false) }
                guard upright == true else { return }
                if way.height > 0 { pull = closes ? way.height : 0 } else { pull = up == nil ? 0 : way.height * 0.6 }
            }
            .sensoryFeedback(.impact, trigger: pull < -Self.far) { _, now in now }
    }
    private func finish(_ last: DragGesture.Value?) {
        upright = nil
        if lifted, pull > 120 || pull > 20 && (last?.predictedEndTranslation.height ?? 0) > 400 { return close() }
        if lifted, pull < -Self.far { up?() }
        if pull != 0 { withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { pull = 0 } }
    }
}

/// What pulling up will do. The ring is full once the finger may let go.
struct UpHint: View {
    let pull: CGFloat, symbol: String, words: String
    var body: some View {
        let share = min(1, Double(-pull / PullAway.far))
        if share > 0.1 {
            HStack(spacing: 10) {
                ZStack {
                    Circle().stroke(.white.opacity(0.25), lineWidth: 3)
                    Circle().trim(from: 0, to: share).stroke(.white, style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90))
                    Image(systemName: symbol).font(.footnote.weight(.black)).scaleEffect(share == 1 ? 1.2 : 0.9)
                }
                .frame(width: 32, height: 32)
                Text(share == 1 ? "Thả tay để \(words)" : "Kéo lên để \(words)").font(.subheadline.weight(.semibold))
            }
            .foregroundStyle(.white).padding(.leading, 10).padding(.trailing, 18).padding(.vertical, 9).glass()
            .animation(.spring(response: 0.25, dampingFraction: 0.6), value: share == 1).opacity(min(1, share * 2))
            .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 12).allowsHitTesting(false).accessibilityHidden(true)
        }
    }
}

/// Puts `then` on where it applies.
struct Maybe<Then: ViewModifier>: ViewModifier {
    let on: Bool, then: Then
    func body(content: Content) -> some View { if on { content.modifier(then) } else { content } }
}

/// Two taps on the left or right half of a video go five seconds back or on.
struct Skips: ViewModifier {
    let skip: (Double) -> Void
    @State private var side = 1.0
    @State private var count = 0
    @State private var width: CGFloat = 390
    private struct Now { var seen = 0.0; var size = 0.7; var turn = 0.0 }
    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }.onTapGesture(count: 2) { place in
            side = place.x < width / 2 ? -1 : 1
            count += 1
            skip(5 * side)
        }
        .overlay(alignment: side < 0 ? .leading : .trailing) {
            Image(systemName: side < 0 ? "gobackward.5" : "goforward.5").font(.system(size: 46, weight: .semibold)).foregroundStyle(.white).shadow(radius: 8)
                .keyframeAnimator(initialValue: Now(), trigger: count) { [side] symbol, now in symbol.rotationEffect(.degrees(now.turn * side)).scaleEffect(now.size).opacity(now.seen) } keyframes: { _ in
                    KeyframeTrack(\.seen) { LinearKeyframe(1, duration: 0.08); LinearKeyframe(1, duration: 0.35); LinearKeyframe(0, duration: 0.2) }
                    KeyframeTrack(\.size) { SpringKeyframe(1, duration: 0.3, spring: .bouncy) }
                    KeyframeTrack(\.turn) { SpringKeyframe(40, duration: 0.2); SpringKeyframe(0, duration: 0.3) }
                }
                .padding(.horizontal, 56).allowsHitTesting(false).accessibilityHidden(true)
        }
        .sensoryFeedback(.impact(weight: .light), trigger: count)
    }
}

/// How far a video is. It grows under the finger and can be pulled to another place.
struct Scrub: View {
    /// 0 to 1.
    let share: Double
    /// Where to go, and whether the finger was lifted.
    let act: (Double, Bool) -> Void
    @State private var held: Double?
    @State private var begin: Double?
    @State private var width: CGFloat = 1
    var body: some View {
        let now = held ?? min(1, max(0, share))
        Capsule().fill(.white.opacity(0.3)).overlay(alignment: .leading) { Capsule().fill(.white).frame(width: max(0, width * now)) }.clipShape(.capsule)
            .frame(height: held == nil ? 4 : 12).frame(height: 32).contentShape(.rect)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = max(1, $0) }
            .background {
                SidePan(may: { _ in true }, move: { way in
                    let from = begin ?? now
                    begin = from
                    held = min(1, max(0, from + way / width))
                    act(held ?? from, false)
                }, end: { _, _ in act(held ?? now, true); (held, begin) = (nil, nil) })
            }
            .animation(.spring(response: 0.25, dampingFraction: 0.8), value: held == nil).sensoryFeedback(.selection, trigger: held == nil)
            .accessibilityElement().accessibilityLabel("Vị trí").accessibilityValue("\(Int(now * 100))%")
            .accessibilityAdjustableAction { way in act(min(1, max(0, now + (way == .increment ? 0.1 : -0.1))), true) }
    }
}

/// Which of the files of a post is shown.
struct Dots: View {
    let count: Int, at: Int
    var body: some View {
        // More than that do not fit next to each other.
        Group { if count > 20 { Text("\(at + 1)/\(count)").font(.footnote.weight(.bold)).foregroundStyle(.white).monospacedDigit().contentTransition(.numericText()) } else { HStack(spacing: 6) { ForEach(0..<count, id: \.self) { i in Capsule().fill(.white.opacity(i == at ? 1 : 0.4)).frame(width: i == at ? 18 : 6, height: 6) } } } }
            .frame(maxWidth: .infinity).animation(.spring(response: 0.3), value: at).accessibilityElement().accessibilityLabel("File \(at + 1) trên \(count)")
    }
}

/// Stands for something that is on its way: it breathes slowly.
private struct Pulse: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        content.phaseAnimator(still ? [1.0] : [1.0, 0.45]) { view, seen in view.opacity(seen) } animation: { _ in .easeInOut(duration: 0.8) }
    }
}
extension View { func pulse() -> some View { modifier(Pulse()) } }

/// The messages of the app. Every page that covers the whole screen needs them for itself, as it covers those below it, too.
private struct Notes: ViewModifier {
    /// Free space above, where a page has its buttons.
    let below: CGFloat
    @Environment(Router.self) private var router
    @State private var lift: CGFloat = 0
    func body(content: Content) -> some View {
        content.overlay(alignment: .top) {
            if let note = router.note {
                HStack(spacing: 10) {
                    Image(systemName: note.symbol).symbolEffect(.bounce, value: note.id)
                    Text(note.text).multilineTextAlignment(.leading)
                    if note.queue { Text("Xem").fontWeight(.heavy).foregroundStyle(.tint) }
                }
                .font(.subheadline.weight(.semibold)).foregroundStyle(note.bad ? Color.red : .primary).padding(.horizontal, 18).padding(.vertical, 12).glass().shadow(color: .black.opacity(0.12), radius: 12, y: 4)
                .contentShape(.capsule).offset(y: lift)
                .onTapGesture { note.queue ? router.showQueue() : router.hush() }
                .gesture(DragGesture(minimumDistance: 6).onChanged { lift = min(6, $0.translation.height) }.onEnded { if $0.translation.height < -12 { router.hush() } else { withAnimation(.spring(response: 0.3)) { lift = 0 } } })
                .onAppear { lift = 0 }
                .padding(.horizontal, 24).padding(.top, 4 + below).transition(.move(edge: .top).combined(with: .opacity)).accessibilityHidden(true)
            }
        }
    }
}
extension View { func notes(below: CGFloat = 0) -> some View { modifier(Notes(below: below)) } }

private struct SpaceKey: EnvironmentKey { static let defaultValue: Namespace.ID? = nil }
extension EnvironmentValues {
    /// In which the pictures and the pages they open into find each other.
    var space: Namespace.ID? { get { self[SpaceKey.self] } set { self[SpaceKey.self] = newValue } }
}
