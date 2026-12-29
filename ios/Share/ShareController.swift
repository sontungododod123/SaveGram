import UIKit
import UniformTypeIdentifiers

/// "SaveGram" in the share sheet of TikTok, Instagram and Facebook: hands the link to the app, which has the accounts and the queue.
@objc(ShareController) final class ShareController: UIViewController {
    private var begun = false

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !begun else { return }
        begun = true
        Task { await pass() }
    }

    private func pass() async {
        let text = await shared()
        var link = URLComponents()
        (link.scheme, link.host, link.queryItems) = ("savegram", "open", [URLQueryItem(name: "text", value: String(text.prefix(4000)))])
        if text.isEmpty { await say("Không thấy link nào để gửi vào SaveGram.") } else if !(await open(link.url!)) {
            UIPasteboard.general.string = text
            await say("Chưa tự mở được app. Link đã được chép: mở SaveGram rồi bấm Dán.")
        }
        extensionContext?.completeRequest(returningItems: nil)
    }

    private func shared() async -> String {
        var found: [String] = []
        for item in extensionContext?.inputItems as? [NSExtensionItem] ?? [] {
            for provider in item.attachments ?? [] {
                for type in [UTType.url, .plainText] where provider.hasItemConformingToTypeIdentifier(type.identifier) {
                    let value = try? await provider.loadItem(forTypeIdentifier: type.identifier)
                    if let text = (value as? URL)?.absoluteString ?? value as? String ?? (value as? Data).flatMap({ String(data: $0, encoding: .utf8) }) { found.append(text) }
                    break
                }
            }
        }
        return found.joined(separator: "\n")
    }

    /// A share sheet has no `UIApplication.shared`. Going up the chain of responders is the one way that still works since iOS 18.
    private func open(_ url: URL) async -> Bool {
        var responder: UIResponder? = self
        while let one = responder {
            if let app = one as? UIApplication { return await app.open(url, options: [:]) }
            responder = one.next
        }
        return false
    }

    private func say(_ text: String) async {
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            let alert = UIAlertController(title: nil, message: text, preferredStyle: .alert)
            alert.addAction(UIAlertAction(title: "OK", style: .default) { _ in done.resume() })
            present(alert, animated: true)
        }
    }
}
