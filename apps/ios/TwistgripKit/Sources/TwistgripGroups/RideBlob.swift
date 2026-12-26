import Foundation

/// A ride's samples as one compact blob, as a group ride is uploaded. The format is `services/api/spec/ride-blob.md`;
/// Android's `RideBlob.kt` writes the same.
public enum RideBlob {
    /// One second of a ride. Nil is a reading the bike or the phone didn't give.
    public struct Sample: Equatable, Sendable {
        public var tMs: Int64
        public var speedKmh, rpm, throttlePct, gear: Int?
        public var brake: Bool?
        public var fuelPct: Int?
        public var odoKm, lat, lon, altM: Double?
        public var batteryV, engineTempRaw: Int?

        public init(tMs: Int64, speedKmh: Int?, rpm: Int?, throttlePct: Int?, gear: Int?, brake: Bool?, fuelPct: Int?, odoKm: Double?,
                    lat: Double?, lon: Double?, altM: Double?, batteryV: Int? = nil, engineTempRaw: Int? = nil) {
            self.tMs = tMs; self.speedKmh = speedKmh; self.rpm = rpm; self.throttlePct = throttlePct; self.gear = gear; self.brake = brake
            self.fuelPct = fuelPct; self.odoKm = odoKm; self.lat = lat; self.lon = lon; self.altM = altM
            self.batteryV = batteryV; self.engineTempRaw = engineTempRaw
        }
    }

    private static let magic = Data("TGS1".utf8)

    /// The columns, in the order the format fixes.
    private static let columns: [@Sendable (Sample) -> Int64?] = [
        { $0.tMs }, { $0.speedKmh.map(Int64.init) }, { $0.rpm.map(Int64.init) }, { $0.throttlePct.map(Int64.init) }, { $0.gear.map(Int64.init) },
        { $0.brake.map { $0 ? 1 : 0 } }, { $0.fuelPct.map(Int64.init) }, { scaled($0.odoKm, 1e3) }, { scaled($0.lat, 1e7) }, { scaled($0.lon, 1e7) },
        { scaled($0.altM, 10) }, { $0.batteryV.map(Int64.init) }, { $0.engineTempRaw.map(Int64.init) },
    ]
    private static func scaled(_ v: Double?, _ by: Double) -> Int64? { v.map { Int64(($0 * by).rounded()) } }

    public static func encode(_ samples: [Sample]) throws -> Data {
        var b = Data(capacity: samples.count * 8)
        func varint(_ value: UInt64) {
            var v = value
            while v >= 0x80 { b.append(UInt8(truncatingIfNeeded: v) | 0x80); v >>= 7 }
            b.append(UInt8(v))
        }
        varint(UInt64(samples.count))
        for column in columns {
            var last: Int64 = 0
            for s in samples {
                guard let v = column(s) else { varint(0); continue }
                let d = v - last
                last = v
                varint(UInt64(bitPattern: (d << 1) ^ (d >> 63)) + 1)
            }
        }
        // Apple's "zlib" is a raw DEFLATE stream with no wrapper, which is what the format asks for.
        return magic + (try (b as NSData).compressed(using: .zlib) as Data)
    }

    /// Nil when it isn't a ride blob. The app only writes them; reading is for checking against the shared test vector.
    public static func decode(_ blob: Data) -> [Sample]? {
        guard blob.starts(with: magic), let body = try? (blob.dropFirst(magic.count) as NSData).decompressed(using: .zlib) as Data else { return nil }
        var it = body.makeIterator()
        func varint() -> UInt64? {
            var out: UInt64 = 0, shift: UInt64 = 0
            while let x = it.next() {
                out |= UInt64(x & 0x7f) << shift
                if x & 0x80 == 0 { return out }
                shift += 7
            }
            return nil
        }
        guard let n = varint().map(Int.init) else { return nil }
        var cols: [[Int64?]] = []
        for _ in columns {
            var last: Int64 = 0
            var xs: [Int64?] = []
            for _ in 0..<n {
                guard let v = varint() else { return nil }
                if v == 0 { xs.append(nil); continue }
                let z = v - 1
                last += Int64(bitPattern: z >> 1) ^ -Int64(bitPattern: z & 1)
                xs.append(last)
            }
            cols.append(xs)
        }
        return (0..<n).map { i in
            func int(_ c: Int) -> Int? { cols[c][i].map(Int.init) }
            func real(_ c: Int, _ by: Double) -> Double? { cols[c][i].map { Double($0) / by } }
            return Sample(tMs: cols[0][i] ?? 0, speedKmh: int(1), rpm: int(2), throttlePct: int(3), gear: int(4), brake: int(5).map { $0 != 0 }, fuelPct: int(6),
                          odoKm: real(7, 1e3), lat: real(8, 1e7), lon: real(9, 1e7), altM: real(10, 10), batteryV: int(11), engineTempRaw: int(12))
        }
    }
}
