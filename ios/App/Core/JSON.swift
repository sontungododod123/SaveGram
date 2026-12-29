import Foundation

/// JSON whose shape changes without notice: a missing or retyped field reads as nil. Objects keep the order of their keys, as some readers
/// want whatever comes first on a page, and Apple's own parser loses it.
struct JSON {
    enum Kind { case missing, null, bool(Bool), number(String), string(String), array([JSON]), object([(key: String, value: JSON)]) }
    let kind: Kind
    static let missing = JSON(kind: .missing)

    var exists: Bool { if case .missing = kind { false } else if case .null = kind { false } else { true } }
    var isObject: Bool { if case .object = kind { true } else { false } }
    var isArray: Bool { if case .array = kind { true } else { false } }
    var members: [(key: String, value: JSON)] { if case .object(let all) = kind { all } else { [] } }

    func at(_ path: String...) -> JSON { at(path) }
    func at(_ path: [String]) -> JSON {
        path.reduce(self) { node, key in node.members.first { $0.key == key }?.value ?? .missing }
    }

    func str(_ path: String...) -> String? { at(path).text }
    private var text: String? {
        switch kind {
        case .string(let s): s.isEmpty ? nil : s
        case .number(let n): n
        case .bool(let b): b ? "true" : "false"
        default: nil
        }
    }
    func int(_ path: String...) -> Int {
        guard let text = at(path).text else { return 0 }
        if let whole = Int(text) { return whole }
        guard let number = Double(text), abs(number) < 9e18 else { return 0 }
        return Int(number)
    }
    func bool(_ path: String...) -> Bool { at(path).text == "true" }
    func list(_ path: String...) -> [JSON] { if case .array(let all) = at(path).kind { all } else { [] } }

    /// The first thing that `read` makes of this object or one inside it, outermost first.
    func first<T>(_ read: (JSON) -> T?) -> T? {
        switch kind {
        case .object(let all):
            if let found = read(self) { return found }
            for member in all { if let found = member.value.first(read) { return found } }
        case .array(let all):
            for value in all { if let found = value.first(read) { return found } }
        default: break
        }
        return nil
    }

    /// This object and all inside it, outermost first.
    var objects: [JSON] {
        var all: [JSON] = []
        _ = first { all.append($0); return nil as Bool? }
        return all
    }

    func find(_ matches: (JSON) -> Bool) -> JSON? { first { matches($0) ? $0 : nil } }

    /// Nil when `text` is anything but one JSON object.
    static func object(_ text: String) -> JSON? {
        var copy = text
        return copy.withUTF8 { bytes in
            var parser = Parser(bytes: bytes)
            guard let value = parser.value(depth: 0), value.isObject else { return nil }
            parser.space()
            return parser.at == bytes.count ? value : nil
        }
    }

    /// Data blocks of web pages, or an answer with one object per line, as far as they contain `mark`.
    static func objects(in page: String, with mark: String) -> [JSON] {
        blocks(page, mark) + page.split(separator: "\n").filter { $0.has(mark) }.compactMap { object(String($0.dropPrefix("for (;;);"))) }
    }

    /// The JSON in those scripts of a web page that contain `mark`.
    static func blocks(_ html: String?, _ mark: String) -> [JSON] {
        guard let html, html.has("</script>") else { return [] }
        return html.components(separatedBy: "</script>").filter { $0.has(mark) }.compactMap { part in
            guard let script = part.range(of: "<script", options: [.backwards, .literal]),
                  let end = part.range(of: ">", options: .literal, range: script.upperBound..<part.endIndex) else { return object(part) }
            return object(String(part[end.upperBound...]))
        }
    }
}

extension StringProtocol {
    func has(_ part: String) -> Bool { range(of: part, options: .literal) != nil }
    func dropPrefix(_ prefix: String) -> SubSequence { hasPrefix(prefix) ? dropFirst(prefix.count) : self[...] }
    func after(_ mark: String) -> String? { range(of: mark, options: .literal).map { String(self[$0.upperBound...]) } }
    func before(_ mark: String) -> String { range(of: mark, options: .literal).map { String(self[..<$0.lowerBound]) } ?? String(self) }
}

private struct Parser {
    let bytes: UnsafeBufferPointer<UInt8>
    var at = 0

    init(bytes: UnsafeBufferPointer<UInt8>) { self.bytes = bytes }

    mutating func space() { while at < bytes.count, [0x20, 0x0A, 0x0D, 0x09].contains(bytes[at]) { at += 1 } }

    private mutating func take(_ byte: UInt8) -> Bool {
        space()
        guard at < bytes.count, bytes[at] == byte else { return false }
        at += 1
        return true
    }

    private mutating func word(_ text: StaticString) -> Bool {
        guard at + text.utf8CodeUnitCount <= bytes.count, memcmp(bytes.baseAddress! + at, text.utf8Start, text.utf8CodeUnitCount) == 0 else { return false }
        at += text.utf8CodeUnitCount
        return true
    }

