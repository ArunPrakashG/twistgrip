import Foundation

/// How kind to the tank the bike is being ridden right now, 0 to 1. Android's `analytics/Eco.kt`: a rule of thumb from
/// speed, revs, throttle and pull, not a measured fuel flow, because the bike doesn't report one.
public enum Eco {
    public static let defaultSweetKmh = 60
    /// The score at which a moment counts as economical in the summaries.
    static let good: Float = 0.6

    static func instant(speedKmh: Int, rpm: Int, gear: Int, throttlePct: Int, brake: Bool, accelKmhS: Float, sweetKmh: Int) -> Float? {
        guard speedKmh >= 5 else { return nil }     // stopped or crawling: there is nothing to judge
        if brake { return 0.1 }
        // Rolling on with the throttle shut in gear is free: the injectors cut the fuel.
        if throttlePct <= InsightMath.throttleClosedPct, gear >= 1, rpm > 1_500, speedKmh >= 20 { return 1 }
        let sweet = min(max(sweetKmh, 35), 90)
        let z = Float(speedKmh - sweet) / 28
        let speedFit = max(0.15, Float(exp(Double(-z * z))))
        let rpmFit: Float = switch rpm {
        case ..<1_500: 0.3
        case ..<3_000: 0.3 + 0.7 * Float(rpm - 1_500) / 1_500
        case ...5_500: 1
        case ..<9_000: 1 - 0.8 * Float(rpm - 5_500) / 3_500
        default: 0.2
        }
        let throttleFit: Float = throttlePct <= 25 ? 1 : throttlePct < 80 ? 1 - 0.7 * Float(throttlePct - 25) / 55 : 0.3
        let pull: Float = accelKmhS > 10 ? 0.4 : accelKmhS > 6 ? 0.6 : accelKmhS < -9 ? 0.3 : 1
        return (0.4 * speedFit + 0.3 * rpmFit + 0.3 * throttleFit) * pull
    }

    /// A running average of `instant` over the last few readings.
    struct Meter {
        private static let alpha: Float = 0.25
        private(set) var value: Float?
        private var lastSpeed: Int?
        private var lastT = 0.0

        mutating func push(_ s: InsightSample, sweetKmh: Int) -> Float? {
            let v = s.speedKmh ?? 0
            let dt = Float(s.t - lastT)
            let accel: Float = if let lastSpeed, (0.05...1.5).contains(dt) { Float(v - lastSpeed) / dt } else { 0 }
            lastSpeed = v
            lastT = s.t
            let x = Eco.instant(speedKmh: v, rpm: s.rpm ?? 0, gear: s.gear ?? 0, throttlePct: s.throttlePct ?? 0,
                                brake: s.brake == true, accelKmhS: accel, sweetKmh: sweetKmh)
            if let x, let old = value { value = abs(x - old) < 1e-4 ? x : old + Self.alpha * (x - old) } else { value = x }
            return value
        }
    }
}
