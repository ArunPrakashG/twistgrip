import Foundation

/// One frame at an offset from the start of a recording.
public struct TimedFrame: Sendable {
    public let at: TimeInterval
    public let bytes: [UInt8]
    public init(at: TimeInterval, bytes: [UInt8]) { self.at = at; self.bytes = bytes }
}

/// A synthetic ride for demo mode, previews and tests. Mirrors `DemoRide.kt` frame for frame.
/// Every identifier here is invented: the VIN and MAC don't belong to any real bike.
public enum DemoRide {
    public static let vin = "DEMO310RTR0000001"
    public static let clusterMAC = "02:00:00:31:00:01"   // locally administered address
    private static let frontSensor: [UInt8] = [0x02, 0, 0, 0x31, 0, 0x0F]
    private static let rearSensor: [UInt8] = [0x02, 0, 0, 0x31, 0, 0x0E]

    private static let tickMs = 100
    private static let startOdoDeciKm = 123_450
    private static let accelPerTick = 2.1
    private static let brakePerTick = 3.0
    private static let gearTopKmh = [0, 25, 45, 70, 95, 120, 160]

    /// Frames for a ride of `minutes`, at the cluster's ~10 Hz live rate.
    public static func frames(minutes: Int = 6) -> [TimedFrame] {
        var out: [TimedFrame] = []
        out.reserveCapacity(minutes * 600 * 2)
        func emit(_ ms: Int, _ f: [UInt8]) { out.append(TimedFrame(at: Double(ms) / 1000, bytes: f)) }

        emit(0, FrameBuilder.vin(vin))
        emit(0, FrameBuilder.clusterMAC(clusterMAC))

        let total = minutes * 60_000
        var distM = 0.0
        var top = 0
        var temp = 38
        var prev = 0
        var v = 0.0
        for t in stride(from: 0, through: total, by: tickMs) {
            let s = Double(t) / 1000
            // Idle, pull away, cruise with a few surges, stop at a light, ride on, park.
            let target: Double
            if s < 8 { target = 0 }
            else if t > total - 15_000 { target = 0 }
            else if (90.0...105.0).contains(s.truncatingRemainder(dividingBy: 150)) { target = 0 }
            else { target = 62 + 28 * sin(s / 23 * .pi) + 12 * sin(s / 7) }
            v = target > v ? min(target, v + accelPerTick) : max(target, v - brakePerTick)
            let speed = Int(max(0, v).rounded())
            distM += Double(speed) / 3.6 * (Double(tickMs) / 1000)
            top = max(top, speed)
            let gear: Int
            if speed == 0 { gear = 0 } else {
                let i = gearTopKmh.firstIndex { $0 >= speed } ?? -1
                gear = i < 1 ? 6 : i
            }
            let rpm = speed == 0 ? 1_450 : min(11_500, 2_200 + speed * 9_000 / max(1, gearTopKmh[gear]))
            let throttle = speed == 0 ? 0 : min(100, 18 + (rpm - 2_200) / 110)
            if t % 10_000 == 0 { temp = min(92, temp + 2) }
            let odo = startOdoDeciKm + Int(distM / 100)

            emit(t, FrameBuilder.live(speedKmh: speed, odoDeciKm: odo, fuelPct: 64 - Int(distM / 4000), topSpeedKmh: top,
                                      throttlePct: throttle, zeroTo60DeciS: 48, avgKmpl: 34, rpm: rpm))
            if t % 300 == 0 {
                // A forgotten indicator, so the cockpit alert has something to show.
                let ind = (40.0...70.0).contains(s.truncatingRemainder(dividingBy: 150)) ? Indicator.left : Indicator.off
                emit(t, FrameBuilder.status(gear: gear, engineTempC: temp, batteryV: 14,
                                            brake: speed < prev - 1, sideStandDown: s < 3, indicator: ind))
                let tripMin = Int(s / 60)
                emit(t, FrameBuilder.trip(rangeKm: 210 - Int(distM / 1000), tripDeciKm: Int(distM / 100),
                                          tripHours: tripMin / 60, tripMinutes: tripMin % 60, tripKmpl: 34))
            }
            if t % 5_000 == 0 {
                emit(t, FrameBuilder.tpms(sensorID: frontSensor, rear: false, psi: 30, tempC: 29, battDeciV: 30))
                emit(t, FrameBuilder.tpms(sensorID: rearSensor, rear: true, psi: 33, tempC: 31, battDeciV: 30))
            }
            prev = speed
        }
        return out
    }
}

