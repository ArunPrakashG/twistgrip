import Foundation
import TwistgripProtocol

/// What raised an alert: Twistgrip's own rule, or a warning the cluster sent.
public enum AlertSource: String, Sendable { case twistgrip = "pitwall", cluster }

/// The alert kinds, named as Android's `AlertKind` so a rider's history means the same on both phones.
public enum AlertKind: String, CaseIterable, Sendable {
    case indicator, notCharging = "not_charging", batteryLow = "battery_low", mil, fuelLow = "fuel_low", overspeed, sensor
    case walkedAway = "walked_away", stand, engineHot = "engine_hot", tyreLow = "tyre_low"
    /// Counted on the odometer by `Upkeep`, not by the watch.
    case service, chainLube = "chain_lube"
    /// About the rider, not the bike, so it is never in the history. From `BreakReminder`.
    case breakReminder = "break_reminder"
    /// A hard knock and a sudden stop, and what the rider said about it. From `CrashCheck`.
    case crash
}

/// The rider's alert choices. Defaults are Android's: every rule on but the break reminder, indicator after 25 s, fuel at 10 %, tyres at 25 psi.
public struct AlertSettings: Equatable, Sendable {
    public var indicator = true
    public var indicatorS = 25
    public var fuel = true
    public var lowFuelPct = 10
    /// The same on a scooter, which sends its fuel in bars.
    public var lowFuelBars = 1
    public var stand = true
    public var battery = true
    public var mil = true
    public var engine = true
    public var tyre = true
    public var tyreLowPsi = 25
    public var walkedAway = true
    /// The service and the chain lube.
    public var service = true
    /// Off until the rider asks for it.
    public var breaks = false
    public var breakMin = 90
    /// The speed alert, in km/h; 0 is off. `SpeedAlert` goes by it.
    public var speedKmh = SpeedAlert.usual

    public static let breakMinSteps = [60, 90, 120]
    public static let indicatorSteps = [15, 20, 25, 30]
    public static let lowFuelSteps = [10, 15, 20, 25]
    public static let lowFuelBarsSteps = [1, 2]
    public static let tyreLowSteps = [20, 22, 25, 28, 30, 32]
    public init() {}
}

public struct FiredAlert: Equatable, Sendable {
    public let kind: AlertKind
    public let source: AlertSource
    public let title: String
    public let detail: String
    public let atMs: Int64
    /// For the history only, never a notification.
    public var quiet = false
    /// The words when it's read out. Nil for one that never is.
    public var say: String?
}

/// Twistgrip's alert rules and the cluster's warnings, run on every decoded frame. A line-by-line port of Android's
/// `alerts/Watch.kt`. The speed alert is in `SpeedAlert`, service and chain lube are in
/// `Upkeep`. Each alert fires once per occurrence. Whether it also posts a notification (never for the demo bike) is the app's call.
public final class AlertWatch {
    public static let notChargingMs: Int64 = 30_000
    public static let weakBatteryMs: Int64 = 15_000
    public static let chargingRPM = 2_000
    public static let chargedV = 13
    public static let weakV = 11
    public static let standKmh = 5
    public static let streamingMs: Int64 = 3_000
    static let engineHotC = 105
    static let engineHotMs: Int64 = 20_000
    static let tyreLowMs: Int64 = 8_000
    /// Fuel moves about in the tank, so a scooter's bars have to stay low this long.
    static let lowBarsMs: Int64 = 10_000
    public static let lowBarsDetail = "Fill up soon."
    public static func bars(_ n: Int) -> String { n == 1 ? "1 bar" : "\(n) bars" }
    public static func lowBarsTitle(_ n: Int) -> String { n == 0 ? "Fuel: no bars left" : "Fuel: \(bars(n)) left" }
    public static func lowFuelSaid(_ pct: Int) -> String { "Fuel is at \(pct) percent." }
    public static func lowBarsSaid(_ n: Int) -> String { n == 0 ? "Fuel has no bars left." : "Fuel has \(bars(n)) left." }
    /// Above cranking, below any idle: the RTR 310 idles near 1,400 rpm.
    static let engineRunningRPM = 500
    /// How long the engine runs before a lit MIL counts. The bulb check ends within a few seconds of starting.
    static let milGraceMs: Int64 = 10_000
    /// Over the cluster's limit for this long is worth a line in the history.
    static let overMs: Int64 = 5_000
    /// Back under the limit by this much ends it, so holding right at the limit is one line and not many.
    static let overClearKmh = 3
    /// Without frames for this long, what the bike did in between is unknown, so it ends where the frames did.
    static let overGapMs: Int64 = 10_000

    private var indicatorSince: Int64 = 0, indicatorFired = false
    private var notChargingSince: Int64 = 0, notChargingFired = false
    private var lowBatterySince: Int64 = 0, lowBatteryFired = false
    private var milFired = false, runningSince: Int64 = 0
    private var barsLowSince: Int64 = 0
    private var fuelFired = false, faultsFired = false, standFired = false
    private var hotSince: Int64 = 0, hotFired = false
    private var tyreSince: Int64 = 0, tyreFired = false
    private var overSince: Int64 = 0, overLast: Int64 = 0, overSeen: Int64 = 0
    private var overLimit = 0, overPeak = 0

