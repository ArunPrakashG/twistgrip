import Foundation

/// How long each gear held while moving, and the time spent outside the comfortable revs. Android's `records/RecordsScreen.kt`.
public struct GearTime: Codable, Equatable, Sendable {
    private static let limiterRpm = 10_000, lugRpm = 2_000

    /// Seconds in each gear, by gear; the first place stays empty.
    public private(set) var gearS = [Double](repeating: 0, count: 8)
    public private(set) var lugS = 0.0
    public private(set) var limiterS = 0.0
    public private(set) var movingS = 0.0

    public init() {}

    public init(_ samples: [InsightSample]) {
        for (a, b) in zip(samples, samples.dropFirst()) {
            let s = RideMath.heldS(a.t, b.t)
            guard s > 0, (a.speedKmh ?? 0) > 0 else { continue }
            movingS += s
            let gear = a.gear ?? 0
            if (1...7).contains(gear) { gearS[gear] += s }
            if let rpm = a.rpm {
                if rpm > Self.limiterRpm { limiterS += s }
                if gear >= 2, rpm < Self.lugRpm { lugS += s }
            }
        }
    }

    public static func + (a: GearTime, b: GearTime) -> GearTime {
        var out = a
        for g in out.gearS.indices { out.gearS[g] += b.gearS[g] }
        out.lugS += b.lugS; out.limiterS += b.limiterS; out.movingS += b.movingS
        return out
    }

    /// Whole percent of the time in gear, for the gears used, lowest first.
    public var shares: [(gear: Int, pct: Int)] {
        let total = gearS.reduce(0, +)
        return total > 0 ? gearS.indices.filter { gearS[$0] >= 1 }.map { ($0, Int(gearS[$0] * 100 / total)) } : []
    }
}

/// The rider score of each of the last eight weeks, the last one ending now. A week is scored over all its riding.
public struct ScoreWeeks: Equatable, Sendable {
    public static let count = 8
    private static let weekS = 7 * 86_400.0

    public let scores: [Int?]

    public init(_ rides: [(start: Date, parts: [RiderMetrics])], now: Date) {
        var weeks = [[RiderMetrics]](repeating: [], count: Self.count)
        for r in rides {
            let back = Int(max(0, now.timeIntervalSince(r.start)) / Self.weekS)
            if back < Self.count { weeks[Self.count - 1 - back] += r.parts }
        }
        scores = weeks.map { RiderMetrics.combine($0)?.overall }
    }

    /// The latest scored week against the one scored before it; nil until there are two.
    public var trend: String? {
        let scored = scores.enumerated().compactMap { i, s in s.map { (i, $0) } }
        guard let last = scored.last, let before = scored.dropLast().last else { return nil }
        let gap = last.0 - before.0, d = last.1 - before.1
        let on = gap == 1 ? "the week before" : "\(gap) weeks before"
        if d == 0 { return "Level with \(on)." }
        return "\(d > 0 ? "Up" : "Down") \(abs(d)) \(abs(d) == 1 ? "point" : "points") on \(on)."
    }
}
