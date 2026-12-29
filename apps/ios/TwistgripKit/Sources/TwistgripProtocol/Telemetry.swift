import Foundation

/// Latest known value of every cluster field. Mirrors `Telemetry.kt` on Android.
///
/// Values keep the wire's fixed-point scale (odometer in 0.1 km, TPMS battery in 0.1 V).
/// `Telemetry.unknown` means the field hasn't been seen yet or the cluster reported "no value".
/// A value type: the link owns one and hands copies to the screens.
public struct Telemetry: Equatable, Sendable {
    public static let unknown = -1

    public private(set) var values = [Int](repeating: Telemetry.unknown, count: Field.count)
    /// One bit per field touched by the last decode.
    public internal(set) var changed: UInt64 = 0
    /// Ticks on every change.
    public internal(set) var version: Int = 0
    public internal(set) var updatedAt: Date?

    /// 17-character VIN once the cluster sends it.
    public internal(set) var vin: String?
    /// The cluster's own Bluetooth address, aa:bb:cc:dd:ee:ff.
    public internal(set) var clusterMAC: String?

    public init() {}

    public subscript(_ field: Int) -> Int { values[field] }

    public func has(_ field: Int) -> Bool { values[field] != Telemetry.unknown }

    /// The value, or nil when the bike hasn't sent it.
    public func value(_ field: Int) -> Int? { has(field) ? values[field] : nil }

    public func wasChanged(_ field: Int) -> Bool { changed & (1 << UInt64(field)) != 0 }

    mutating func set(_ field: Int, _ v: Int) {
        if values[field] != v {
            values[field] = v
            changed |= 1 << UInt64(field)
        }
    }

    public mutating func reset() { self = Telemetry() }

    // Human-scale readers.
    public var odoKm: Double? { value(Field.odoDeciKm).map { Double($0) / 10 } }
    public var tripKm: Double? { value(Field.tripDeciKm).map { Double($0) / 10 } }
    public var engineTempC: Int? { value(Field.engineTempRaw).map { max(0, $0 - EngineTemp.offset) } }
    /// 0 is neutral.
    public var gear: Int? { value(Field.gear) }
}

/// The cluster sends engine temperature with an undocumented offset: °C + 25 or °C + 40.
/// Twistgrip reads +25 unless the rider settles it with a cold-start check.
public enum EngineTemp {
    public static let offsetA = 25
    public static let offsetB = 40
    nonisolated(unsafe) public static var offset = offsetA
}

/// Indices into `Telemetry.values`. At most 64 so `Telemetry.changed` fits a UInt64.
public enum Field {
    // 5A 10 live
    public static let speedKmh = 0
    public static let odoDeciKm = 1
    public static let fuelPct = 2
    public static let topSpeedKmh = 3
    public static let throttlePct = 4
    public static let zeroTo60DeciS = 5
    public static let avgKmpl = 6
    public static let rpm = 7

    // 5A 11 status
    public static let sensorFaults = 8
    public static let brake = 9
    public static let sideStandDown = 10
    public static let killSwitchOff = 11
    public static let serviceDue = 12
    public static let gear = 13               // 0 = neutral
    public static let batteryV = 14           // whole volts
    public static let clusterSW = 15
    public static let mil = 16
    public static let indicator = 17          // see Indicator
    public static let engineTempRaw = 18      // °C + 25
    public static let rideMode = 19
    public static let backlightPct = 20

    // 5A 12 trip
    public static let rangeKm = 21
    public static let tripDeciKm = 22
    public static let tripHours = 23
    public static let tripMinutes = 24
    public static let tripKmpl = 25
    public static let fuelCounter = 26
    public static let overspeedLimit = 27
    public static let overspeedOn = 28

    // 5A 5F TPMS (front / rear)
    public static let tpmsFrontPsi = 29
    public static let tpmsFrontTempC = 30
    public static let tpmsFrontBattDeciV = 31
    public static let tpmsRearPsi = 32
    public static let tpmsRearTempC = 33
    public static let tpmsRearBattDeciV = 34
    public static let tpmsFrontPaired = 35    // 0 = cluster reports no sensor
    public static let tpmsRearPaired = 36

    // 5A 10 byte 11: the handlebar button held right now
    public static let handlebar = 37

    // Scooters: fuel arrives as a number of bars, and the battery in 0.1 V
    public static let fuelBars = 38
    public static let batteryDeciV = 39

    public static let count = 40
}

public enum Indicator {
    public static let off = 0
    public static let right = 1
    public static let left = 2
    public static let hazard = 3
}
