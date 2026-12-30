#if DEBUG
import Foundation
import SwiftData
import TwistgripRides

/// Half a year of calm, invented riding, so a preview can show Insights with every figure and chart filled:
/// `-uiPreview -previewMonths`. With `-previewBikes` last month was ridden on the second bike. The same every time but for its dates. The places are made up, like the demo loop's.
enum DemoMonths {
    private struct Dice {
        var seed: UInt64
        mutating func roll(_ range: ClosedRange<Double>) -> Double {
            seed = seed &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return range.lowerBound + (range.upperBound - range.lowerBound) * Double(seed >> 33) / Double(UInt64(1) << 31)
        }
    }

    /// Speed in each gear at 1,000 rpm.
    private static let ratios = [7.4, 11.2, 14.6, 17.6, 20.4, 22.8]

    static func seed(into context: ModelContext, other: String? = nil, now: Date = .now) {
        let cal = Calendar.current
        var dice = Dice(seed: 310)
        for back in 0..<6 {
            guard let month = cal.dateInterval(of: .month, for: cal.date(byAdding: .month, value: -back, to: now)!)?.start else { continue }
            for i in 0..<(back == 0 ? 11 : 5) {
                let day = back == 0 ? 1 + i * 5 / 2 : 3 + i * 6, hour = [7, 18, 8, 19, 6, 17][i % 6]
                guard let date = cal.date(byAdding: .day, value: day - 1, to: month),
                      let start = cal.date(bySettingHour: hour, minute: 5 + i * 4, second: 0, of: date), start < now.addingTimeInterval(-3_600) else { continue }
                // Two in three go the usual way; the others, and more of them lately, go somewhere new.
                let heading = i % 3 == 0 ? Double(back * 11 + i) * 0.7 : Double(i % 3)
                record(start, minutes: i % 4 == 3 ? 7 : dice.roll(18...32), heading: heading, dice: &dice, bike: back == 1 ? other : nil, into: context)
            }
        }
        try? context.save()
    }

    private static func record(_ start: Date, minutes: Double, heading: Double, dice: inout Dice, bike: String?, into context: ModelContext) {
        var v = 0.0, gear = 1, metres = 0.0, used = 0.0, warmth = 58.0, wait = 0.0, target = 52.0, hold = 40.0, slowing = false, rolled = 0.0
        let fuel = 78.0 - dice.roll(0...30), hills = dice.roll(25...70)
        let ride = Ride(start: start, demo: false, startOdoDeciKm: 122_000, startFuelPct: Int(fuel))
        ride.bikeKey = bike
        var shifts: [RideCounts.Shift] = [], samples: [RideSample] = [], top = 0
        context.insert(ride)
        for t in 0..<Int(minutes * 60) {
            var throttle = 0.0, braked = false
            if wait > 0 {
                wait -= 1
                if wait <= 0 { target = dice.roll(38...74); hold = dice.roll(25...110) }
            } else if slowing {
                rolled += 1
                braked = rolled > 5 || v < 22
                v = max(0, v - (braked ? dice.roll(5...9) : 3.2))
                while gear > 1, v / ratios[gear - 1] < 2.4 { gear -= 1 }
                if v < 1 { v = 0; gear = 1; slowing = false; wait = dice.roll(4...34) }
            } else {
                let pull = max(1.6, 8.5 - v * 0.09)
                throttle = v < target - 2 ? dice.roll(26...38) : dice.roll(11...17)
                v = v < target - 2 ? v + pull : v + dice.roll(-1.2...1.2)
                let rpm = v / ratios[gear - 1] * 1_000
                if gear < 6, rpm > dice.roll(4_300...5_900) {
                    shifts.append(.init(gear: gear, kmh: Int(v), rpm: Int(rpm), open: shifts.count % 7 < 3))
                    gear += 1
                }
                if v >= target - 2 { hold -= 1 }
                if hold <= 0 { slowing = true; rolled = 0 }
            }
            metres += v / 3.6
            used += v > 0 ? v / 3_600 / (36 - abs(v - 57) * 0.38) : 0.000_16
            warmth += (124 - warmth) / 190
            top = max(top, Int(v))
            // A road that wanders to both sides of its heading.
            let side = 320 * sin(metres / 900) + 90 * sin(metres / 260)
            let north = metres * cos(heading) - side * sin(heading), east = metres * sin(heading) + side * cos(heading)
            let s = RideSample(t: Double(t), speedKmh: Int(v.rounded()), rpm: v == 0 ? 1_480 : max(1_500, Int(v / ratios[gear - 1] * 1_000)), gear: v == 0 ? 0 : gear,
                               throttlePct: Int(throttle), lat: 12.9716 + north / 111_320, lon: 77.5946 + east / 108_480)
            s.brake = braked
            s.fuelPct = Int(fuel - used / (Tank.litres / 100))
            s.odoKm = 12_200 + metres / 1_000
            s.altM = 900 + hills * (1 - cos(metres / 2_100)) + 6 * sin(metres / 400)
            s.engineTempRaw = Int(warmth)
            samples.append(s)
        }
        // A third of the longer ones stop for a while on the way: tea, fuel, a view.
        let pause = Double(Int(minutes * 7) % 5 + 1) * 340, stops = minutes > 15 && Int(minutes * 10) % 3 == 0
        if stops, let at = samples.indices.dropFirst(samples.count * 2 / 5).first(where: { samples[$0].speedKmh == 0 }) {
            let first = samples[at].odoKm! - 12_200, before = samples[at].t
            for s in samples[(at + 1)...] { s.t += pause }
            let up = Int(Double(shifts.count) * before / (minutes * 60))
            ride.legs = [RideLeg(fromS: 0, toS: before, km: first, topKmh: top, upshifts: up),
                         RideLeg(fromS: before + pause, toS: minutes * 60 + pause, km: metres / 1_000 - first, topKmh: top, upshifts: shifts.count - up)]
        }
        ride.samples = samples // in one go: one at a time gets slower with every sample
        ride.end = start.addingTimeInterval(minutes * 60 + (ride.legs.isEmpty ? 0 : pause))
        ride.distanceKm = metres / 1_000
        ride.topSpeedKmh = top
        ride.endFuelPct = Int(fuel - used / (Tank.litres / 100))
        ride.shifts = shifts
        ride.upshifts = shifts.count
    }
}
#endif
