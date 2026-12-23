import Foundation

/// Builds plain bike-side frames, for the demo bike and tests. Mirrors `FrameBuilder.kt`.
/// Only the real cluster sends these on the wire; the app never writes them to a bike.
public enum FrameBuilder {

    public static func live(speedKmh: Int, odoDeciKm: Int, fuelPct: Int, topSpeedKmh: Int,
                            throttlePct: Int, zeroTo60DeciS: Int, avgKmpl: Int, rpm: Int) -> [UInt8] {
        var out = begin(Frame.startBike, Frame.idLive)
        out[2] = b(speedKmh)
        put24(&out, 3, odoDeciKm)
        out[6] = b(fuelPct)
        out[9] = b(topSpeedKmh)
        out[10] = b(throttlePct)
        out[12] = zeroTo60DeciS < 0 ? 0xFF : b(zeroTo60DeciS)
        out[13] = b(avgKmpl)
        put16(&out, 16, rpm)
        seal(&out)
        return out
    }

    /// Puts another odometer reading on a `live` frame.
    static func odometer(_ out: inout [UInt8], odoDeciKm: Int) {
        put24(&out, 3, odoDeciKm)
        seal(&out)
    }

    public static func status(gear: Int, engineTempC: Int, batteryV: Int, brake: Bool = false,
                              sideStandDown: Bool = false, indicator: Int = Indicator.off, rideMode: Int = 1,
                              backlightPct: Int = 80, mil: Bool = false) -> [UInt8] {
        var out = begin(Frame.startBike, Frame.idStatus)
        var sw = 0
        if brake { sw |= 0x02 }
        if sideStandDown { sw |= 0x40 }
        out[3] = b(sw)
        out[5] = b(gear == 0 ? 8 : gear)
        out[6] = b(batteryV)
        out[10] = mil ? 32 : 0
        out[12] = b(indicator)
        out[13] = b(engineTempC + 25)
        out[17] = b(((backlightPct / 10) << 4) | (rideMode & 0x0F))
        seal(&out)
        return out
    }

    public static func trip(rangeKm: Int, tripDeciKm: Int, tripHours: Int, tripMinutes: Int,
                            tripKmpl: Int, overspeedLimit: Int = 120, overspeedOn: Bool = false) -> [UInt8] {
        var out = begin(Frame.startBike, Frame.idTrip)
        put16(&out, 3, rangeKm < 0 ? 0xFFFF : rangeKm)
        put16(&out, 8, tripDeciKm)
        out[10] = b(tripHours)
        out[11] = b(tripMinutes)
        out[12] = b(tripKmpl)
        out[15] = b(overspeedLimit)
        out[16] = overspeedOn ? 1 : 0
        seal(&out)
        return out
    }

    /// `sensorID` is 6 bytes; `rear` picks the wheel.
    public static func tpms(sensorID: [UInt8], rear: Bool, psi: Int, tempC: Int, battDeciV: Int) -> [UInt8] {
        var out = begin(Frame.startBike, Frame.idTPMS)
        for k in 0..<6 { out[4 + k] = sensorID[k] }
        let deciPsi = psi * 10
        out[10] = b(battDeciV)
        out[11] = b(tempC + 40)
        out[12] = b(((deciPsi >> 8) & 0x0F) | (rear ? 0x20 : 0))
        out[13] = b(deciPsi)
        seal(&out)
        return out
    }

    public static func vin(_ vin: String) -> [UInt8] {
        precondition(vin.utf8.count == 17, "VIN must be 17 chars")
        var out = begin(Frame.startBike, Frame.idVIN)
        for (i, c) in vin.utf8.enumerated() { out[2 + i] = c }
        out[19] = 0xFF
        return out
    }

    /// `mac` as aa:bb:cc:dd:ee:ff; the frame stores it byte-reversed at 7..12.
    public static func clusterMAC(_ mac: String) -> [UInt8] {
        var out = begin(Frame.startCluster, Frame.idClusterMAC)
        let parts = mac.split(separator: ":")
        precondition(parts.count == 6)
        for k in 0..<6 { out[12 - k] = UInt8(parts[k], radix: 16) ?? 0 }
        out[19] = 0xFF
        return out
    }

    private static func begin(_ start: UInt8, _ id: UInt8) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: Frame.size)
        out[0] = start
        out[1] = id
        return out
    }

    /// Set [18] so bytes 0..18 sum to 0xFF.
    private static func seal(_ out: inout [UInt8]) {
        var sum = 0
        for i in 0..<18 { sum += Int(out[i]) }
        out[18] = UInt8(0xFF - (sum & 0xFF))
        out[19] = 0xFF
    }

    @inline(__always) private static func b(_ v: Int) -> UInt8 { UInt8(truncatingIfNeeded: v) }
    private static func put16(_ out: inout [UInt8], _ i: Int, _ v: Int) { out[i] = b(v >> 8); out[i + 1] = b(v) }
    private static func put24(_ out: inout [UInt8], _ i: Int, _ v: Int) { out[i] = b(v >> 16); out[i + 1] = b(v >> 8); out[i + 2] = b(v) }
}
