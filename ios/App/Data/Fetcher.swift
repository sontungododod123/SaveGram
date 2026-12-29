import Foundation

struct HttpStatus: Error { var code: Int }

/// Fetches files through iOS itself, which goes on while the app is not on the screen, and even when it was ended to make room.
@MainActor final class Fetcher: NSObject {
    static let id = "com.savegram.downloads"
    /// Finished and half finished files, until they are in Photos.
    nonisolated static let folder: URL = {
        let folder = URL.applicationSupportDirectory.appending(path: "partial")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var values = URLResourceValues(), url = folder
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
        return folder
    }()

    private var waits: [String: CheckedContinuation<URL, Error>] = [:]
    private var running: [String: URLSessionDownloadTask] = [:]
    var onProgress: (_ name: String, _ bytes: Int, _ total: Int) -> Void = { _, _, _ in }
    /// iOS wants to know when everything it woke the app for has been dealt with.
    var onSettled: (() -> Void)?
    private var session: URLSession!

    init(background: Bool = true) {
        super.init()
        let config = background ? URLSessionConfiguration.background(withIdentifier: Self.id) : .ephemeral
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.httpMaximumConnectionsPerHost = 6
        config.timeoutIntervalForResource = 3 * 86_400
        if background { config.sessionSendsLaunchEvents = true; config.isDiscretionary = false }
        session = URLSession(configuration: config, delegate: self, delegateQueue: .main)
    }

    /// Transfers that went on while the app was gone are picked up by their names.
    func adopt() async {
        for task in await session.allTasks { if let task = task as? URLSessionDownloadTask, let name = task.taskDescription, task.state == .running || task.state == .suspended { running[name] = task } }
    }

    nonisolated static func done(_ name: String) -> URL { folder.appending(path: name) }
    nonisolated private static func resume(_ name: String) -> URL { folder.appending(path: name + ".resume") }

    /// The file under `name`, which it keeps until `discard`.
    func fetch(_ request: URLRequest, as name: String) async throws -> URL {
        let file = Self.done(name)
        if FileManager.default.fileExists(atPath: file.path(percentEncoded: false)) { return file }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { done in
                if Task.isCancelled { return done.resume(throwing: CancellationError()) }
                waits[name] = done
                if running[name] != nil { return }
                let task: URLSessionDownloadTask
                if let data = try? Data(contentsOf: Self.resume(name)) {
                    try? FileManager.default.removeItem(at: Self.resume(name))
                    task = session.downloadTask(withResumeData: data)
                } else { task = session.downloadTask(with: request) }
                task.taskDescription = name
                running[name] = task
                task.resume()
            }
        } onCancel: { Task { @MainActor in self.stop(name) } }
    }

    private func stop(_ name: String) {
        guard let task = running.removeValue(forKey: name) else { return finish(name, .failure(CancellationError())) }
        task.cancel { data in
            if let data { try? data.write(to: Self.resume(name)) }
            Task { @MainActor in self.finish(name, .failure(CancellationError())) }
        }
    }

    private func finish(_ name: String, _ result: Result<URL, Error>) { waits.removeValue(forKey: name)?.resume(with: result) }

    /// Everything that belongs to the download `id`.
    static func discard(_ id: Int) {
        for file in files() where file.lastPathComponent.hasPrefix("\(id).") { try? FileManager.default.removeItem(at: file) }
    }
    static func files() -> [URL] { (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] }
}

/// All of these come on the main queue, see `init`.
extension Fetcher: URLSessionDownloadDelegate {
    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        guard let name = downloadTask.taskDescription, let code = (downloadTask.response as? HTTPURLResponse)?.statusCode, (200..<300).contains(code) else { return }
        // Has to be moved before this returns.
        try? FileManager.default.removeItem(at: Self.done(name))
        try? FileManager.default.moveItem(at: location, to: Self.done(name))
    }

    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData new: Int64, totalBytesWritten bytes: Int64, totalBytesExpectedToWrite total: Int64) {
        guard let name = downloadTask.taskDescription else { return }
        MainActor.assumeIsolated { onProgress(name, Int(bytes), max(0, Int(total))) }
    }

    nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let name = task.taskDescription else { return }
        MainActor.assumeIsolated {
            guard running[name] === task || running[name] == nil && waits[name] != nil else { return } // stopped by the person
            running[name] = nil
            if let error {
                if let data = (error as NSError).userInfo[NSURLSessionDownloadTaskResumeData] as? Data { try? data.write(to: Self.resume(name)) }
                return finish(name, .failure(error))
            }
            let code = (task.response as? HTTPURLResponse)?.statusCode ?? 0
            finish(name, (200..<300).contains(code) ? .success(Self.done(name)) : .failure(HttpStatus(code: code)))
        }
    }

    nonisolated func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        MainActor.assumeIsolated { onSettled?(); onSettled = nil }
    }
}
