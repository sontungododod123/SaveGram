import ActivityKit
import Foundation

/// Keeps the Dynamic Island up to date, at most once a second.
@MainActor final class Island {
    private var activity: Activity<DownloadActivity>?
    private var waiting = false
    private var last: DownloadActivity.ContentState?

    func show(_ downloads: Downloads) {
        guard !waiting else { return }
        waiting = true
        Task {
            try? await Task.sleep(for: .seconds(1))
            waiting = false
            await update(downloads)
        }
    }

    private func update(_ downloads: Downloads) async {
        let left = downloads.tasks.filter { $0.status == .QUEUED || $0.status == .RUNNING }.count
        let state = DownloadActivity.ContentState(share: downloads.share ?? 1, left: left, saved: downloads.round.saved, failed: downloads.round.failed, paused: !downloads.online || downloads.waitsForWifi)
        if left == 0 {
            guard let activity else {
                // Left over from before the app was ended.
                for old in Activity<DownloadActivity>.activities { await old.end(nil, dismissalPolicy: .immediate) }
                return
            }
            self.activity = nil
            last = nil
            await activity.end(ActivityContent(state: state, staleDate: nil), dismissalPolicy: .after(.now + 4))
            return
        }
        if activity == nil {
            guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
            activity = Activity<DownloadActivity>.activities.first ?? (try? Activity.request(attributes: DownloadActivity(), content: ActivityContent(state: state, staleDate: .now + 300)))
        }
        if state != last { last = state; await activity?.update(ActivityContent(state: state, staleDate: .now + 300)) }
        show(downloads) // progress goes on
    }
}