    // The real bike's last frame, for telling a walk-away from key-off. Kept across reset(): the link coming back is
    // what answers a walk-away.
    private var bikeFrameMs: Int64 = 0, bikeSpeed = 0
    public private(set) var walkedAtMs: Int64 = 0

    public init() {}

    /// A new source (the bike or the demo) starts every rule afresh.
    public func reset() {
        indicatorSince = 0; indicatorFired = false
        notChargingSince = 0; notChargingFired = false
        lowBatterySince = 0; lowBatteryFired = false
        milFired = false; runningSince = 0
        fuelFired = false; barsLowSince = 0; faultsFired = false; standFired = false
        hotSince = 0; hotFired = false; tyreSince = 0; tyreFired = false
        overSince = 0; overPeak = 0
    }

    /// Rules for one frame. `fromBike` is false for the demo bike, which never counts towards a walk-away.
    public func onFrame(_ t: Telemetry, nowMs now: Int64, fromBike: Bool, settings s: AlertSettings) -> [FiredAlert] {
        var out: [FiredAlert] = []
        func fire(_ k: AlertKind, _ src: AlertSource, _ title: String, _ detail: String, quiet: Bool = false, say: String? = nil) {
            out.append(FiredAlert(kind: k, source: src, title: title, detail: detail, atMs: now, quiet: quiet, say: say))
        }
        let v = t.values
        let unknown = Telemetry.unknown
        let speed = max(0, v[Field.speedKmh])
        let rpm = max(0, v[Field.rpm])
        if fromBike { bikeFrameMs = now; bikeSpeed = speed }

        let ind = v[Field.indicator]
        if s.indicator, ind == Indicator.left || ind == Indicator.right, speed > 15 {
            if indicatorSince == 0 { indicatorSince = now }
            if !indicatorFired, now - indicatorSince >= Int64(s.indicatorS) * 1000 {
                indicatorFired = true
                fire(.indicator, .twistgrip, "\(ind == Indicator.left ? "Left" : "Right") indicator on for \(s.indicatorS) s",
                     "Still blinking at \(speed) km/h, so Twistgrip pinged you.", say: "Your indicator is still on.")
            }
        } else if ind == Indicator.off {
            indicatorSince = 0; indicatorFired = false
        }

        // Side stand: down while moving, once until it goes up again.
        let stand = v[Field.sideStandDown]
        if s.stand, stand == 1, speed >= Self.standKmh, !standFired {
            standFired = true
            fire(.stand, .twistgrip, "Side stand down", "Still down at \(speed) km/h", say: "The side stand is down.")
        } else if stand == 0 { standFired = false }

        let volts = v[Field.batteryV]
        if s.battery, volts != unknown {
            if rpm > Self.chargingRPM, volts < Self.chargedV {
                if notChargingSince == 0 { notChargingSince = now }
                if !notChargingFired, now - notChargingSince >= Self.notChargingMs {
                    notChargingFired = true
                    fire(.notCharging, .twistgrip, "Battery not charging", "\(volts) V with the engine running", say: "The battery is not charging.")
                }
            } else { notChargingSince = 0 }
            // The self-start dips the voltage with the engine not yet turning, so wait out the dip.
            if rpm == 0, (1...Self.weakV).contains(volts) {
                if lowBatterySince == 0 { lowBatterySince = now }
                if !lowBatteryFired, now - lowBatterySince >= Self.weakBatteryMs {
                    lowBatteryFired = true
                    fire(.batteryLow, .twistgrip, "Battery low", "\(volts) V with the engine off", say: "The battery is low.")
                }
            } else { lowBatterySince = 0 }
        }

        // Engine hot: sustained, because a brief spike in traffic is normal. Re-arms once it cools.
        if s.engine, let temp = t.engineTempC {
            if temp >= Self.engineHotC {
                if hotSince == 0 { hotSince = now }
                if !hotFired, now - hotSince >= Self.engineHotMs {
                    hotFired = true
                    fire(.engineHot, .twistgrip, "Engine hot: \(temp) °C",
                         speed < 15 ? "Crawling or stopped. Find some airflow, or switch off for a few minutes." : "Ease off for a while and let it cool.",
                         say: "The engine is hot.")
                }
            } else {
                hotSince = 0
                if temp <= Self.engineHotC - 10 { hotFired = false }
            }
        }

        // Low tyre pressure, only for a paired sensor, held for a few seconds so a bump does not trip it.
        if s.tyre, speed > 10 {
            let f = v[Field.tpmsFrontPaired] == 0 ? unknown : v[Field.tpmsFrontPsi]
            let r = v[Field.tpmsRearPaired] == 0 ? unknown : v[Field.tpmsRearPsi]
            if let low = [("Front", f), ("Rear", r)].first(where: { $0.1 != unknown && (1..<s.tyreLowPsi).contains($0.1) }) {
                if tyreSince == 0 { tyreSince = now }
                if !tyreFired, now - tyreSince >= Self.tyreLowMs {
                    tyreFired = true
                    fire(.tyreLow, .twistgrip, "\(low.0) tyre low: \(low.1) psi", "Below your \(s.tyreLowPsi) psi alert level. Check it at the next stop.",
                         say: "The \(low.0.lowercased()) tyre is low.")
                }
            } else { tyreSince = 0; tyreFired = false }
        }

        // Only a light that stays on with the engine running counts: at key-on it's on as a bulb check.
        runningSince = rpm >= Self.engineRunningRPM ? (runningSince == 0 ? now : runningSince) : 0
        let running = runningSince != 0 && now - runningSince >= Self.milGraceMs
        if s.mil, v[Field.mil] == 1, running, !milFired {
            milFired = true
            fire(.mil, .cluster, "Engine warning light", "The cluster turned on the MIL", say: "The engine light is on.")
        }

        // Fuel reads high on the side stand, so only trust it upright and moving.
        let fuel = v[Field.fuelPct]
        if s.fuel, fuel != unknown, speed > 0, v[Field.sideStandDown] == 0, fuel <= s.lowFuelPct, !fuelFired {
            fuelFired = true
            let range = v[Field.rangeKm]
            fire(.fuelLow, .twistgrip, "Fuel at \(fuel)%", range > 0 ? "About \(range) km of range left" : "Range unknown",
                 say: Self.lowFuelSaid(fuel))
        }

        // A scooter's bars. It never says whether its stand is down, so they count while it rides.
        let bars = v[Field.fuelBars]
        if s.fuel, bars != unknown, bars <= s.lowFuelBars {
            if speed > 0, barsLowSince == 0 { barsLowSince = now }
            if speed > 0, !fuelFired, now - barsLowSince >= Self.lowBarsMs {
                fuelFired = true
                fire(.fuelLow, .twistgrip, Self.lowBarsTitle(bars), Self.lowBarsDetail, say: Self.lowBarsSaid(bars))
            }
        } else if bars != unknown { barsLowSince = 0 }

        let faults = v[Field.sensorFaults]
        if faults > 0, !faultsFired {
            faultsFired = true
            fire(.sensor, .cluster, "Sensor fault", "The cluster reports a fault: \(SensorFaults.words(faults))", say: "The bike reports a sensor fault.")
        } else if faults == 0 { faultsFired = false }

        // Over speed: logged once it is over, with how long and how fast. The cluster sends its limit and whether its
        // alert is switched on, both stored settings (docs/RTR310-BLE-PROTOCOL.md), so the speed decides, not the flag.
        func endOver() {
            let ms = overLast - overSince
            if ms >= Self.overMs {
                fire(.overspeed, .cluster, "Over \(overLimit) km/h for \(Self.duration(ms / 1000))",
                     "Peak \(overPeak) km/h. The limit is the one set on the cluster.", quiet: true)
            }
            overSince = 0; overPeak = 0
        }
        if overSince != 0, now - overSeen > Self.overGapMs { endOver() }
        overSeen = now
        let limit = v[Field.overspeedLimit]
        let limitOn = v[Field.overspeedOn] == 1 && limit > 0
        if limitOn, speed > limit {
            if overSince == 0 { overSince = now; overLimit = limit }
            overLast = now
            overPeak = max(overPeak, speed)
        } else if overSince != 0, !limitOn || speed <= limit - Self.overClearKmh {
            endOver()
        }
        return out
    }

