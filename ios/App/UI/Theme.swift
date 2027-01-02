import SwiftUI

extension Color {
    init(_ hex: UInt32) { self.init(red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255) }
    init(light: UInt32, dark: UInt32) { self.init(uiColor: UIColor { UIColor(Color($0.userInterfaceStyle == .dark ? dark : light)) }) }
}

/// A block of one colour with two others that shine through it.
struct Field { var base: Color; var one: Color; var two: Color }

extension Accent {
    var label: String { switch self { case .VIOLET: "Tím"; case .LAGOON: "Ngọc"; case .FOREST: "Lá"; case .EMBER: "Cam đất"; case .PLUM: "Mận"; case .NIGHT: "Xanh đêm" } }
    /// Dark enough for white words on it.
    var field: Field {
        switch self {
        case .VIOLET: Field(base: Color(0x5B2BE0), one: Color(0xFF4D8D), two: Color(0xFF7A45))
        case .LAGOON: Field(base: Color(0x006C72), one: Color(0xFFC53D), two: Color(0xFF6B5E))
        case .FOREST: Field(base: Color(0x1A7035), one: Color(0xFFD23F), two: Color(0x5CE1E6))
        case .EMBER: Field(base: Color(0xB3400B), one: Color(0xFFD23F), two: Color(0x8FE3FF))
        case .PLUM: Field(base: Color(0x8E1F86), one: Color(0xFFA23F), two: Color(0x4DD7FF))
        case .NIGHT: Field(base: Color(0x26307F), one: Color(0x4DD7FF), two: Color(0xFF5C8A))
        }
    }
    /// For words and symbols on white and on black.
    var tint: Color {
        switch self {
        case .VIOLET: Color(light: 0x5B2BE0, dark: 0xBCA5FF)
        case .LAGOON: Color(light: 0x006C72, dark: 0x5FD8DC)
        case .FOREST: Color(light: 0x1A7035, dark: 0x83DA93)
        case .EMBER: Color(light: 0xB3400B, dark: 0xFFB596)
        case .PLUM: Color(light: 0x8E1F86, dark: 0xFFABF1)
        case .NIGHT: Color(light: 0x26307F, dark: 0xBAC3FF)
        }
    }
}

extension ThemeMode { var scheme: ColorScheme? { switch self { case .SYSTEM: nil; case .LIGHT: .light; case .DARK: .dark } } }

extension Platform {
    var field: Field {
        switch self {
        case .TIKTOK: Field(base: Color(light: 0x000000, dark: 0x1C1B22), one: Color(0x25F4EE), two: Color(0xFE2C55))
        case .INSTAGRAM: Field(base: Color(0xD0216B), one: Color(0xFFB03A), two: Color(0x7B2FF2))
        case .FACEBOOK: Field(base: Color(0x0B5FE0), one: Color(0x8CCBFF), two: Color(0x06277D))
        }
    }
    var tint: Color {
        switch self {
        case .TIKTOK: Color(light: 0x000000, dark: 0xF4F1FA)
        case .INSTAGRAM: Color(light: 0xD0216B, dark: 0xFF6B9D)
        case .FACEBOOK: Color(light: 0x0B5FE0, dark: 0x6AA8FF)
        }
    }
    var symbol: String { switch self { case .TIKTOK: "music.note"; case .INSTAGRAM: "camera.fill"; case .FACEBOOK: "person.2.fill" } }
}

enum Paint {
    static let news = Color(0xFF7A45), onNews = Color(0x2B0D00)
    static let good = Color(light: 0x047857, dark: 0x34D399)
    static let quiet = Color(uiColor: .secondarySystemBackground)
    static let heart = Color(0xFF4D8D)
}

private struct AccentKey: EnvironmentKey { static let defaultValue = Accent.VIOLET }
extension EnvironmentValues { var accent: Accent { get { self[AccentKey.self] } set { self[AccentKey.self] = newValue } } }

/// The coloured block at the top of a screen. It goes on behind the status bar, also while the list is pulled down.
struct FieldBackground: View {
    let field: Field
    /// It stands at the left over the whole height instead.
    var tall = false
    @Environment(\.room) private var room
    @Environment(\.accessibilityReduceTransparency) private var plain
    var body: some View {
        GeometryReader { area in
            let size = area.size, reach = max(size.width, size.height)
            ZStack {
                field.base
                if !plain {
                    ZStack {
                        RadialGradient(colors: [field.two.opacity(0.75), .clear], center: .init(x: 1.05, y: 1.1), startRadius: 0, endRadius: reach * 0.7)
                        RadialGradient(colors: [field.one.opacity(0.55), .clear], center: .init(x: 1.1, y: 0.2), startRadius: 0, endRadius: reach * 0.5)
                    }
                    // Nothing shines through at the very top, so it goes over into the plain colour above without an edge.
                    .mask { LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.45)], startPoint: .top, endPoint: .bottom) }
                }
            }
            .clipShape(UnevenRoundedRectangle(bottomLeadingRadius: tall ? 0 : 30, bottomTrailingRadius: 30, topTrailingRadius: tall ? 30 : 0, style: .continuous))
            .background(alignment: .top) { if !tall { field.base.frame(height: 1200).offset(y: -1170) } }
        }
        .padding(.top, tall ? 0 : -130) // behind the bars, wherever they are
        .padding(.leading, tall ? 0 : -room.sides.leading).padding(.trailing, tall ? 0 : -room.sides.trailing)
    }
}