/// Plays `DemoRide` over and over. The odometer carries on from one lap to the next, as `DemoRide.source` does on
/// Android: a bike's never goes back. Give it every frame in order.
public struct DemoLaps: Sendable {
    /// What the laps before this one added, and the odometer as last sent.
    private var before = 0, last = 0
    private var first: Int?
    public init() {}

    /// Metres ridden since the first lap began, by the odometer.
    public var metres: Double { first.map { Double(last - $0) * 100 } ?? 0 }

    public mutating func next(_ frame: [UInt8]) -> [UInt8] {
        guard frame[1] == Frame.idLive else { return frame }
        let odo = Int(frame[3]) << 16 | Int(frame[4]) << 8 | Int(frame[5])
        if first == nil { first = odo }
        if odo + before < last { before = last - odo }
        last = odo + before
        guard before > 0 else { return frame }
        var out = frame
        FrameBuilder.odometer(&out, odoDeciKm: last)
        return out
    }
}

/// An invented loop for the demo bike's GPS: a rounded rectangle about 6 km around a city centre. Mirrors `DemoRoute.kt`.
/// It belongs to no real rider.
public enum DemoRoute {
    private static let lat0 = 12.9716
    private static let lon0 = 77.5946
    private static let rxM = 1_300.0
    private static let ryM = 900.0
    private static let steps = 720
    private static let mPerDegLat = 111_320.0
    private static let mPerDegLon = mPerDegLat * cos(lat0 * .pi / 180)

    private static let table: (xs: [Double], ys: [Double], cum: [Double]) = {
        var xs = [Double](repeating: 0, count: steps + 1)
        var ys = xs, cum = xs
        func se(_ v: Double) -> Double { (v < 0 ? -1 : v > 0 ? 1 : 0) * abs(v).squareRoot() }
        for i in 0...steps {
            let a = 2 * .pi * Double(i) / Double(steps)
            xs[i] = rxM * se(cos(a))
            ys[i] = ryM * se(sin(a))
            if i > 0 { cum[i] = cum[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]) }
        }
        return (xs, ys, cum)
    }()

    public static var lengthM: Double { table.cum[steps] }

    /// Latitude and longitude after riding `distanceM` metres from the start.
    public static func at(_ distanceM: Double) -> (lat: Double, lon: Double) {
        let (xs, ys, cum) = table
        let d = (distanceM.truncatingRemainder(dividingBy: lengthM) + lengthM).truncatingRemainder(dividingBy: lengthM)
        var lo = 0, hi = steps
        while hi - lo > 1 { let mid = (lo + hi) / 2; if cum[mid] <= d { lo = mid } else { hi = mid } }
        let f = cum[hi] > cum[lo] ? (d - cum[lo]) / (cum[hi] - cum[lo]) : 0
        let x = xs[lo] + (xs[hi] - xs[lo]) * f
        let y = ys[lo] + (ys[hi] - ys[lo]) * f
        return (lat0 + y / mPerDegLat, lon0 + x / mPerDegLon)
    }
}

/// Reads the `dec=` RX lines of the capture logs in research/captures. Mirrors `CaptureReader` on Android.
public enum CaptureReader {
    public static func parse(_ text: String) -> [TimedFrame] {
        text.split(separator: "\n").compactMap { line -> TimedFrame? in
            let parts = line.split(separator: " ", omittingEmptySubsequences: true)
            guard parts.count >= 3, parts[1] == "RX", let t = Double(parts[0]),
                  let dec = line.range(of: "dec=") else { return nil }
            let hex = line[dec.upperBound...].split(separator: " ").prefix(Frame.size)
            guard hex.count == Frame.size else { return nil }
            let bytes = hex.compactMap { UInt8($0, radix: 16) }
            guard bytes.count == Frame.size else { return nil }
            return TimedFrame(at: t, bytes: bytes)
        }
    }
}
