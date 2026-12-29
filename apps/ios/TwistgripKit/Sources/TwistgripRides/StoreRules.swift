import Foundation

/// A version as the App Store writes it, such as "1.2.0". A missing part is a zero, so "1.2" and "1.2.0" are the same.
public struct AppVersion: Comparable, Sendable {
    private let parts: [Int]

    /// Nil when it isn't numbers with dots between them.
    public init?(_ text: String) {
        let p = text.split(separator: ".", omittingEmptySubsequences: false).map { Int($0) }
        guard !p.isEmpty, !p.contains(nil), !p.contains(where: { $0! < 0 }) else { return nil }
        var n = p.map { $0! }
        while n.count > 2, n.last == 0 { n.removeLast() }
        while n.count < 2 { n.append(0) }
        parts = n
    }

    /// Without a last zero: "1.2", "1.2.1".
    public var text: String { parts.map(String.init).joined(separator: ".") }

    public static func < (a: AppVersion, b: AppVersion) -> Bool { a.parts.lexicographicallyPrecedes(b.parts) }
}

/// When iOS may be asked to show its rating window. The same limits as Android's `Reviews`: iOS decides whether it
/// really shows, and doesn't tell.
public enum RatingRules {
    public static let rides = 5
    public static let day: TimeInterval = 86_400
    /// Since the first ride on the bike.
    public static let used = 7 * day
    public static let apart = 90 * day
    /// How long after a ride is saved it may still be asked.
    public static let fresh = day / 2

    /// `rideStarts` are the rides on a real bike that were kept.
    public static func due(now: Date, rideSaved: Date?, rideStarts: [Date], version: String, askedVersion: String?, askedAt: Date?) -> Bool {
        guard let saved = rideSaved, (0...fresh).contains(now.timeIntervalSince(saved)) else { return false }
        guard version != askedVersion, askedAt.map({ now.timeIntervalSince($0) >= apart }) ?? true else { return false }
        guard rideStarts.count >= rides, let first = rideStarts.min() else { return false }
        return now.timeIntervalSince(first) >= used
    }
}
