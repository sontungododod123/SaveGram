import SwiftUI

/// How much room a screen has, and what iOS keeps for itself around it. On an iPhone Duo the clock, the camera and the bars stand in a column at one side.
struct Room: Equatable {
    var width: CGFloat = 390
    var height: CGFloat = 700
    var sides = EdgeInsets()
    /// The side of that column, and what of it the clock and the camera take.
    var column: HorizontalEdge?
    var top: CGFloat = 174
    var bottom: CGFloat = 0
    /// What the last screen had, so that the next one is right from its first picture on.
    static var last = Room()

    /// Enough for two halves next to each other.
    var wide: Bool { width >= 700 }
    /// The whole display, with the column.
    var glass: CGFloat { width + sides.leading + sides.trailing }
    /// As wide as the left part has to be to end at this share of the display. An iPhone Duo folds at a half.
    func left(_ share: CGFloat) -> CGFloat { glass * share - sides.leading }
    /// Pictures in a row: three as on every iPhone, and an even number where there is more room, so that the fold runs between them.
    var cells: Int { width < 500 ? 3 : 2 * Int((width / 250).rounded()) }
    /// How much of the column is free for buttons.
    var free: CGFloat { column == nil ? 0 : height - top - bottom }
    /// What a page that covers everything leaves to the column.
    var beside: EdgeInsets { column == nil ? EdgeInsets() : EdgeInsets(top: 0, leading: sides.leading, bottom: 0, trailing: sides.trailing) }

    init() {}
    init(_ area: GeometryProxy, edge: HorizontalEdge?) {
        (width, height, sides) = (area.size.width, area.size.height, area.safeAreaInsets)
        if let edge, (edge == .leading ? sides.leading : sides.trailing) > 60 { column = edge }
    }
    /// What the clock and the camera take at the upper and at the lower end of the display. They lie beside the screen, which is not told about them itself.
    static func taken(_ area: GeometryProxy) -> [CGFloat] {
        #if compiler(>=6.4)
        if #available(iOS 27.1, *) {
            let all = area.reservedRegions(kind: .occlusion).map(\.frame), middle = area.size.height / 2
            if !all.isEmpty { return [all.filter { $0.midY < middle }.map(\.maxY).max() ?? 0, area.size.height - (all.filter { $0.midY >= middle }.map(\.minY).min() ?? area.size.height)] }
        }
        #endif
        return [174, 0]
    }
    /// What is left beside something this wide.
    func beside(_ taken: CGFloat) -> Room { var rest = self; rest.width -= taken; rest.sides.leading = 0; return rest }
}

private struct RoomKey: EnvironmentKey { static let defaultValue = Room() }
extension EnvironmentValues {
    var room: Room { get { self[RoomKey.self] } set { self[RoomKey.self] = newValue } }
    /// Where iOS stands its bars upright, if it does.
    var barEdge: HorizontalEdge? {
        #if compiler(>=6.4)
        if #available(iOS 27.1, *) { return toolbarVerticalEdge }
        #endif
        return nil
    }
}

private struct Measured: ViewModifier {
    @State private var room = Room.last
    @Environment(\.barEdge) private var edge
    func body(content: Content) -> some View {
        content.environment(\.room, room)
            .onGeometryChange(for: Room.self) { [edge] in Room($0, edge: edge) } action: { now in
                var new = now
                (new.top, new.bottom) = (room.top, room.bottom)
                (room, Room.last) = (new, new)
            }
            .background { if edge != nil { Color.clear.onGeometryChange(for: [CGFloat].self) { Room.taken($0) } action: { (room.top, room.bottom) = ($0[0], max(0, $0[1] - 34)); Room.last = room }.ignoresSafeArea() } }
    }
}

/// Lines that go over the whole width of an open iPhone Duo are hard to read.
private struct Readable: ViewModifier {
    @Environment(\.room) private var room
    func body(content: Content) -> some View { content.contentMargins(.horizontal, room.width > 680 ? (room.width - 640) / 2 : nil, for: .scrollContent) }
}

extension View {
    /// Tells the screen how much room it has.
    func measured() -> some View { modifier(Measured()) }
    func readable() -> some View { modifier(Readable()) }
    /// For a sheet with a single button: the column would cost more room than it is worth.
    @ViewBuilder func barsOnTop() -> some View {
        #if compiler(>=6.4)
        if #available(iOS 27.1, *) { toolbarVerticalBehavior(.disabled) } else { self }
        #else
        self
        #endif
    }
}

/// What a screen is about stands in its colour on the left, and what belongs to it scrolls on the right.
struct Halves<Left: View, Right: View>: View {
    let field: Field
    var share = 0.5
    @ViewBuilder let left: Left
    @ViewBuilder let right: Right
    @Environment(\.room) private var room
    var body: some View {
        let taken = room.left(share)
        HStack(spacing: 0) {
            ScrollView { left.frame(maxWidth: .infinity, alignment: .leading).foregroundStyle(.white).tint(.white) }.scrollBounceBehavior(.basedOnSize)
                .frame(width: taken).background { FieldBackground(field: field, tall: true).ignoresSafeArea() }
            right.environment(\.room, room.beside(taken))
        }
    }
}

/// The buttons of a page that covers everything, in the column where iOS has its bars on an iPhone Duo.
struct ColumnKeys<Keys: View>: View {
    @ViewBuilder let keys: Keys
    @Environment(\.room) private var room
    var body: some View {
        let trailing = room.column == .trailing
        VStack(spacing: 12) { keys }.frame(width: 48).padding(.top, room.top + 4).padding(.bottom, room.bottom).frame(maxHeight: .infinity)
            // As far from the page as the bars are.
            .padding(trailing ? .leading : .trailing, 12).frame(width: trailing ? room.sides.trailing : room.sides.leading, alignment: trailing ? .leading : .trailing)
            .frame(maxWidth: .infinity, alignment: trailing ? .trailing : .leading).offset(x: trailing ? room.sides.trailing : -room.sides.leading)
    }
}
