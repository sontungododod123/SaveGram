import AVKit
import Photos
import SwiftUI

/// Plays one saved video or sound, with everything the buttons need to know about it.
@MainActor @Observable final class Playing {
    let player = AVPlayer()
    private(set) var time = 0.0
    private(set) var length = 0.0
    private(set) var going = false
    var muted = false { didSet { player.isMuted = muted } }
    var speed: Float = 1 { didSet { if going { player.rate = speed } } }
    @ObservationIgnored var loops = true
    @ObservationIgnored var onEnd: () -> Void = {}
    @ObservationIgnored private var clock: Any?
    @ObservationIgnored private var end: NSObjectProtocol?
    @ObservationIgnored private var scrubbing = false
    @ObservationIgnored private var wanted = 0

    func load(_ asset: PHAsset) async {
        wanted += 1
        let mine = wanted, options = PHVideoRequestOptions()
        options.isNetworkAccessAllowed = true
        let item = await withCheckedContinuation { (done: CheckedContinuation<AVPlayerItem?, Never>) in PHImageManager.default().requestPlayerItem(forVideo: asset, options: options) { item, _ in done.resume(returning: item) } }
        guard mine == wanted, !Task.isCancelled, let item else { return }
        show(item)
        length = asset.duration
    }
    func load(_ file: URL) async {
        wanted += 1
        let asset = AVURLAsset(url: file)
        show(AVPlayerItem(asset: asset))
        length = (try? await asset.load(.duration).seconds) ?? 0
    }

    private func show(_ item: AVPlayerItem) {
        (time, length) = (0, 0)
        player.replaceCurrentItem(with: item)
        clock = clock ?? player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 20), queue: .main) { [weak self] now in
            MainActor.assumeIsolated { if let self, !self.scrubbing { self.time = now.seconds } }
        }
        if let end { NotificationCenter.default.removeObserver(end) }
        end = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                if self.loops { self.player.seek(to: .zero); if self.going { self.player.rate = self.speed } } else { self.going = false }
                self.onEnd()
            }
        }
    }

    func play() { going = true; player.isMuted = muted; player.rate = speed }
    func pause() { going = false; player.pause() }
    func toggle() {
        if !going, length > 0, time >= length - 0.1 { player.seek(to: .zero) }
        going ? pause() : play()
    }
    func seek(_ to: Double) {
        time = min(max(0, to), length)
        player.seek(to: CMTime(seconds: time, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
    }
    /// The picture follows the finger, and goes on once it is lifted.
    func scrub(_ on: Bool) { scrubbing = on; if on { player.pause() } else if going { player.rate = speed } }
    /// Twice as fast for as long as a finger rests on the picture.
    func hurry(_ on: Bool) { if going, !scrubbing { player.rate = on ? 2 : speed } }
    func stop() {
        wanted += 1
        pause()
        player.replaceCurrentItem(with: nil)
        if let clock { player.removeTimeObserver(clock) }
        if let end { NotificationCenter.default.removeObserver(end) }
        (clock, end, time, length) = (nil, nil, 0, 0)
    }
}

/// The picture of `Playing`. With `floats` it goes on in a small window when the person leaves the app.
struct Screen: UIViewRepresentable {
    let player: AVPlayer
    var floats = false
    var fills = false
    final class Layer: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var film: AVPlayerLayer { layer as! AVPlayerLayer }
        var window2: AVPictureInPictureController?
    }
    func makeUIView(context: Context) -> Layer {
        let view = Layer()
        view.isUserInteractionEnabled = false
        view.film.player = player
        if floats, AVPictureInPictureController.isPictureInPictureSupported() {
            view.window2 = AVPictureInPictureController(playerLayer: view.film)
            view.window2?.canStartPictureInPictureAutomaticallyFromInline = true
        }
        return view
    }
    func updateUIView(_ view: Layer, context: Context) { view.film.videoGravity = fills ? .resizeAspectFill : .resizeAspect }
    static func dismantleUIView(_ view: Layer, coordinator: ()) { view.film.player = nil }
}

/// Sends the sound and the picture to a television or a speaker.
private struct AirPlay: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView { let view = AVRoutePickerView(); view.tintColor = .white; view.activeTintColor = .white; view.prioritizesVideoDevices = true; return view }
    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}

struct PlayingControls: View {
    @Bindable var playing: Playing
    var body: some View {
        VStack(spacing: 2) {
            HStack(spacing: 12) {
                Text(Say.length(Int(playing.time))).frame(minWidth: 38, alignment: .leading)
                Slider(value: Binding { min(playing.time, max(playing.length, 0.1)) } set: { playing.seek($0) }, in: 0...max(playing.length, 0.1)) { playing.scrub($0) }.tint(.white)
                    .accessibilityLabel("Vị trí").accessibilityValue(Say.length(Int(playing.time)))
                Text(Say.length(Int(playing.length.rounded()))).frame(minWidth: 38, alignment: .trailing)
            }
            .font(.caption.weight(.semibold)).monospacedDigit()
            HStack(spacing: 0) {
                Menu {
                    Picker("Tốc độ", selection: $playing.speed) { ForEach([Float(0.5), 1, 1.5, 2], id: \.self) { Text(Self.name($0)).tag($0) } }
                } label: { Text(Self.name(playing.speed)).font(.subheadline.weight(.bold)).monospacedDigit().frame(maxWidth: .infinity, minHeight: 48).contentShape(.rect) }.accessibilityLabel("Tốc độ")
                key("gobackward.5", "Lùi 5 giây") { playing.seek(playing.time - 5) }
                key(playing.going ? "pause.fill" : "play.fill", playing.going ? "Dừng" : "Phát", .title) { playing.toggle() }.contentTransition(.symbolEffect(.replace))
                key("goforward.5", "Tới 5 giây") { playing.seek(playing.time + 5) }
                key(playing.muted ? "speaker.slash.fill" : "speaker.wave.2.fill", playing.muted ? "Bật tiếng" : "Tắt tiếng", .headline) { playing.muted.toggle() }
                AirPlay().frame(width: 40, height: 40).frame(maxWidth: .infinity).accessibilityLabel("AirPlay")
            }
        }
    }
    static func name(_ speed: Float) -> String { Double(speed).formatted(.number.locale(Say.vietnamese)) + "×" }
    private func key(_ symbol: String, _ label: String, _ font: Font = .title2, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(font).frame(maxWidth: .infinity, minHeight: 48).contentShape(.rect) }.buttonStyle(Press()).accessibilityLabel(label)
    }
}

/// Tells when a finger rests on something, and when it is lifted.
private struct Hold: ViewModifier {
    let act: (Bool) -> Void
    @GestureState private var held = false
    func body(content: Content) -> some View {
        content.simultaneousGesture(LongPressGesture(minimumDuration: 0.3).sequenced(before: DragGesture(minimumDistance: 0)).updating($held) { value, state, _ in if case .second(true, _) = value { state = true } })
            .onChange(of: held) { _, now in act(now) }
    }
}
extension View { func onHold(_ act: @escaping (Bool) -> Void) -> some View { modifier(Hold(act: act)) } }
