import Foundation

/// Cluster frames (see docs/RTR310-BLE-PROTOCOL.md). Mirrors `core/protocol/.../Frame.kt` on Android.
///
/// 20 bytes: [0] start, [1] id, [2..17] payload, [18] checksum, [19] 0xFF.
/// Bytes 2..18 are XORed with the model's key on the wire (0xEA for the RTR 310, see `Models`).
public enum Frame {
    public static let size = 20
    public static let serviceUUID = "5456534D-5647-5341-5342-454E544F5251"
    public static let rxUUID = "5354"   // notify
    public static let txUUID = "5352"   // write with response

    /// The cluster stops streaming about 9 s after the last status frame.
    public static let keepAliveInterval: TimeInterval = 2

    public static let startBike: UInt8 = 0x5A
    public static let startCluster: UInt8 = 0x5B
    public static let idLive: UInt8 = 0x10
    public static let idStatus: UInt8 = 0x11
    public static let idTrip: UInt8 = 0x12
    public static let idEngine: UInt8 = 0x18
    public static let idTPMS: UInt8 = 0x5F
    public static let idVIN: UInt8 = 0x7D
    public static let idClusterMAC: UInt8 = 0x42
    public static let idPhoneStatus: UInt8 = 0x4A

    public static let defaultKey: UInt8 = 0xEA

    /// 5A 10 byte 11: the cluster's ignition-off event.
    public static let keyOffEvent: UInt8 = 0x80

    /// XOR bytes 2..18 with `key`. The same call encodes and decodes.
    public static func xor(_ f: inout [UInt8], key: UInt8 = defaultKey) {
        guard f.count == size else { return }
        for i in 2..<(size - 1) { f[i] ^= key }
    }

    /// Bytes 0..18 of a plain frame sum to 0xFF (mod 256).
    public static func checksumOK(_ f: [UInt8]) -> Bool {
        guard f.count == size else { return false }
        var sum = 0
        for i in 0..<(size - 1) { sum += Int(f[i]) }
        return sum & 0xFF == 0xFF
    }

    /// The plain 5B 4A phone-status frame (clock, date, calls). The link XORs it before writing.
    /// This frame doubles as the keep-alive. Byte for byte what Android's `Frame.writePhoneStatus` builds.
    public static func phoneStatus(
        hour24: Int, minute: Int, second: Int, day: Int, month: Int, year: Int,
        callStatus: UInt8 = CallStatus.idle, missedCalls: Int = 0,
        layout: ModelProfile.StatusLayout = .callStateAt15
    ) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: size)
        let h12 = hour24 % 12 == 0 ? 12 : hour24 % 12
        out[0] = startCluster
        out[1] = idPhoneStatus
        out[2] = 0x45                       // signal/battery digits, the value the stock app sends
        out[3] = layout.overspeed           // overspeed limit sent when the alert is off (the cluster keeps its own)
        out[6] = UInt8(truncatingIfNeeded: h12)
        out[7] = UInt8(truncatingIfNeeded: minute)
        out[8] = UInt8(truncatingIfNeeded: second)
        out[9] = hour24 < 12 ? 0 : 1
        out[10] = UInt8(min(max(missedCalls, 0), 99))
        out[12] = UInt8(truncatingIfNeeded: day)
        out[13] = UInt8(truncatingIfNeeded: month)
        out[14] = UInt8(truncatingIfNeeded: year % 100)
        switch layout {
        case .callStateAt15: out[15] = callStatus
        case .noCallState: break
        case .callStateAt18: out[18] = callStatus
        // The outside temperature as °C + 40. The official app sends 0 °C until it has the weather, which Twistgrip never has.
        case .scooter, .zest: out[4] = 40
        }
        out[19] = 0xFF
        return out
    }

    /// The keep-alive for `date` in the phone's own time zone.
    public static func phoneStatus(at date: Date, layout: ModelProfile.StatusLayout = .callStateAt15) -> [UInt8] {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = .current
        let c = cal.dateComponents([.hour, .minute, .second, .day, .month, .year], from: date)
        return phoneStatus(hour24: c.hour ?? 0, minute: c.minute ?? 0, second: c.second ?? 0,
                           day: c.day ?? 1, month: c.month ?? 1, year: c.year ?? 2000, layout: layout)
    }

    @inline(__always) static func u8(_ f: [UInt8], _ i: Int) -> Int { Int(f[i]) }
    @inline(__always) static func u16(_ f: [UInt8], _ i: Int) -> Int { Int(f[i]) << 8 | Int(f[i + 1]) }
    @inline(__always) static func u24(_ f: [UInt8], _ i: Int) -> Int { Int(f[i]) << 16 | Int(f[i + 1]) << 8 | Int(f[i + 2]) }
}

/// 5B 4A byte 15.
public enum CallStatus {
    public static let idle: UInt8 = 0
    public static let inCall: UInt8 = 1
    public static let rejected: UInt8 = 2
    public static let ended: UInt8 = 0xFF
}
