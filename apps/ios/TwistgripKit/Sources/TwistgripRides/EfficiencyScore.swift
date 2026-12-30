import Foundation

/// How efficiently a rider uses a bike over the last `windowDays`, never a safety rating. The same sums as Android's
/// `analytics/EfficiencyScore.kt` and the server's `score.rs`: all three are held to
/// `services/api/spec/vectors/score-1.efficiency.json`. Raise `formula` with theirs when the sums change, here or in
/// `RiderMetrics`, so kept scores are worked out again.
public enum EfficiencyScore {
    public static let formula = 3
    public static let windowDays = 90
    public static let minKm = 300.0
    public static let minRides = 5
    /// Below this share of the weights there is too little riding to call it a score.
    private static let minWeight = 50

    /// First guesses for each model, to tune on real rides. Only the RTR 310 has been ridden with the app.
    public struct Limits: Sendable, Equatable {
        public let sweetKmh: Int
        public let lugRpm: Int
        public let overRpm: Int
        public let tested: Bool
    }

    public static func limits(_ model: String?) -> Limits {
        switch model {
        case "rtr310": Limits(sweetKmh: 60, lugRpm: 2_800, overRpm: 8_000, tested: true)
        case "rtr160-180", "apache-newer": Limits(sweetKmh: 50, lugRpm: 2_500, overRpm: 8_000, tested: false)
        default: Limits(sweetKmh: 60, lugRpm: 2_800, overRpm: 8_000, tested: false)
        }
    }

    /// The parts, in the order they are listed. The names are the shared vector's.
    public enum Part: String, CaseIterable, Codable, Sendable {
        case eco, smooth, throttle, steady, anticipation, stopSmooth = "stop_smooth", engineBraking = "engine_braking", gearFit = "gear_fit", shifts

        public var weight: Int {
            switch self {
            case .eco: 40
            case .smooth, .engineBraking, .gearFit: 10
            case .anticipation: 8
            case .stopSmooth: 7
            case .throttle, .steady, .shifts: 5
            }
        }
    }

    /// One ride: the parts it had enough riding for, its moving seconds and its hard stops.
    public struct RideParts: Codable, Sendable, Equatable {
        /// By the part's name.
        public let parts: [String: Int]
        public let movingS: Int
        public let hardBrakes: Int
        public subscript(_ p: Part) -> Int? { parts[p.rawValue] }
    }

    public static func parts(_ list: [InsightSample], _ limits: Limits) -> RideParts {
        let m = RiderMetrics.of(list, km: 0, sweetKmh: limits.sweetKmh)
        guard m.movingS >= 60 else { return RideParts(parts: [:], movingS: m.movingS, hardBrakes: m.hardBrakes) }
        let all: [(Part, Int?)] = [
            (.eco, ecoMean(list, limits.sweetKmh)), (.smooth, m.smooth), (.throttle, m.throttle), (.steady, m.steady),
            (.anticipation, m.anticipation), (.stopSmooth, m.stopSmooth), (.engineBraking, engineBraking(list)),
            (.gearFit, gearFit(list, limits)), (.shifts, shifts(list, limits)),
        ]
        var parts: [String: Int] = [:]
        for (p, v) in all { parts[p.rawValue] = v }
        return RideParts(parts: parts, movingS: m.movingS, hardBrakes: m.hardBrakes)
    }

    public struct Overall: Sendable, Equatable {
        public let score: Int
        public let parts: [Part: Int]
    }

    public static func enoughRiding(km: Double, rides: Int) -> Bool { km >= minKm && rides >= minRides }

    /// The mean of each part, weighted by moving time, weighted together, less up to 10 points for hard stops.
    public static func overall(_ rides: [RideParts], km: Double) -> Overall? {
        var parts: [Part: Int] = [:]
        var sum = 0.0, weight = 0
        for p in Part.allCases {
            var time = 0, total = 0
            for r in rides { if let v = r[p] { time += r.movingS; total += v * r.movingS } }
            guard time > 0 else { continue }
            let mean = Double(total) / Double(time)
            parts[p] = round(mean)
            sum += mean * Double(p.weight)
            weight += p.weight
        }
        guard weight >= minWeight else { return nil }
        let hard = rides.reduce(0) { $0 + $1.hardBrakes }, moving = rides.reduce(0) { $0 + $1.movingS }
        let score = sum / Double(weight) - brakePenalty(hard, km: km, movingS: moving)
        return Overall(score: round(min(max(score, 0), 100)), parts: parts)
    }

