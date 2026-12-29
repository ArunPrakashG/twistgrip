import Foundation

/// How hard a stop was, by the peak deceleration in g.
public enum BrakeLevel: Double, CaseIterable, Sendable, Comparable {
    case firm = 0.30, hard = 0.50, panic = 0.70

    public var label: String {
        switch self {
        case .firm: return "Firm"
        case .hard: return "Hard"
        case .panic: return "Panic"
        }
    }

    public static func < (a: BrakeLevel, b: BrakeLevel) -> Bool { a.rawValue < b.rawValue }
}

/// One hard stop: the run of readings where speed fell faster than `BrakeLevel.firm`.
public struct HardBrake: Sendable, Equatable {
    /// Seconds from the ride's start.
    public let t: Double
    public let fromKmh: Int
    public let toKmh: Int
    public let peakG: Double
    public let seconds: Int
    /// Whether the brake switch was on during it, the only proof that the rider braked.
    public let braked: Bool
    public let distanceM: Int
    public var level: BrakeLevel { BrakeLevel.allCases.last { peakG >= $0.rawValue } ?? .firm }
}

/// A stop to a standstill, from the moment the brake went on.
public struct Stop: Sendable, Equatable {
    public let t: Double
    public let fromKmh: Int
    public let seconds: Double
    public let distanceM: Double
    public let avgG: Double
    public let peakG: Double
    /// How much the deceleration changed from second to second, in g; nil for a stop too short to say.
    public let jerkG: Double?
    /// The distance a `Braking.referenceG` stop from the same speed would take.
    public var idealM: Double { Braking.idealM(fromKmh) }
    /// How much of the reference grip the stop used, 0 to 1.
    public var gripUsed: Double { min(max(avgG / Braking.referenceG, 0), 1) }
}

/// Hard stops from readings a second apart. Android's `analytics/Braking.kt`. Speed is whole km/h, so a step is good
/// to about 0.03 g; 1 g is 35.3 km/h lost every second.
public enum Braking {
    static let kmhPerSPerG = 3.6 * 9.81
    private static let startG = 0.30, keepG = 0.20
    private static let minFromKmh = 20, minLostKmh = 12
    /// Without the brake switch a drop counts only when it is this hard: nothing but a brake stops a bike like that.
    private static let unbrakedG = 0.45
    /// What a bike with ABS can use on dry tarmac in a straight line: the yardstick, not a measurement.
    public static let referenceG = 0.8

    /// The distance a stop from `kmh` takes at `g`.
    public static func idealM(_ kmh: Int, g: Double = referenceG) -> Double {
        let v = Double(kmh) / 3.6
        return v * v / (2 * g * 9.81)
    }

    public static func detect(_ list: [InsightSample]) -> [HardBrake] {
        func g(_ i: Int) -> Double {
            guard let a = list[i - 1].speedKmh, let b = list[i].speedKmh else { return 0 }
            let dt = list[i].t - list[i - 1].t
            return dt > 0 && dt <= 1.5 ? Double(a - b) / dt / kmhPerSPerG : 0
        }
        var out: [HardBrake] = []
        var i = 1
        while i < list.count {
            guard g(i) >= startG else { i += 1; continue }
            let start = i - 1
            var end = i, peak = g(i)
            while end + 1 < list.count, g(end + 1) >= keepG { end += 1; peak = max(peak, g(end)) }
            let from = list[start].speedKmh ?? 0, to = list[end].speedKmh ?? 0
            // A glitch drops for one reading and comes straight back; a stop stays down.
            let rebound = end + 1 < list.count && (list[end + 1].speedKmh ?? 0) > to + 8
            let braked = list[max(0, start - 1)...end].contains { $0.brake == true }
            if from >= minFromKmh, from - to >= minLostKmh, !rebound, braked || peak >= unbrakedG {
                out.append(HardBrake(t: list[start].t, fromKmh: from, toKmh: to, peakG: peak, seconds: Int((list[end].t - list[start].t).rounded()),
                                     braked: braked, distanceM: Int(distanceM(list, start, end).rounded())))
            }
            i = end + 1
        }
        return out
    }

    /// Metres between two readings, from the speeds between them.
    static func distanceM(_ list: [InsightSample], _ from: Int, _ to: Int) -> Double {
        guard to > from else { return 0 }
        return (from + 1...to).reduce(0) { m, i in
            guard let a = list[i - 1].speedKmh, let b = list[i].speedKmh else { return m }
            let dt = list[i].t - list[i - 1].t
            return (0...1.5).contains(dt) ? m + Double(a + b) / 2 / 3.6 * dt : m
        }
    }

    /// Every stop to a standstill from 30 km/h or more with the brake on, from the first second the brake was. Good to a
    /// metre or two and a few hundredths of a g.
    public static func stops(_ list: [InsightSample]) -> [Stop] {
        func braking(_ i: Int) -> Bool { list[i].brake == true }
        var out: [Stop] = []
        for j in list.indices.dropFirst() where (list[j].speedKmh ?? 99) <= 5 && (list[j - 1].speedKmh ?? 0) > 5 {
            // The last braking at or just before the standstill, then back to where it began.
            var onset = j
            while onset > 0, j - onset <= 3, !braking(onset) { onset -= 1 }
            guard braking(onset) else { continue }
            while onset > 0, braking(onset - 1) || (onset > 1 && braking(onset - 2)) { onset -= 1 }
            guard onset < j, let v0 = list[onset].speedKmh, v0 >= 30 else { continue }
            // Every second between must be slowing, give or take 1 km/h, or this was a stop and a restart.
            guard (onset + 1...j).allSatisfy({ (list[$0].speedKmh ?? 0) <= (list[$0 - 1].speedKmh ?? 0) + 1 }) else { continue }
            let secs = list[j].t - list[onset].t
            let dist = distanceM(list, onset, j)
            guard secs > 0, dist > 0 else { continue }
            let perSec = (onset + 1...j).map { i in
                Double((list[i - 1].speedKmh ?? 0) - (list[i].speedKmh ?? 0)) / 3.6 / 9.81 / max(0.5, list[i].t - list[i - 1].t)
            }
            let changes = zip(perSec, perSec.dropFirst()).map { abs($1 - $0) }
            out.append(Stop(t: list[onset].t, fromKmh: v0, seconds: secs, distanceM: dist, avgG: Double(v0) / 3.6 / 9.81 / secs,
                            peakG: perSec.max() ?? 0, jerkG: perSec.count >= 3 ? changes.reduce(0, +) / Double(changes.count) : nil))
        }
        return out
    }
}
