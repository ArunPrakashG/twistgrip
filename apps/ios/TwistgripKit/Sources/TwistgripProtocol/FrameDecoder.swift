import Foundation

/// Decodes plain (already un-XORed) frames into a `Telemetry`. Mirrors `FrameDecoder.kt` on Android.
public enum FrameDecoder {

    /// Merge `f` into `t`. Returns false for unknown, short or corrupt frames, leaving `t` untouched.
    @discardableResult
    public static func decode(_ f: [UInt8], into t: inout Telemetry, at now: Date, model: ModelProfile = Models.default) -> Bool {
        guard f.count == Frame.size else { return false }
        var next = t
        next.changed = 0
        let handled: Bool
        switch f[0] {
        case Frame.startBike where model.frames == .scooter:
            handled = scooter(f, &next, model)
        case Frame.startBike:
            switch f[1] {
            case Frame.idLive: handled = Frame.checksumOK(f) && live(f, &next, model)
            case Frame.idStatus: handled = Frame.checksumOK(f) && (model.frames == .ronin ? roninStatus(f, &next, model) : status(f, &next, model))
            case Frame.idTrip: handled = Frame.checksumOK(f) && trip(f, &next, model)
            case Frame.idEngine: handled = model.frames == .ronin && Frame.checksumOK(f) && engine(f, &next)
            case Frame.idTPMS: handled = Frame.checksumOK(f) && tpms(f, &next, model)
            case Frame.idVIN: handled = vin(f, &next)             // no checksum on this frame
            default: handled = false
            }
        case Frame.startCluster:
            handled = f[1] == Frame.idClusterMAC && clusterMAC(f, &next)   // no checksum on this frame
        default:
            handled = false
        }
        guard handled else { return false }
        next.updatedAt = now
        if next.changed != 0 { next.version += 1 }
        t = next
        return true
    }

    private static func live(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        t.set(Field.speedKmh, Frame.u8(f, 2))
        t.set(Field.odoDeciKm, Frame.u24(f, 3))
        t.set(Field.fuelPct, Frame.u8(f, 6))
        t.set(Field.topSpeedKmh, Frame.u8(f, 9))
        t.set(Field.throttlePct, model.frames == .ronin ? Frame.u8(f, 10) / 2 : Frame.u8(f, 10))
        t.set(Field.handlebar, handlebar(Frame.u8(f, 11), model))
        let z = Frame.u8(f, 12)
        t.set(Field.zeroTo60DeciS, z == 0xFF ? Telemetry.unknown : z)
        t.set(Field.avgKmpl, Frame.u8(f, 13))
        t.set(Field.rpm, Frame.u16(f, 16))
        return true
    }

    private static func status(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        let sw = Frame.u8(f, 3)
        let lights = Frame.u8(f, 17)
        t.set(Field.sensorFaults, Frame.u8(f, 2))
        t.set(Field.brake, sw & 0x02 != 0 ? 1 : 0)
        t.set(Field.sideStandDown, sw & 0x40 != 0 ? 1 : 0)
        t.set(Field.killSwitchOff, sw & 0x80 != 0 ? 1 : 0)
        t.set(Field.serviceDue, Frame.u8(f, 4))
        t.set(Field.gear, gear(Frame.u8(f, 5), model))
        t.set(Field.batteryV, Frame.u8(f, 6))
        t.set(Field.clusterSW, Frame.u8(f, 7))
        t.set(Field.mil, Frame.u8(f, 10) == 32 ? 1 : 0)
        let ind = Frame.u8(f, 12)
        t.set(Field.indicator, (1...3).contains(ind) ? ind : Indicator.off)
        t.set(Field.engineTempRaw, Frame.u8(f, 13))
        t.set(Field.rideMode, rideMode(lights & 0x0F, model))
        t.set(Field.backlightPct, (lights >> 4) * 10)
        return true
    }

