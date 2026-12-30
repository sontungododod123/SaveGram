import SwiftUI

/// Choosing many cells with one stroke sideways. Up and down still scrolls. All cells of the grid are alike and 2 points apart, so the finger's
/// place tells the cell.
private struct Stroke<ID: Hashable>: ViewModifier {
    let ids: [ID], columns: Int
    /// Width by height of a cell.
    let ratio: CGFloat
    let on: Bool
    @Binding var picked: Set<ID>
    @State private var width: CGFloat = 1
    @State private var begin: (index: Int, before: Set<ID>)?
    @State private var last = -1
    @GestureState private var drag: DragGesture.Value?

    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .simultaneousGesture(DragGesture(minimumDistance: 16).updating($drag) { now, state, _ in state = now }, including: on ? .all : .subviews)
            .onChange(of: drag) { _, now in
                guard let now else { begin = nil; last = -1; return }
                if begin == nil {
                    // What begins upwards is meant for the list.
                    guard last == -1, abs(now.translation.width) > abs(now.translation.height) else { last = -2; return }
                    begin = (cell(now.startLocation), picked)
                }
                guard let begin else { return }
                let to = cell(now.location)
                // A finger that stays within its cell is a tap.
                guard to != last, last >= 0 || to != begin.index, ids.indices.contains(begin.index) else { return }
                last = to
                let stroke = Set(ids[min(begin.index, to)...max(begin.index, to)])
                picked = begin.before.contains(ids[begin.index]) ? begin.before.subtracting(stroke) : begin.before.union(stroke)
            }
            .sensoryFeedback(.selection, trigger: last) { _, now in now >= 0 }
    }
    private func cell(_ place: CGPoint) -> Int {
        let side = max(1, (width - 2 * CGFloat(columns - 1)) / CGFloat(columns)), column = min(columns - 1, max(0, Int(place.x / (side + 2))))
        return min(ids.count - 1, max(0, Int(place.y / (side / ratio + 2)) * columns + column))
    }
}

/// Two fingers make the cells larger or smaller, one step at a time.
private struct Pinch: ViewModifier {
    let step: (Int) -> Void
    @State private var from = 1.0
    func body(content: Content) -> some View {
        content.simultaneousGesture(MagnifyGesture().onChanged { now in
            let zoom = now.magnification / from
            if zoom > 1.28 || zoom < 0.78 { from = now.magnification; step(zoom > 1 ? 1 : -1) }
        }.onEnded { _ in from = 1 })
    }
}

extension View {
    func stroke<ID: Hashable>(_ ids: [ID], columns: Int, ratio: CGFloat, on: Bool, picked: Binding<Set<ID>>) -> some View { modifier(Stroke(ids: ids, columns: columns, ratio: ratio, on: on, picked: picked)) }
    func onPinch(_ step: @escaping (Int) -> Void) -> some View { modifier(Pinch(step: step)) }
}

/// The mark on a cell that can be chosen.
struct PickMark: View {
    let on: Bool
    @Environment(\.accent) private var accent
    var body: some View { Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette).foregroundStyle(.white, on ? accent.field.base : .black.opacity(0.25)).padding(6) }
}
