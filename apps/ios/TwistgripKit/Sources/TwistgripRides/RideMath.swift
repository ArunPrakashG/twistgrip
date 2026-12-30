import Foundation

/// The gauge at one second of a ride. Unknown readings are nil.
public struct FuelReading: Sendable {
    /// Seconds from the ride's start.
    public let t: Double
    public let speedKmh: Int?
    public let fuelPct: Int?
    public init(t: Double, speedKmh: Int?, fuelPct: Int?) {
        self.t = t; self.speedKmh = speedKmh; self.fuelPct = fuelPct
    }
}

/// Android's `RideMath` (`core/data`): the parts the iPhone app needs so far.
public enum RideMath {
    /// Samples are a second apart, so a hole this long is a stop: nothing is measured across it.
    public static let stopGapS = 60.0

    /// The longest one reading is taken to hold. In a longer silence nobody knows what the bike did.
    static let readingHoldsS = 3.0

    /// How long the reading at `a` held: until the next one, `b`, or nothing across a gap.
    static func heldS(_ a: Double, _ b: Double) -> Double { b > a && b - a <= readingHoldsS ? b - a : 0 }

    /// How long the bike has to stand still with the key on before it can have been filled up there.
    private static let pumpStopS = 30.0
    /// Moving readings compared on each side of a standstill, and the fewest that say anything.
    private static let pumpReadings = 20
    private static let pumpMinReadings = 5
    /// The level has to settle this much higher after a standstill to be fuel going in, not the sender wobbling.
    private static let pumpMinPts = 3

    /// The gauge's drop over a ride, in points, from readings taken while moving: on the side stand it shows several
    /// more than upright. The ride is cut where fuel may have gone in, and each stretch counts alone, so a fill-up on
    /// the way hides nothing. Nil when no moving reading has a level.
    public static func fuelUsedPct(_ readings: [FuelReading]) -> Int? {
        let drops = fuelStretches(readings).compactMap { stretch -> Int? in
            let levels = stretch.filter { ($0.speedKmh ?? 0) > 0 }.compactMap(\.fuelPct)
            guard let first = levels.first, let last = levels.last else { return nil }
            return max(0, first - last)
        }
        return drops.isEmpty ? nil : drops.reduce(0, +)
    }

    /// Cut at every stop, and at a standstill with the key on that the gauge came out of higher.
    static func fuelStretches(_ readings: [FuelReading]) -> [[FuelReading]] {
        segments(readings, at: \.t).flatMap { stretch -> [[FuelReading]] in
            let moving = stretch.indices.filter { (stretch[$0].speedKmh ?? 0) > 0 && stretch[$0].fuelPct != nil }
            func level(_ at: ArraySlice<Int>) -> Int { at.map { stretch[$0].fuelPct! }.sorted()[at.count / 2] }
            var out: [[FuelReading]] = []
            var from = 0, start = 0
            for k in moving.indices.dropFirst() {
                let a = moving[k - 1], b = moving[k]
                guard stretch[b].t - stretch[a].t >= pumpStopS else { continue }
                // Standing the whole time, and not just moving with no gauge reading.
                guard !stretch[(a + 1)..<b].contains(where: { ($0.speedKmh ?? 0) > 0 }) else { continue }
                let before = moving[max(start, k - pumpReadings)..<k]
                let after = moving[k..<min(moving.count, k + pumpReadings)]
                guard before.count >= pumpMinReadings, after.count >= pumpMinReadings, level(after) - level(before) >= pumpMinPts else { continue }
                out.append(Array(stretch[from..<b]))
                from = b
                start = k
            }
            out.append(Array(stretch[from...]))
            return out
        }
    }

    /// Cut at every hole of `stopGapS` or more.
    static func segments<R>(_ readings: [R], at t: (R) -> Double) -> [[R]] {
        var out: [[R]] = []
        var from = 0
        for i in readings.indices.dropFirst() where t(readings[i]) - t(readings[i - 1]) > stopGapS {
            out.append(Array(readings[from..<i]))
            from = i
        }
        if from < readings.count { out.append(Array(readings[from...])) }
        return out
    }
}
