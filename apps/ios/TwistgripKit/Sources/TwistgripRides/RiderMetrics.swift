import Foundation

/// How a ride was ridden, as scores from 0 to 100 (higher is smoother and cheaper to run). Android's
/// `analytics/RiderMetrics.kt`, and the two must give a ride the same score: both read `scored-ride.txt` in
/// `shared/protocol-fixtures`. Nil means the ride had too little of that kind of riding to judge.
public struct RiderMetrics: Codable, Sendable, Equatable {
    /// Seconds spent moving; the weight when several rides are put together.
    public var movingS: Int
    /// How abruptly the bike speeds up and slows down.
    public var smooth: Int?
    /// How much the twist-grip moves from second to second.
    public var throttle: Int?
    /// Whether the throttle was shut before the brake went on.
    public var anticipation: Int?
    /// How little speed wanders on a steady cruise.
    public var steady: Int?
    /// Revs kept out of lugging and the top of the range.
    public var gearFit: Int?
    /// Share of moving time that was easy on fuel.
    public var eco: Int?
    /// How evenly ordinary stops are made.
    public var stopSmooth: Int?
    /// In stops over 0.5 g, the share of the reference grip that was used.
    public var grip: Int?
    /// Stops of `BrakeLevel.hard` or more.
    public var hardBrakes: Int
    public var km: Double

    /// The headline: a weighted mean, with up to 15 points off for hard stops. `grip` stays out of it, or braking harder
    /// in an emergency would raise the score.
    public var overall: Int? {
        let parts = [(smooth, 25), (throttle, 10), (anticipation, 15), (steady, 15), (gearFit, 15), (eco, 20), (stopSmooth, 10)]
            .compactMap { v, w in v.map { ($0, w) } }
        let weight = parts.reduce(0) { $0 + $1.1 }
        guard weight >= 50 else { return nil }
        let mean = Double(parts.reduce(0) { $0 + $1.0 * $1.1 }) / Double(weight)
        let stops = km >= 1 ? Double(hardBrakes) * 100 / km : 0
        return Int(min(max(mean - min(15, stops * 1.5), 0), 100).rounded())
    }

    /// Several rides as one, each weighted by its moving time.
    public static func combine(_ rides: [RiderMetrics]) -> RiderMetrics? {
        guard !rides.isEmpty else { return nil }
        func mean(_ pick: (RiderMetrics) -> Int?) -> Int? {
            let xs = rides.compactMap { r in pick(r).map { ($0, r.movingS) } }
            let w = xs.reduce(0) { $0 + $1.1 }
            return w <= 0 ? nil : Int((xs.reduce(0.0) { $0 + Double($1.0) * Double($1.1) } / Double(w)).rounded())
        }
        return RiderMetrics(movingS: rides.reduce(0) { $0 + $1.movingS }, smooth: mean(\.smooth), throttle: mean(\.throttle),
                            anticipation: mean(\.anticipation), steady: mean(\.steady), gearFit: mean(\.gearFit), eco: mean(\.eco),
                            stopSmooth: mean(\.stopSmooth), grip: mean(\.grip), hardBrakes: rides.reduce(0) { $0 + $1.hardBrakes },
                            km: rides.reduce(0) { $0 + $1.km })
    }

    /// Each stretch of a ride without a long silence, scored on its own; `combine` puts them together.
    public static func parts(_ samples: [InsightSample], km: Double, sweetKmh: Int = Eco.defaultSweetKmh) -> [RiderMetrics] {
        InsightMath.parts(samples, km: km).map { of($0.list, km: $0.km, sweetKmh: sweetKmh) }
    }

    private static let minMovingS = 60
    /// Jerk the speed sensor's rounding alone produces; taken off before scoring.
    private static let jerkFloor = 0.35
    private static let jerkScale = 1.5
    private static let twitchScale = 12.0
    /// How far back a cruise's speed is compared.
    private static let steadyWindowS = 30.0

    public static func of(_ list: [InsightSample], km: Double, sweetKmh: Int = Eco.defaultSweetKmh) -> RiderMetrics {
        let moving = list.count { ($0.speedKmh ?? 0) > 5 }
        let hard = Braking.detect(list).count { $0.level >= .hard }
        guard moving >= minMovingS else { return RiderMetrics(movingS: moving, hardBrakes: hard, km: km) }
        let (smooth, throttle) = smoothness(list)
        let stops = Braking.stops(list)
        let calm = stops.compactMap { $0.peakG < 0.5 ? $0.jerkG : nil }
        let emergency = stops.filter { $0.peakG >= 0.5 }
        return RiderMetrics(
            movingS: moving, smooth: smooth, throttle: throttle, anticipation: anticipation(list), steady: steadiness(list),
            gearFit: gearFit(list), eco: eco(list, sweetKmh: sweetKmh),
            stopSmooth: calm.count >= 3 ? score(calm.reduce(0, +) / Double(calm.count) / 0.25) : nil,
            grip: emergency.isEmpty ? nil : Int((emergency.reduce(0) { $0 + $1.gripUsed } / Double(emergency.count) * 100).rounded()),
            hardBrakes: hard, km: km)
    }