/// White words in the status bar and white buttons for as long as the coloured block is under them.
private struct ColoredTop: ViewModifier {
    let high: Bool
    @Environment(\.colorScheme) private var scheme
    @Environment(\.room) private var room
    func body(content: Content) -> some View {
        content.toolbarBackground(.hidden, for: .navigationBar).toolbarColorScheme(high ? .dark : scheme, for: .navigationBar)
            // In the column of an iPhone Duo the tabs would turn white together with the buttons above them.
            .toolbarColorScheme(room.column == nil ? nil : scheme, for: .tabBar)
            .overlay(alignment: .top) { if !high { Color.clear.frame(height: 0).background(.bar, ignoresSafeAreaEdges: .top).transition(.opacity) } }
            .animation(.easeOut(duration: 0.2), value: high)
    }
}
private struct TellsTop: ViewModifier {
    @Binding var high: Bool
    @Environment(\.room) private var room
    func body(content: Content) -> some View {
        // Down to where the clock is: in the column of an iPhone Duo it stands lower.
        content.onGeometryChange(for: Bool.self) { [line = room.column == nil ? 80.0 : 150.0] in $0.frame(in: .global).maxY > line } action: { high = $0 }
            .onAppear { high = true }.onDisappear { high = false } // a lazy list takes the block away before it is told
    }
}
extension View {
    func coloredTop(_ high: Bool) -> some View { modifier(ColoredTop(high: high)) }
    func tellsTop(_ high: Binding<Bool>) -> some View { modifier(TellsTop(high: high)) }
}

/// Shrinks a little while it is pressed.
struct Press: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var still
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed && !still ? 0.96 : 1).opacity(configuration.isPressed ? 0.85 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.7), value: configuration.isPressed)
    }
}

/// The one next step of a screen.
struct BigButton: View {
    let title: String, symbol: String
    var busy = false
    /// How far what it began has come. The button fills up with it.
    var share: Double?
    @Environment(\.accent) private var accent
    @Environment(\.dynamicTypeSize) private var letters
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) { if busy { ProgressView().tint(.white) } else { Image(systemName: symbol).contentTransition(.symbolEffect(.replace)) }; Text(title).lineLimit(letters.isAccessibilitySize ? 3 : 1).minimumScaleFactor(0.7).monospacedDigit().contentTransition(.numericText()) }
                .font(.headline).foregroundStyle(.white).padding(.horizontal, 10).frame(maxWidth: 560, minHeight: 52)
                .background { accent.field.base.overlay(alignment: .leading) { GeometryReader { area in Color.black.opacity(share == nil ? 0 : 0.28).frame(width: area.size.width * (1 - (share ?? 0))).frame(maxWidth: .infinity, alignment: .trailing) } }.clipShape(.capsule) }
                .animation(.easeOut(duration: 0.3), value: share).animation(.easeOut(duration: 0.2), value: title)
        }
        .buttonStyle(Press()).disabled(busy)
    }
}

/// Filled with the colour of the app. The tint is a light one on black, where white words on it could not be read.
private struct Filled: ViewModifier {
    @Environment(\.accent) private var accent
    func body(content: Content) -> some View { content.buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(accent.field.base) }
}
extension View { func filled() -> some View { modifier(Filled()) } }

/// A button on a coloured block.
struct FieldButton: View {
    let title: String, symbol: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Label(title, systemImage: symbol).font(.subheadline.weight(.semibold)).foregroundStyle(.white).padding(.horizontal, 16).frame(minHeight: 44)
                .background(.white.opacity(0.2), in: .capsule)
        }
        .buttonStyle(Press())
    }
}

struct Chip: View {
    let title: String
    var symbol: String?
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) { if let symbol { Image(systemName: symbol).imageScale(.small) }; Text(title) }
                .font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(minHeight: 36)
                .foregroundStyle(on ? Color(uiColor: .systemBackground) : .primary).background(on ? Color.primary : Paint.quiet, in: .capsule)
                .frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : [])
    }
}