    /// The Ronin's 5A 11. The kill switch and the sensor faults are left unknown: which way round the switch reads, and
    /// the order of the fault bits, need a real bike.
    private static func roninStatus(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        let sw = Frame.u8(f, 3)
        let telltales = Frame.u8(f, 13)
        let lights = Frame.u8(f, 17)
        let left = telltales & 0x02 != 0
        let right = telltales & 0x04 != 0
        t.set(Field.brake, sw & 0x02 != 0 ? 1 : 0)
        t.set(Field.sideStandDown, sw & 0x40 != 0 ? 1 : 0)
        t.set(Field.serviceDue, Frame.u8(f, 4))
        t.set(Field.gear, gear(Frame.u8(f, 5) & 0x0F, model))   // the high half is a shift hint
        t.set(Field.clusterSW, Frame.u8(f, 7))
        t.set(Field.mil, Frame.u8(f, 10) & 0x20 != 0 ? 1 : 0)
        t.set(Field.indicator, left && right ? Indicator.hazard : left ? Indicator.left : right ? Indicator.right : Indicator.off)
        let mode = lights & 0x0F
        if mode <= 3 { t.set(Field.rideMode, mode) }
        t.set(Field.backlightPct, (lights >> 4) * 10)
        return true
    }

    /// The Ronin's 5A 18: battery in 0.1 V and engine temperature as °C + 40, kept here the way the other bikes send them.
    private static func engine(_ f: [UInt8], _ t: inout Telemetry) -> Bool {
        t.set(Field.batteryV, (Frame.u8(f, 11) + 5) / 10)
        t.set(Field.engineTempRaw, max(Frame.u8(f, 8) - EngineTemp.offsetB + EngineTemp.offset, 0))
        return true
    }

    /// The scooters send no checksum: the revs run into its place. So a frame counts only when every value could be true.
    private static func scooter(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        guard f[19] == 0xFF else { return false }
        switch f[1] {
        case Frame.idLive:
            return scooterLive(f, &t, model)
        case Frame.idStatus:
            t.set(Field.clusterSW, Frame.u8(f, 7))
            if model.batteryInStatus { deciVolts(Frame.u8(f, 6), &t) }
            return true
        case Frame.idEngine:
            deciVolts(Frame.u8(f, 11), &t)
            return true
        case Frame.idVIN:
            return vin(f, &t)
        default:
            return false
        }
    }

    private static func scooterLive(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        let speed = Frame.u8(f, 2)
        let odo = Frame.u24(f, 3)
        let throttle = Frame.u8(f, 10)
        let rpm = Frame.u16(f, 17)
        guard speed <= 150, odo < 10_000_000, throttle <= 200, rpm <= 12_000 else { return false }
        t.set(Field.speedKmh, speed)
        t.set(Field.odoDeciKm, odo)
        let bars = Frame.u8(f, 6) & 0x0F   // the high half is a warning light on some and the backlight on others
        if bars <= model.fuelBars { t.set(Field.fuelBars, bars) }
        t.set(Field.rideMode, Frame.u8(f, 8) & 0x0F == 1 ? 1 : 0)   // 1 power, else eco
        t.set(Field.topSpeedKmh, Frame.u8(f, 9))
        t.set(Field.throttlePct, throttle / 2)
        let z = Frame.u8(f, 13)
        t.set(Field.zeroTo60DeciS, (1...150).contains(z) ? z : Telemetry.unknown)
        t.set(Field.rpm, rpm)
        return true
    }

    /// A 12 V battery in 0.1 V; anything it could never read is no reading.
    private static func deciVolts(_ raw: Int, _ t: inout Telemetry) {
        guard (80...170).contains(raw) else { return }
        t.set(Field.batteryDeciV, raw)
        t.set(Field.batteryV, (raw + 5) / 10)
    }

