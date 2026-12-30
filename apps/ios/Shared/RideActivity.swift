import ActivityKit
import Foundation

/// The ride as the lock screen and the Dynamic Island show it. Time, distance and fuel only: no speed, which iOS
/// updates too rarely to be right, and no route, place or name, because anyone holding the phone can read it.
struct RideActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var start: Date
        /// How long the bike stood at breaks, which the ride's time leaves out.
        var stoppedS: Double?
        /// When the bike last sent these values.
        var readAt: Date
        var distanceKm: Double
        var fuelPct: Int?
        var rangeKm: Int?
        /// A scooter's fuel: this many of `barsOf` bars, in place of the percentage.
        var fuelBars: Int?
        var barsOf: Int?
        var demo: Bool
        /// Set once the ride is over.
        var saved: Saved?

        /// What the ride's time is counted from.
        var clockFrom: Date { start.addingTimeInterval(stoppedS ?? 0) }
    }

    struct Saved: Codable, Hashable {
        var end: Date
        /// Nil when the gauge dropped too little to tell.
        var kmPerLitre: Double?
    }

    /// Without a new reading for this long the values are old, and iOS shows them so by itself, also when it has
    /// suspended or closed the app. iOS 27 never does that sooner than two minutes after an update.
    static let staleAfter: TimeInterval = 60
    /// How long the finished ride stays.
    static let savedFor: TimeInterval = 15 * 60
}

/// Where a tap on the lock screen goes. Invite links share the scheme (see `inviteCode(from:)`).
enum RideLink: Equatable {
    case cockpit
    /// The ride that started then.
    case ride(Date)

    var url: URL {
        switch self {
        case .cockpit: return URL(string: "twistgrip://cockpit")!
        case .ride(let start): return URL(string: "twistgrip://ride/\(Int(start.timeIntervalSince1970))")!
        }
    }

    init?(_ url: URL) {
        guard url.scheme == "twistgrip" else { return nil }
        switch url.host() {
        case "cockpit": self = .cockpit
        case "ride":
            guard let s = Int(url.lastPathComponent) else { return nil }
            self = .ride(Date(timeIntervalSince1970: Double(s)))
        default: return nil
        }
    }
}
