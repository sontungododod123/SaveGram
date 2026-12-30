import SwiftUI

/// The way into the app: the arrow falls into the tray, and the colour folds up into the block at the top of the home screen.
struct Curtain: View {
    let onEnd: () -> Void
    @Environment(\.accent) private var accent
    @State private var fallen = false
    @State private var word = false
    @State private var up = false
    var body: some View {
        GeometryReader { area in
            let whole = area.size.height
            ZStack {
                // The colour of the picture that iOS shows while the app starts goes over into the one of the app.
                Color("LaunchBackground")
                accent.field.base.opacity(fallen ? 1 : 0)
                VStack(spacing: 22) {
                    Mark(fallen: fallen)
                    Text("SaveGram").font(.system(size: 38, weight: .black)).tracking(-1).opacity(word ? 1 : 0).offset(y: word ? 0 : 14)
                }
                .foregroundStyle(.white).opacity(up ? 0 : 1).scaleEffect(up ? 0.8 : 1)
            }
            .frame(width: area.size.width, height: whole)
            .clipShape(UnevenRoundedRectangle(bottomLeadingRadius: up ? 30 : 0, bottomTrailingRadius: up ? 30 : 0, style: .continuous))
            .offset(y: up ? -whole : 0)
        }
        .ignoresSafeArea()
        .allowsHitTesting(false).accessibilityHidden(true)
        .task {
            withAnimation(.spring(response: 0.32, dampingFraction: 0.55)) { fallen = true }
            withAnimation(.easeOut(duration: 0.25).delay(0.2)) { word = true }
            try? await Task.sleep(for: .seconds(0.62))
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-curtain") { try? await Task.sleep(for: .seconds(8)) } // for its picture
            #endif
            withAnimation(.easeInOut(duration: 0.38)) { up = true } completion: { onEnd() }
        }
    }

    private struct Mark: View {
        let fallen: Bool
        var body: some View {
            ZStack {
                Path { tray in
                    tray.move(to: CGPoint(x: 8, y: 54))
                    tray.addLine(to: CGPoint(x: 8, y: 74))
                    tray.addArc(tangent1End: CGPoint(x: 8, y: 92), tangent2End: CGPoint(x: 26, y: 92), radius: 16)
                    tray.addLine(to: CGPoint(x: 74, y: 92))
                    tray.addArc(tangent1End: CGPoint(x: 92, y: 92), tangent2End: CGPoint(x: 92, y: 74), radius: 16)
                    tray.addLine(to: CGPoint(x: 92, y: 54))
                }
                .stroke(style: StrokeStyle(lineWidth: 12, lineCap: .round, lineJoin: .round)).scaleEffect(y: fallen ? 1 : 0.94, anchor: .bottom)
                Path { arrow in
                    arrow.move(to: CGPoint(x: 50, y: 6)); arrow.addLine(to: CGPoint(x: 50, y: 66))
                    arrow.move(to: CGPoint(x: 28, y: 46)); arrow.addLine(to: CGPoint(x: 50, y: 68)); arrow.addLine(to: CGPoint(x: 72, y: 46))
                }
                .stroke(style: StrokeStyle(lineWidth: 12, lineCap: .round, lineJoin: .round)).offset(y: fallen ? 0 : -260).opacity(fallen ? 1 : 0)
            }
            .frame(width: 100, height: 100)
        }
    }
}