    /// Town riding is allowed two hard stops in 100 km, open roads one.
    private static func brakePenalty(_ hard: Int, km: Double, movingS: Int) -> Double {
        guard km >= 1 else { return 0 }
        let kmh = km / (Double(max(movingS, 1)) / 3_600)
        return min(max(Double(hard) * 100 / km - (kmh < 35 ? 2 : 1), 0), 10)
    }

    /// Halves go up, as on Android and the server.
    private static func round(_ x: Double) -> Int { Int((x + 0.5).rounded(.down)) }

    // MARK: Parts of its own

    /// The mean of the live eco meter over the ride, in %.
    private static func ecoMean(_ list: [InsightSample], _ sweetKmh: Int) -> Int? {
        var meter = Eco.Meter()
        var n = 0, sum = 0.0
        for s in list {
            guard let v = meter.push(s, sweetKmh: sweetKmh) else { continue }
            n += 1
            sum += Double(v)
        }
        return n >= 60 ? round(sum * 100 / Double(n)) : nil
    }

    /// `RiderMetrics` judges every bike by the RTR 310's limits; this one by the model's own.
    private static func gearFit(_ list: [InsightSample], _ limits: Limits) -> Int? {
        var lug = 0, over = 0, inGear = 0
        for s in list {
            guard let v = s.speedKmh, let r = s.rpm, v > 5, (s.gear ?? 0) >= 1 else { continue }
            inGear += 1
            if r < limits.lugRpm, (s.throttlePct ?? 0) >= 35 { lug += 1 }
            if r > limits.overRpm { over += 1 }
        }
        guard inGear >= 60 else { return nil }
        let bad = 250 * Double(lug) / Double(inGear) + 150 * Double(over) / Double(inGear)
        return Int(min(max(100 - bad, 0), 100))
    }

    /// Of the speed shed with the throttle shut, the share that went to the engine rather than the brake. A best guess:
    /// the clutch isn't visible.
    private static func engineBraking(_ list: [InsightSample]) -> Int? {
        // A scooter sends no gear, so nothing says what the engine did.
        guard list.contains(where: { $0.gear != nil }) else { return nil }
        var engine = 0.0, total = 0.0, secs = 0
        for (a, b) in zip(list, list.dropFirst()) {
            let dt = b.t - a.t
            guard let sa = a.speedKmh, let sb = b.speedKmh, dt > 0, dt <= 1.5, sb < sa, sa >= 15,
                  (b.throttlePct ?? 100) <= InsightMath.throttleClosedPct else { continue }
            let energy = Double(sa * sa - sb * sb)
            total += energy
            secs += 1
            if b.brake != true, (b.gear ?? 0) >= 1, (b.rpm ?? 0) >= 1_800 { engine += energy }
        }
        return secs >= 30 ? round(min(engine / total / 0.6 * 100, 100)) : nil
    }

    /// Where gear changes landed: an upshift that lugs, a downshift that over-revs.
    private static func shifts(_ list: [InsightSample], _ limits: Limits) -> Int? {
        var all = 0, bad = 0
        for (a, b) in zip(list, list.dropFirst()) {
            guard let ga = a.gear, let gb = b.gear, let ra = a.rpm, let rb = b.rpm, ga >= 1, gb >= 1, ga != gb,
                  (a.speedKmh ?? 0) > 5, (b.speedKmh ?? 0) > 5, b.t - a.t <= 1.5 else { continue }
            all += 1
            let lands = gb > ga ? rb < limits.lugRpm && (b.throttlePct ?? 0) >= 35 : rb > limits.overRpm || rb - ra > 3_000
            if lands { bad += 1 }
        }
        return all >= 10 ? round(100 - 100 * Double(bad) / Double(all)) : nil
    }
}