    private static func smoothness(_ list: [InsightSample]) -> (smooth: Int?, throttle: Int?) {
        var jerk2 = 0.0, jerkN = 0, twitch = 0.0, twitchN = 0
        var before: Double?
        for (a, b) in zip(list, list.dropFirst()) {
            let dt = b.t - a.t
            guard let sa = a.speedKmh, let sb = b.speedKmh, dt > 0, dt <= 1.5, sa > 5 || sb > 5 else { before = nil; continue }
            let acc = Double(sb - sa) / 3.6 / dt
            if let before {
                let jerk = (acc - before) / dt
                jerk2 += jerk * jerk
                jerkN += 1
            }
            before = acc
            if let ta = a.throttlePct, let tb = b.throttlePct { twitch += Double(abs(tb - ta)) / dt; twitchN += 1 }
        }
        return (jerkN >= 30 ? smooth(meanSquare: jerk2 / Double(jerkN)) : nil,
                twitchN >= 30 ? score(twitch / Double(twitchN) / twitchScale) : nil)
    }

    /// Each brake press, and whether the throttle was shut for the second or two before it.
    private static func anticipation(_ list: [InsightSample]) -> Int? {
        var presses = 0, led = 0
        for i in list.indices.dropFirst() where list[i].brake == true && list[i - 1].brake != true && (list[i].speedKmh ?? 0) > 15 {
            presses += 1
            if list[max(0, i - 2)..<i].allSatisfy({ ($0.throttlePct ?? 0) <= InsightMath.throttleClosedPct }) { led += 1 }
        }
        return presses >= 3 ? Int((Double(led) * 100 / Double(presses)).rounded()) : nil
    }

    /// On cruises of 20 s or more above 40 km/h, how far speed strays from its mean over the last half minute. Moving to
    /// another steady speed costs little, and wandering around one still counts.
    private static func steadiness(_ list: [InsightSample]) -> Int? {
        var sum = 0.0, n = 0
        func cruise(_ part: Range<Int>) {
            guard part.count >= 20 else { return }
            var first = part.lowerBound, total = 0
            for i in part {
                let v = list[i].speedKmh!
                total += v
                while list[i].t - list[first].t >= steadyWindowS { total -= list[first].speedKmh!; first += 1 }
                let mean = Double(total) / Double(i - first + 1)
                sum += abs(Double(v) - mean) / mean
            }
            n += part.count
        }
        var from = 0
        for (i, s) in list.enumerated() where (s.speedKmh ?? 0) < 40 || (s.throttlePct ?? 0) > 60 { cruise(from..<i); from = i + 1 }
        cruise(from..<list.count)
        return n >= 60 ? score(sum / Double(n) / 0.10) : nil
    }

    /// Lugging (low revs with the throttle open) and the top of the range.
    private static func gearFit(_ list: [InsightSample]) -> Int? {
        var lug = 0, over = 0, inGear = 0
        for s in list {
            guard let v = s.speedKmh, let r = s.rpm, v > 5, (s.gear ?? 0) >= 1 else { continue }
            inGear += 1
            if r < 2_800, (s.throttlePct ?? 0) >= 35 { lug += 1 }
            if r > 8_000 { over += 1 }
        }
        guard inGear >= 60 else { return nil }
        return Int(min(max(100 - 250 * Double(lug) / Double(inGear) - 150 * Double(over) / Double(inGear), 0), 100))
    }

    /// Replays the eco meter over the ride and counts the seconds it called economical.
    private static func eco(_ list: [InsightSample], sweetKmh: Int) -> Int? {
        var meter = Eco.Meter()
        let values = list.compactMap { meter.push($0, sweetKmh: sweetKmh) }
        return values.count >= 60 ? Int((Double(values.count { $0 >= Eco.good }) * 100 / Double(values.count)).rounded()) : nil
    }

    /// The smoothness score of riding whose squared jerk averages this.
    static func smooth(meanSquare: Double) -> Int { score(max(0, meanSquare.squareRoot() - jerkFloor) / jerkScale) }

    /// 100 at zero, easing down: an `x` of 1 is about 37.
    private static func score(_ x: Double) -> Int { min(max(Int((100 * exp(-x)).rounded()), 0), 100) }
}