    /// `depth` keeps a page made to break the app from using up the stack.
    mutating func value(depth: Int) -> JSON? {
        space()
        guard at < bytes.count, depth < 200 else { return nil }
        switch bytes[at] {
        case UInt8(ascii: "{"):
            at += 1
            var all: [(key: String, value: JSON)] = []
            if take(UInt8(ascii: "}")) { return JSON(kind: .object(all)) }
            repeat {
                space()
                guard let key = string(), take(UInt8(ascii: ":")), let next = value(depth: depth + 1) else { return nil }
                all.append((key, next))
            } while take(UInt8(ascii: ","))
            return take(UInt8(ascii: "}")) ? JSON(kind: .object(all)) : nil
        case UInt8(ascii: "["):
            at += 1
            var all: [JSON] = []
            if take(UInt8(ascii: "]")) { return JSON(kind: .array(all)) }
            repeat {
                guard let next = value(depth: depth + 1) else { return nil }
                all.append(next)
            } while take(UInt8(ascii: ","))
            return take(UInt8(ascii: "]")) ? JSON(kind: .array(all)) : nil
        case UInt8(ascii: "\""): return string().map { JSON(kind: .string($0)) }
        case UInt8(ascii: "t"): return word("true") ? JSON(kind: .bool(true)) : nil
        case UInt8(ascii: "f"): return word("false") ? JSON(kind: .bool(false)) : nil
        case UInt8(ascii: "n"): return word("null") ? JSON(kind: .null) : nil
        default:
            let start = at
            while at < bytes.count, (0x30...0x39).contains(bytes[at]) || [0x2B, 0x2D, 0x2E, 0x45, 0x65].contains(bytes[at]) { at += 1 }
            let text = String(decoding: bytes[start..<at], as: UTF8.self)
            return Double(text) == nil ? nil : JSON(kind: .number(text))
        }
    }

    private mutating func string() -> String? {
        guard at < bytes.count, bytes[at] == UInt8(ascii: "\"") else { return nil }
        at += 1
        let start = at
        while at < bytes.count, bytes[at] != UInt8(ascii: "\""), bytes[at] != UInt8(ascii: "\\") { at += 1 }
        guard at < bytes.count else { return nil }
        if bytes[at] == UInt8(ascii: "\"") { // most have nothing to decode
            defer { at += 1 }
            return String(decoding: bytes[start..<at], as: UTF8.self)
        }
        var out = Array(bytes[start..<at])
        while at < bytes.count {
            let byte = bytes[at]
            at += 1
            if byte == UInt8(ascii: "\"") { return String(decoding: out, as: UTF8.self) }
            guard byte == UInt8(ascii: "\\") else { out.append(byte); continue }
            guard at < bytes.count else { return nil }
            let escape = bytes[at]
            at += 1
            switch escape {
            case UInt8(ascii: "n"): out.append(0x0A)
            case UInt8(ascii: "t"): out.append(0x09)
            case UInt8(ascii: "r"): out.append(0x0D)
            case UInt8(ascii: "b"): out.append(0x08)
            case UInt8(ascii: "f"): out.append(0x0C)
            case UInt8(ascii: "u"):
                guard var code = hex() else { return nil }
                if (0xD800..<0xDC00).contains(code), at + 1 < bytes.count, bytes[at] == UInt8(ascii: "\\"), bytes[at + 1] == UInt8(ascii: "u") {
                    let back = at
                    at += 2
                    guard let low = hex() else { return nil }
                    if (0xDC00..<0xE000).contains(low) { code = 0x10000 + (code - 0xD800) << 10 + (low - 0xDC00) } else { at = back }
                }
                out.append(contentsOf: String(Character(Unicode.Scalar(code) ?? "\u{FFFD}")).utf8)
            default: out.append(escape)
            }
        }
        return nil
    }

    private mutating func hex() -> UInt32? {
        guard at + 4 <= bytes.count, let code = UInt32(String(decoding: bytes[at..<at + 4], as: UTF8.self), radix: 16) else { return nil }
        at += 4
        return code
    }
}

/// A regular expression. `\w` and `\d` also match letters and digits of other scripts here, so patterns for names spell theirs out.
struct Rx {
    private let rx: NSRegularExpression
    init(_ pattern: String, _ options: NSRegularExpression.Options = []) { rx = try! NSRegularExpression(pattern: pattern, options: options) }

    /// Whether it matches all of `text`.
    func fits(_ text: String) -> Bool {
        let whole = NSRange(text.startIndex..., in: text)
        return rx.firstMatch(in: text, options: .anchored, range: whole)?.range == whole
    }
    func groups(_ text: String) -> [String]? { rx.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)).map { read($0, text) } }
    func all(_ text: String) -> [[String]] { rx.matches(in: text, range: NSRange(text.startIndex..., in: text)).map { read($0, text) } }
    func replace(_ text: String, _ template: String) -> String {
        rx.stringByReplacingMatches(in: text, range: NSRange(text.startIndex..., in: text), withTemplate: template)
    }
    private func read(_ match: NSTextCheckingResult, _ text: String) -> [String] {
        (0..<match.numberOfRanges).map { Range(match.range(at: $0), in: text).map { String(text[$0]) } ?? "" }
    }
}
