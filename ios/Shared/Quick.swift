import AppIntents

/// "Take the link I have copied", from the Control Center, the lock screen, the action button or Shortcuts. iOS runs it inside the app.
struct TakeCopied: AppIntent {
    static let title: LocalizedStringResource = "Tải link đã chép"
    static let description = IntentDescription("Mở link TikTok, Instagram hoặc Facebook bạn vừa chép trong SaveGram.")
    static let openAppWhenRun = true
    /// Set by the app.
    @MainActor static var act: () -> Void = {}

    @MainActor func perform() async throws -> some IntentResult { Self.act(); return .result() }
}
