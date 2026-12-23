import Foundation

/// What the battery reading says. One rule for the alerts, Garage and Health, so they never disagree. Mirrors
/// Android's `live/Charge.kt`. The bike sends whole volts only.
public enum Charge: Sendable {
    /// No reading.
    case unknown
    /// Engine off, and the battery is holding.
    case resting
    /// Engine off, and the battery is weak.
    case low
    /// Cranking or idling under 13 V. Neither says whether it charges, so this is no verdict.
    case running
    case charging
    case notCharging

    /// The verdict on one reading. A single reading can be a dip, so `ChargeRule` waits before acting on a bad one.
    public static func of(volts: Int, rpm: Int) -> Charge {
        if volts <= 0 || rpm < 0 { return .unknown }
        if rpm == 0 { return volts <= AlertWatch.weakV ? .low : .resting }
        if rpm < AlertWatch.engineRunningRPM { return .running }
        if volts >= AlertWatch.chargedV { return .charging }
        return rpm > AlertWatch.chargingRPM ? .notCharging : .running
    }
}

/// `Charge` over time, with the waits the alerts use: a bad reading counts once it has held, and a battery found not
/// charging stays so until it has charged again for a moment. Easing to idle isn't a recovery.
public struct ChargeRule: Sendable {
    /// How long a recovered reading has to hold.
    static let recoveredMs: Int64 = 5_000

    private var last = Charge.unknown
    private var sinceMs: Int64 = 0
    public private(set) var shown = Charge.unknown

    public init() {}

    @discardableResult
    public mutating func push(volts: Int, rpm: Int, nowMs: Int64) -> Charge {
        let now = Charge.of(volts: volts, rpm: rpm)
        if now != last { last = now; sinceMs = nowMs }
        let held = nowMs - sinceMs
        switch (now, shown) {
        case (.unknown, _): shown = .unknown
        case (_, .notCharging): shown = now == .charging && held >= Self.recoveredMs ? .charging : .notCharging
        case (.notCharging, _): shown = held >= AlertWatch.notChargingMs ? .notCharging : .running
        case (.low, _): shown = held >= AlertWatch.weakBatteryMs ? .low : .resting
        default: shown = now
        }
        return shown
    }
}
