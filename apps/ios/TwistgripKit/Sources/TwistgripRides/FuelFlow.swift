import Foundation

/// An estimate of how fast the engine burns fuel, from revs and throttle: Android's `FuelFlow.rawLph`. The bike doesn't
/// report a flow, so only shares of a ride are taken from this, never litres.
enum FuelFlow {
    static let idleLitresPerHour = 0.5
    private static let k = 0.9

    static func litresPerHour(rpm: Int, throttlePct: Int, gear: Int, speedKmh: Int) -> Double {
        if rpm < 600 { return 0 }
        // Throttle shut in gear above idle: the injectors cut the fuel.
        if throttlePct <= InsightMath.throttleClosedPct, gear >= 1, rpm > 1_500, speedKmh >= 20 { return 0 }
        let load = 0.15 + 0.85 * Double(min(max(throttlePct, 0), 100)) / 100
        return idleLitresPerHour + k * Double(rpm) / 1_000 * load
    }
}
