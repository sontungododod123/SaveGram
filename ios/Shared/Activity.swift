import ActivityKit

/// What the Dynamic Island and the lock screen show while files are being saved.
struct DownloadActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var share: Double
        var left: Int
        var saved: Int
        var failed: Int
        var paused = false
    }
}
