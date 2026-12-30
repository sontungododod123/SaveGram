import ActivityKit
import AppIntents
import SwiftUI
import WidgetKit

@main struct LiveBundle: WidgetBundle {
    var body: some Widget {
        DownloadLive()
        if #available(iOS 18, *) { CopiedControl() }
    }
}

/// A button for the Control Center, the lock screen and the action button.
@available(iOS 18, *) struct CopiedControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "com.savegram.copied") { ControlWidgetButton(action: TakeCopied()) { Label("Tải link đã chép", systemImage: "arrow.down.circle.fill") } }
            .displayName("Tải link đã chép").description("Mở link bạn vừa chép trong SaveGram.")
    }
}

private let violet = Color(red: 0.55, green: 0.40, blue: 1)

struct DownloadLive: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: DownloadActivity.self) { context in
            HStack(spacing: 14) {
                Ring(state: context.state).frame(width: 44, height: 44)
                VStack(alignment: .leading, spacing: 4) {
                    Text(title(context.state)).font(.headline)
                    Text(detail(context.state)).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .activityBackgroundTint(nil)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Ring(state: context.state).frame(width: 40, height: 40).padding(.leading, 4) }
                DynamicIslandExpandedRegion(.center) {
                    VStack(spacing: 2) { Text(title(context.state)).font(.headline); Text(detail(context.state)).font(.caption).foregroundStyle(.secondary) }
                }
                DynamicIslandExpandedRegion(.bottom) { ProgressView(value: context.state.share).tint(violet) }
            } compactLeading: {
                Image(systemName: symbol(context.state)).foregroundStyle(violet)
            } compactTrailing: {
                Text(context.state.left == 0 ? "Xong" : "\(context.state.left)").monospacedDigit().foregroundStyle(violet)
            } minimal: { Ring(state: context.state) }
            .keylineTint(violet)
        }
    }

    private func title(_ state: DownloadActivity.ContentState) -> String {
        state.left == 0 ? "Đã lưu \(state.saved) file" : state.paused ? "Đang chờ mạng" : "Đang tải \(state.left) file"
    }
    private func detail(_ state: DownloadActivity.ContentState) -> String {
        state.failed > 0 ? "\(state.failed) file lỗi, đã lưu \(state.saved)" : state.left == 0 ? "Có trong app Ảnh" : "Đã lưu \(state.saved)"
    }
}

private func symbol(_ state: DownloadActivity.ContentState) -> String { state.left == 0 ? "checkmark" : state.paused ? "wifi.slash" : "arrow.down" }

private struct Ring: View {
    let state: DownloadActivity.ContentState
    var body: some View {
        ZStack {
            Circle().stroke(violet.opacity(0.25), lineWidth: 4)
            Circle().trim(from: 0, to: state.share).stroke(violet, style: StrokeStyle(lineWidth: 4, lineCap: .round)).rotationEffect(.degrees(-90))
            Image(systemName: symbol(state)).font(.system(size: 14, weight: .bold)).foregroundStyle(violet)
        }
        .padding(2)
    }
}
