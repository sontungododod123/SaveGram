import Photos
import SwiftUI

/// Pictures from the platforms, made as small as they are shown before they are kept.
final class Pictures: @unchecked Sendable {
    static let shared = Pictures()
    private let memory = NSCache<NSString, UIImage>()
    private let session: URLSession
    #if DEBUG
    /// Pictures for the tests.
    nonisolated(unsafe) static var draw: ((String) -> UIImage?)?
    #endif

    private init() {
        memory.totalCostLimit = 160 << 20
        let config = URLSessionConfiguration.default
        config.urlCache = URLCache(memoryCapacity: 0, diskCapacity: 300 << 20, directory: .cachesDirectory.appending(path: "pictures"))
        config.requestCachePolicy = .returnCacheDataElseLoad
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.httpMaximumConnectionsPerHost = 8
        config.timeoutIntervalForRequest = 20
        session = URLSession(configuration: config)
    }

    /// The address without what is signed: that part is a new one every time.
    private func key(_ address: String, _ side: CGFloat) -> NSString { "\(address.has("/profile_pic") ? address : address.before("?")) \(Int(side)) \(address.count)" as NSString }
    func known(_ address: String, _ side: CGFloat) -> UIImage? { memory.object(forKey: key(address, side)) }

    /// `side` is the longer one, in pixels.
    func load(_ address: String, _ side: CGFloat) async -> UIImage? {
        if let known = known(address, side) { return known }
        #if DEBUG
        if let drawn = Self.draw?(address) { memory.setObject(drawn, forKey: key(address, side)); return drawn }
        #endif
        guard let url = URL(string: address), url.scheme == "https" else { return nil }
        var request = URLRequest(url: url)
        request.setValue(Http.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(Http.referer(url), forHTTPHeaderField: "Referer")
        guard let (data, response) = try? await session.data(for: request), (response as? HTTPURLResponse)?.statusCode == 200, !Task.isCancelled else { return nil }
        guard let image = await Task.detached(priority: .userInitiated, operation: { Self.shrink(data, side) }).value else { return nil }
        memory.setObject(image, forKey: key(address, side), cost: Int(image.size.width * image.size.height * 4))
        return image
    }

    static func shrink(_ data: Data, _ side: CGFloat) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                  kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                  kCGImageSourceShouldCacheImmediately: true, kCGImageSourceThumbnailMaxPixelSize: side,
              ] as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    func clear() { memory.removeAllObjects(); session.configuration.urlCache?.removeAllCachedResponses() }
}

/// A picture from the web that fills the place it is given.
struct Remote: View {
    let address: String?
    var side: CGFloat = 480
    var fit = false
    @State private var image: UIImage?
    @State private var failed = false

    var body: some View {
        let now = image ?? address.flatMap { Pictures.shared.known($0, side) }
        Color.clear.overlay {
            if let now { Image(uiImage: now).resizable().aspectRatio(contentMode: fit ? .fit : .fill).transition(.opacity) }
            else if !fit { ZStack { Rectangle().fill(Paint.quiet); if failed || address == nil { Image(systemName: "photo").foregroundStyle(.tertiary) } } }
        }
        .clipped().contentShape(.rect)
        .task(id: address) {
            guard let address, Pictures.shared.known(address, side) == nil else { return }
            let found = await Pictures.shared.load(address, side)
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.2)) { image = found; failed = found == nil }
        }
    }
}

/// A picture or video in Photos.
struct Saved: View {
    let asset: PHAsset?
    var side: CGFloat = 400
    var fit = false
    @State private var image: UIImage?
    nonisolated private static let manager = PHCachingImageManager()

    var body: some View {
        Color.clear.overlay {
            if let image { Image(uiImage: image).resizable().aspectRatio(contentMode: fit ? .fit : .fill) } else if !fit { Rectangle().fill(Paint.quiet) }
        }
        .clipped().contentShape(.rect)
        .task(id: asset?.localIdentifier) {
            guard let asset else { return }
            let options = PHImageRequestOptions()
            options.deliveryMode = .opportunistic
            options.resizeMode = .fast
            options.isNetworkAccessAllowed = true
            let stream = AsyncStream<UIImage> { next in
                let id = Self.manager.requestImage(for: asset, targetSize: CGSize(width: side, height: side), contentMode: fit ? .aspectFit : .aspectFill, options: options) { image, info in
                    if let image { next.yield(image) }
                    if info?[PHImageResultIsDegradedKey] as? Bool != true { next.finish() }
                }
                next.onTermination = { _ in Self.manager.cancelImageRequest(id) }
            }
            for await one in stream { image = one }
        }
    }
}

/// A round picture with the colours of its platform around it.
struct Avatar: View {
    let address: String?
    let platform: Platform
    var size: CGFloat = 64
    /// Nil for no ring, false for a grey one: already watched.
    var ring: Bool? = true
    var body: some View {
        Remote(address: address, side: size * 3).frame(width: size, height: size).clipShape(.circle)
            .padding(ring == nil ? 0 : 4)
            .overlay {
                if let ring {
                    Circle().strokeBorder(ring ? AnyShapeStyle(AngularGradient(colors: [platform.field.one, platform.field.two, platform.tint, platform.field.one], center: .center)) : AnyShapeStyle(.quaternary), lineWidth: 2.5)
                }
            }
            .accessibilityHidden(true)
    }
}