struct SectionTitle<Extra: View>: View {
    let title: String
    @ViewBuilder let extra: Extra
    init(_ title: String, @ViewBuilder extra: () -> Extra = { EmptyView() }) { (self.title, self.extra) = (title, extra()) }
    var body: some View {
        HStack(alignment: .firstTextBaseline) { Text(title).font(.title2.weight(.heavy)).accessibilityAddTraits(.isHeader); Spacer(); extra.font(.subheadline.weight(.semibold)) }.padding(.horizontal, 20)
    }
}

/// What went wrong and what helps.
struct Problem: View {
    let error: AppError
    var platform: Platform?
    let retry: () -> Void
    @Environment(Router.self) private var router
    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: symbol).font(.system(size: 38, weight: .semibold)).foregroundStyle(.secondary)
            Text(error.kind.text).multilineTextAlignment(.center).foregroundStyle(.secondary)
            if let until = error.retryAt, until > .now { Text("Thử lại được sau \(Text(until, style: .relative))").font(.footnote.weight(.medium)).foregroundStyle(.secondary) }
            HStack(spacing: 10) {
                if error.kind.loginHelps, let platform { Button("Đăng nhập \(platform.label)") { router.login = platform }.filled() }
                if error.detail == "no access to Photos" {
                    Button("Mở Cài đặt") { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) }.filled()
                }
                if !error.kind.hopeless { Button("Thử lại", action: retry).buttonStyle(.bordered) }
            }
            .buttonBorderShape(.capsule).controlSize(.large)
        }
        .padding(28).frame(maxWidth: .infinity)
    }
    private var symbol: String {
        switch error.kind {
        case .PRIVATE: "lock.fill"
        case .LOGIN_REQUIRED, .LOGGED_OUT, .ACCOUNT_OFF, .CHECKPOINT: "person.crop.circle.badge.exclamationmark"
        case .RATE_LIMITED: "hourglass"
        case .NETWORK: "wifi.slash"
        case .DELETED: "questionmark.folder"
        case .STORAGE, .NO_SPACE: "externaldrive.badge.exclamationmark"
        default: "exclamationmark.triangle"
        }
    }
}

/// Bytes, numbers and times the Vietnamese way.
enum Say {
    static let vietnamese = Locale(identifier: "vi_VN")
    static func size(_ bytes: Int) -> String { Int64(bytes).formatted(.byteCount(style: .file).locale(vietnamese)) }
    static func number(_ value: Int) -> String { value.formatted(.number.locale(vietnamese)) }
    static func short(_ value: Int) -> String { value.formatted(.number.notation(.compactName).locale(vietnamese)) }
    static func length(_ seconds: Int) -> String { Duration.seconds(seconds).formatted(.time(pattern: seconds >= 3600 ? .hourMinuteSecond : .minuteSecond)) }
    static func ago(_ date: Date) -> String { date.formatted(.relative(presentation: .named).locale(vietnamese)) }
    static func ago(seconds: Int) -> String { ago(Date(timeIntervalSince1970: TimeInterval(seconds))) }
    /// To a tenth of a second.
    static func exact(_ seconds: Double) -> String { Duration.seconds(max(0, seconds)).formatted(.time(pattern: .minuteSecond(padMinuteToLength: 1, fractionalSecondsLength: 1))) }
    static func moment(_ date: Date) -> String { date.formatted(.dateTime.day().month().year().hour().minute().locale(vietnamese)) }
    static func clock(_ date: Date) -> String { date.formatted(.dateTime.hour().minute().locale(vietnamese)) }
    static func nearDay(_ date: Date) -> String { Calendar.here.isDateInToday(date) ? "Hôm nay" : Calendar.here.isDateInYesterday(date) ? "Hôm qua" : day(date) }
    static func day(_ date: Date) -> String { date.formatted(.dateTime.day().month().year().locale(vietnamese)) }
}

extension View {
    /// The picture grows into the screen it opens, and can be pulled back. Only from iOS 18 on.
    @ViewBuilder func zoomSource(_ id: some Hashable, _ space: Namespace.ID?) -> some View {
        if #available(iOS 18, *), let space { matchedTransitionSource(id: id, in: space) } else { self }
    }
    @ViewBuilder func zoomTarget(_ id: some Hashable, _ space: Namespace.ID) -> some View {
        if #available(iOS 18, *) { navigationTransition(.zoom(sourceID: id, in: space)) } else { self }
    }
    /// Liquid Glass where iOS has it.
    @ViewBuilder func glass(_ shape: some Shape = .capsule) -> some View {
        if #available(iOS 26, *) { glassEffect(.regular.interactive(), in: shape) } else { background(.ultraThinMaterial, in: shape) }
    }
}
