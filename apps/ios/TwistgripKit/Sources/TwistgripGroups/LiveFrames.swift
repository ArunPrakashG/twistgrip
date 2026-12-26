import Foundation

/// What a rider can tell the group with one tap.
public enum SignalKind: UInt8, CaseIterable, Sendable {
    case fuel = 1, stop = 2, wait = 3, help = 4

    /// Follows the rider's name: "Meera needs fuel".
    public var says: String {
        switch self {
        case .fuel: return "needs fuel"
        case .stop: return "wants a break"
        case .wait: return "says wait"
        case .help: return "needs help"
        }
    }
}

/// The live room's wire format; see `services/api/spec/live.md`. Every frame is binary and big-endian, and its first
/// byte is the kind. Mirrors Android's `Frames.kt`.
public enum LiveFrames {
    /// The most points the server takes in one trail frame.
    public static let maxTrailBatch = 64

    public enum Status: UInt8, Sendable { case moving = 0, stopped = 1, engineOff = 2, noSignal = 3 }

    /// A position on the rider's trail, numbered in the order of the road.
    public struct Point: Equatable, Sendable {
        public let seq: UInt32
        public let lat, lon: Double
        public init(seq: UInt32, lat: Double, lon: Double) { self.seq = seq; self.lat = lat; self.lon = lon }
    }

    public struct Member: Equatable, Sendable {
        public let short: UInt8
        /// Lower case, as the API writes ids.
        public let user: String
        public let name: String
        public let lead, sweep: Bool
    }

    /// One rider in a room frame. `ageS` is nil before their first word, `gapM` when there's nothing to measure yet.
    public struct Place: Equatable, Sendable {
        public let short: UInt8
        public let speedKmh: Int
        public let status: Status
        public let fuelLow, otherRoad: Bool
        public let ageS: Int?
        public let gapM: Int?
    }

    /// A rider's standing signal. `gotBy` and `outOf` count phones, and are only sent about the viewer's own.
    public struct Signal: Equatable, Sendable {
        public let short: UInt8
        public let kind: SignalKind
        public let id: UInt32
        public let ageS, gotBy, outOf: Int
    }

    public enum Message: Equatable, Sendable {
        case welcome(acked: UInt32, you: UInt8)
        case ack(UInt32)
        case roster([Member])
        case room([Place])
        case ended
        case signals(upto: UInt32, [Signal])
    }

    // MARK: Phone to server

    public static func state(speedKmh: Int, status: Status, fuelLow: Bool, fix: (lat: Double, lon: Double)?) -> Data {
        var d = Data([0x02, UInt8(clamping: speedKmh), status.rawValue, (fuelLow ? 1 : 0) | (fix == nil ? 0 : 0x80)])
        if let fix { d.append(e7(fix.lat)); d.append(e7(fix.lon)) }
        return d
    }

    public static func trail(_ points: [Point]) -> Data {
        var d = Data([0x03, UInt8(points.count)])
        for p in points { d.append(be(p.seq)); d.append(e7(p.lat)); d.append(e7(p.lon)) }
        return d
    }

    /// What the rider tells the group. A nil kind takes the signal with this id back.
    public static func signal(_ kind: SignalKind?, id: UInt32, ageS: Int) -> Data {
        Data([0x04, kind?.rawValue ?? 0]) + be(id) + be(UInt16(clamping: ageS))
    }

    /// This phone has the signals up to this number.
    public static func got(upto: UInt32) -> Data { Data([0x05]) + be(upto) }

    // MARK: Server to phone

    /// Nil for a kind from a newer server, or a frame cut short.
    public static func read(_ data: Data) -> Message? {
        var r = Reader(data)
        guard let kind = r.u8() else { return nil }
        switch kind {
        case 0x10:
            guard let acked = r.u32(), let you = r.u8() else { return nil }
            return .welcome(acked: acked, you: you)
        case 0x11: return r.u32().map(Message.ack)
        case 0x12: return r.list { r in
                guard let short = r.u8(), let role = r.u8(), let id = r.bytes(16), let n = r.u8(), let name = r.bytes(Int(n)) else { return nil }
                return Member(short: short, user: uuid(id), name: String(decoding: name, as: UTF8.self), lead: role & 1 != 0, sweep: role & 2 != 0)
            }.map(Message.roster)
        case 0x13: return r.list { r in
                guard let short = r.u8(), let speed = r.u8(), let status = r.u8(), let flags = r.u8(), let age = r.u16(), let gap = r.u32() else { return nil }
                let gapM = Int32(bitPattern: gap)
                return Place(short: short, speedKmh: Int(speed), status: Status(rawValue: status) ?? .noSignal, fuelLow: flags & 1 != 0,
                             otherRoad: flags & 2 != 0, ageS: age == .max ? nil : Int(age), gapM: gapM == .max ? nil : Int(gapM))
            }.map(Message.room)
        case 0x14: return .ended
        case 0x15:
            guard let upto = r.u32() else { return nil }
            let list: [Signal?]? = r.list { r in
                guard let short = r.u8(), let kind = r.u8(), let id = r.u32(), let age = r.u16(), let got = r.u8(), let of = r.u8() else { return nil }
                // A kind from a newer server is one this version has no words for.
                return .some(SignalKind(rawValue: kind).map { Signal(short: short, kind: $0, id: id, ageS: Int(age), gotBy: Int(got), outOf: Int(of)) })
            }
            return list.map { .signals(upto: upto, $0.compactMap { $0 }) }
        default: return nil
        }
    }

    // MARK: Bytes

    private static func be<T: FixedWidthInteger>(_ v: T) -> Data { withUnsafeBytes(of: v.bigEndian) { Data($0) } }
    private static func e7(_ deg: Double) -> Data { be(Int32(clamping: Int64((deg * 1e7).rounded()))) }

    private static func uuid(_ b: Data) -> String {
        let h = b.map { String(format: "%02x", $0) }.joined()
        var out = ""
        for (i, c) in h.enumerated() { if [8, 12, 16, 20].contains(i) { out.append("-") }; out.append(c) }
        return out
    }

    private struct Reader {
        private var rest: Data
        init(_ d: Data) { rest = d }

        mutating func bytes(_ n: Int) -> Data? {
            guard rest.count >= n else { return nil }
            defer { rest = rest.dropFirst(n) }
            return rest.prefix(n)
        }
        private mutating func int<T: FixedWidthInteger>(_: T.Type) -> T? { bytes(T.bitWidth / 8)?.reduce(0) { $0 << 8 | T($1) } }
        mutating func u8() -> UInt8? { bytes(1)?.first }
        mutating func u16() -> UInt16? { int(UInt16.self) }
        mutating func u32() -> UInt32? { int(UInt32.self) }

        mutating func list<T>(_ one: (inout Reader) -> T?) -> [T]? {
            guard let n = u8() else { return nil }
            var out: [T] = []
            for _ in 0..<n { guard let x = one(&self) else { return nil }; out.append(x) }
            return out
        }
    }
}
