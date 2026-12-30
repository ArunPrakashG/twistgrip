import Foundation

/// Twistgrip's own speed alert, apart from the cluster's over-speed warning, which only the bike can set. It fires once
/// at the rider's speed, and again only after the speed has dropped well below it. Android's `alerts/SpeedAlert.kt`.
public struct SpeedAlert: Sendable {
    /// Off, or 60 to 150 km/h in fives.
    public static let usual = 100, step = 5
    public static let range = 60...150
    public static let presets = [60, 80, 100, 120]
    /// How far below it the speed has to drop, so riding at the limit doesn't chime on every frame.
    public static let rearmKmh = 5

    private var armed = true
    public init() {}

    /// Whether this frame sets it off. `limit` 0 is off.
    public mutating func onFrame(speed: Int, limit: Int) -> Bool {
        guard limit > 0 else { armed = true; return false }
        if armed, speed >= limit { armed = false; return true }
        if !armed, speed < limit - Self.rearmKmh { armed = true }
        return false
    }

    public mutating func reset() { armed = true }

    /// The next five down, or 0, off, past the lowest.
    public static func lower(_ kmh: Int) -> Int {
        let v = (kmh - 1) / step * step
        return v >= range.lowerBound ? v : 0
    }

    public static func raise(_ kmh: Int) -> Int { min(max((kmh / step + 1) * step, range.lowerBound), range.upperBound) }

    /// What the bike does about speed by itself. `clusterLimit` is nil until the bike has sent it.
    public static func note(_ kmh: Int, clusterLimit: Int?) -> String {
        guard let clusterLimit else { return "The bike keeps its own over-speed warning too. Only the bike can change that." }
        return kmh > clusterLimit ? "Your bike warns first, at \(clusterLimit)\u{00A0}km/h. Only the bike can change that."
            : "The bike's own warning stays at \(clusterLimit)\u{00A0}km/h. Only the bike can change that."
    }
}

/// The alerts that can be read out, each with its own switch under Android's key.
public enum Says: String, CaseIterable, Sendable {
    case fuel = "voice_fuel", speed = "voice_speed", indicator = "voice_indicator", stand = "voice_stand", faults = "voice_faults"

    /// The lower one is said first when two come at once.
    public var rank: Int {
        switch self {
        case .faults: return 0
        case .speed: return 1
        case .fuel, .indicator, .stand: return 2
        }
    }

    public var name: String {
        switch self {
        case .fuel: return "Low fuel"
        case .speed: return "Speed alert"
        case .indicator: return "Indicator left on"
        case .stand: return "Side stand down"
        case .faults: return "Faults"
        }
    }

    /// Nil for the alerts that are never read out. The speed alert isn't in the history, so it has no kind there.
    public static func of(_ kind: AlertKind) -> Says? {
        switch kind {
        case .fuelLow: return .fuel
        case .indicator: return .indicator
        case .stand: return .stand
        case .mil, .sensor, .engineHot, .notCharging, .batteryLow, .tyreLow: return .faults
        case .overspeed, .walkedAway, .service, .chainLube, .breakReminder, .crash: return nil
        }
    }

    public static func over(_ kmh: Int) -> String { "Over \(kmh)." }
}

/// What is waiting to be said, and in which order. Android's `alerts/Voice.kt`, without the sound.
public struct SpokenLines: Sendable {
    /// Waiting behind another alert for longer than this, it would be old news.
    static let staleMs: Int64 = 8_000
    /// One that never said it was done must not silence the rest of the ride.
    static let noAnswerMs: Int64 = 15_000

    private struct Line: Sendable { let text: String; let rank: Int; let atMs: Int64 }
    private var waiting: [Line] = []
    private var sayingSince: Int64?
    public init() {}

    public var saying: Bool { sayingSince != nil }

    public mutating func add(_ text: String, rank: Int, nowMs: Int64) {
        waiting.append(Line(text: text, rank: rank, atMs: nowMs))
    }

    /// The next one to say, which then counts as being said. Nil while another is, or with nothing left.
    public mutating func next(nowMs now: Int64) -> String? {
        if let since = sayingSince, now - since < Self.noAnswerMs { return nil }
        sayingSince = nil
        waiting.removeAll { now - $0.atMs > Self.staleMs }
        guard let best = waiting.map(\.rank).min(), let i = waiting.firstIndex(where: { $0.rank == best }) else { return nil }
        sayingSince = now
        return waiting.remove(at: i).text
    }

    public mutating func done() { sayingSince = nil }
    public mutating func clear() { waiting = []; sayingSince = nil }
}