    /// The link to the real bike dropped. If the cluster was still streaming with the bike stopped, the rider walked
    /// off with the key on: at key-off the cluster goes quiet first.
    public func onLinkLost(nowMs now: Int64, settings s: AlertSettings) -> FiredAlert? {
        guard s.walkedAway, bikeFrameMs != 0, now - bikeFrameMs <= Self.streamingMs, bikeSpeed == 0, walkedAtMs == 0 else { return nil }
        walkedAtMs = now
        return FiredAlert(kind: .walkedAway, source: .twistgrip, title: "Walked away, ignition on",
                          detail: "The link dropped with the cluster still on. Check the key.", atMs: now)
    }

    /// Frames from the bike again after a walk-away: the detail to add to that alert, once.
    public func backAfterWalkAway(nowMs now: Int64) -> String? {
        guard walkedAtMs != 0 else { return nil }
        let mins = (now - walkedAtMs) / 60_000
        walkedAtMs = 0
        return mins < 1 ? "You were back within a minute" : "You were back in \(mins) min"
    }

    public func forgetLink() { bikeFrameMs = 0; bikeSpeed = 0; walkedAtMs = 0 }

    static func duration(_ secs: Int64) -> String { secs < 60 ? "\(secs) s" : "\(secs / 60) min \(secs % 60) s" }
}