    /// 5A 11 byte 5: 0 or 8 is neutral. A number above the bike's top gear is no reading at all.
    static func gear(_ raw: Int, _ model: ModelProfile) -> Int {
        if raw == 0 || raw == 8 { return 0 }
        return raw >= 1 && raw <= model.gears ? raw : Telemetry.unknown
    }

    /// 5A 10 byte 11: 1 answer, 2 reject, 3 reject with SMS, 4 voice, 0 none. The voice bits differ per bike.
    static func handlebar(_ raw: Int, _ model: ModelProfile) -> Int {
        if (1...4).contains(raw) { return raw }
        return raw & model.voiceMask == model.voiceMask ? 4 : 0
    }

    /// The official app's two maps: premium keeps 0-4 and folds 10 into 4; standard keeps 0-3 and folds 9-12 into 3.
    static func rideMode(_ raw: Int, _ model: ModelProfile) -> Int {
        if model.premiumRideModes {
            switch raw { case 0...4: return raw; case 10: return 4; default: return 0 }
        }
        switch raw { case 0...3: return raw; case 9...12: return 3; default: return 0 }
    }

    private static func trip(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        let range = Frame.u16(f, 3)
        t.set(Field.rangeKm, range == 0xFFFF ? Telemetry.unknown : range)
        t.set(Field.tripDeciKm, Frame.u16(f, 8))
        t.set(Field.tripHours, Frame.u8(f, 10))
        t.set(Field.tripMinutes, Frame.u8(f, 11))
        t.set(Field.tripKmpl, Frame.u8(f, 12))
        t.set(Field.fuelCounter, Frame.u16(f, 13))
        if model.frames == .ronin { return true }   // no overspeed setting in the Ronin's
        t.set(Field.overspeedLimit, Frame.u8(f, 15))
        t.set(Field.overspeedOn, Frame.u8(f, 16) & 1)
        return true
    }

    private static func tpms(_ f: [UInt8], _ t: inout Telemetry, _ model: ModelProfile) -> Bool {
        let flags = Frame.u8(f, 12)
        let rear = flags & 0x20 != 0
        var id = 0
        for i in 4...9 { id |= Frame.u8(f, i) }
        let word = (flags & 0x0F) << 8 | Frame.u8(f, 13)
        // No sensor id and no pressure: that wheel has no sensor. A pressure counts without an id, as in the stock app.
        let sensor = id != 0 || (word != 0 && word != 0xFFF)
        t.set(rear ? Field.tpmsRearPaired : Field.tpmsFrontPaired, sensor ? 1 : 0)
        if !sensor { return true }
        // The RTR 310 sends 0.1 psi; the other Apaches send kPa.
        let psi = model.tpmsKPa ? Int((Double(word) * 0.145038).rounded()) : (word + 5) / 10
        let temp = Frame.u8(f, 11) - 40
        let batt = Frame.u8(f, 10)
        if rear {
            t.set(Field.tpmsRearPsi, psi); t.set(Field.tpmsRearTempC, temp); t.set(Field.tpmsRearBattDeciV, batt)
        } else {
            t.set(Field.tpmsFrontPsi, psi); t.set(Field.tpmsFrontTempC, temp); t.set(Field.tpmsFrontBattDeciV, batt)
        }
        return true
    }

    private static func vin(_ f: [UInt8], _ t: inout Telemetry) -> Bool {
        let bytes = Array(f[2..<19])
        guard bytes.allSatisfy({ (0x30...0x5A).contains($0) }) else { return false }   // VINs are 0-9 / A-Z only
        let s = String(decoding: bytes, as: UTF8.self)
        if t.vin != s { t.vin = s }
        return true
    }

    private static func clusterMAC(_ f: [UInt8], _ t: inout Telemetry) -> Bool {
        let mac = stride(from: 12, through: 7, by: -1).map { String(format: "%02x", f[$0]) }.joined(separator: ":")
        if t.clusterMAC != mac { t.clusterMAC = mac }
        return true
    }
}
