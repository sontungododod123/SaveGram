import AppIntents
import UIKit

/// "Tải link bằng SaveGram" for Shortcuts, Siri, the action button and the back tap.
struct OpenLink: AppIntent {
    static let title: LocalizedStringResource = "Mở link bằng SaveGram"
    static let description = IntentDescription("Mở một link TikTok, Instagram hoặc Facebook trong SaveGram.")
    static let openAppWhenRun = true
    @Parameter(title: "Link") var link: String

    @MainActor func perform() async throws -> some IntentResult { SaveGramApp.router.open(link, .shared); return .result() }
}

struct SaveGramShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: TakeCopied(), phrases: ["Tải link đã chép bằng \(.applicationName)"], shortTitle: "Tải link đã chép", systemImageName: "doc.on.clipboard.fill")
        AppShortcut(intent: OpenLink(), phrases: ["Mở link bằng \(.applicationName)"], shortTitle: "Mở link", systemImageName: "arrow.down.circle.fill")
    }
}
