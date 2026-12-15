import Foundation

/// One second of a ride, as the insights read it. Unknown readings are nil.
public struct InsightSample: Sendable {
    public let speedKmh: Int?
    public let rpm: Int?
    public let gear: Int?
    public let brake: Bool?
    public init(speedKmh: Int?, rpm: Int?, gear: Int?, brake: Bool?) {
        self.speedKmh = speedKmh; self.rpm = rpm; self.gear = gear; self.brake = brake
    }
}

public struct RevBand: Sendable, Equatable {
    public let label: String
    public let seconds: Int
    public let pct: Int
}

/// What a month of rides says about how you ride. Samples are one a second, so one sample is one second.
public struct Insights: Sendable {
    public let rides: Int
    public let km: Double
    public let ridingS: Double
    /// Typical rpm at each upshift, by the gear shifted out of, rounded to 100.
    public let upshifts: [Int: Int]
    public let upshiftRpm: Int?
    public let upshiftCount: Int
    /// Of the speed shed while slowing, the share lost without the brake on.
    public let enginePct: Int?
    public let revBands: [RevBand]
    public let before10Pct: Int?
    public let earliestStart: Date?
    /// km/h per 1,000 rpm in each gear, from the bike's own speed and rpm.
    public let ratios: [Int: Double]
    /// Riding seconds by the hour the ride started.
    public let hourS: [Double]
    /// Share of moving time at 90 km/h or more.
    public let fastPct: Int?
}

/// Android's `insights/InsightMath.kt`: the parts that rest on speed, rpm, gear and brake alone. Economy bands,
/// braking levels, roll-off and the rider score wait for their own ports.
public enum InsightMath {
    static let bands: [(String, Range<Int>)] = [
        ("Idle, under 2,000 rpm", 0..<2_000),
        ("2,000 – 4,000 rpm", 2_000..<4_000),
        ("4,000 – 6,000 rpm", 4_000..<6_000),
        ("6,000 – 8,000 rpm", 6_000..<8_000),
        ("Over 8,000 rpm", 8_000..<Int.max),
    ]

    public static func of<ID>(_ rides: [(facts: RideFacts<ID>, samples: [InsightSample])], calendar: Calendar = .current) -> Insights {
        var shiftRpms: [Int: [Int]] = [:]
        var brakeLoss = 0, engineLoss = 0
        var bandS = [Int](repeating: 0, count: bands.count)
        var perGear: [Int: [Double]] = [:]
        var movingS = 0, fastS = 0

        for (_, list) in rides {
            for s in list {
                if let v = s.speedKmh, v > 0 { movingS += 1; if v >= 90 { fastS += 1 } }
                if let g = s.gear, (1...8).contains(g), let v = s.speedKmh, v > 5, let r = s.rpm, r > 1_500 {
                    perGear[g, default: []].append(Double(v) * 1000 / Double(r))
                }
                if let rpm = s.rpm, let i = bands.firstIndex(where: { $0.1.contains(rpm) }) { bandS[i] += 1 }
            }
            for i in list.indices.dropFirst() {
                let a = list[i - 1], b = list[i]
                if let ga = a.gear, let gb = b.gear, (1...8).contains(ga), gb == ga + 1, let rpm = a.rpm, rpm > 0 {
                    shiftRpms[ga, default: []].append(rpm)
                }
                if let sa = a.speedKmh, let sb = b.speedKmh, sb < sa {
                    if b.brake == true || a.brake == true { brakeLoss += sa - sb } else { engineLoss += sa - sb }
                }
            }
        }
        let all = shiftRpms.values.flatMap { $0 }
        let totalBand = bandS.reduce(0, +)

        var hourS = [Double](repeating: 0, count: 24)
        var before10 = 0.0
        var earliest: Date?
        var earliestMin = Int.max
        for (r, _) in rides {
            let c = calendar.dateComponents([.hour, .minute], from: r.start)
            let h = c.hour ?? 0
            hourS[h] += r.seconds
            if h < 10 { before10 += r.seconds }
            let m = h * 60 + (c.minute ?? 0)
            if m < earliestMin { earliestMin = m; earliest = r.start }
        }
        let riding = rides.reduce(0) { $0 + $1.facts.seconds }
        let lost = brakeLoss + engineLoss

        return Insights(
            rides: rides.count,
            km: rides.reduce(0) { $0 + $1.facts.km },
            ridingS: riding,
            upshifts: shiftRpms.mapValues(median),
            upshiftRpm: all.isEmpty ? nil : median(all),
            upshiftCount: all.count,
            enginePct: lost > 0 ? Int((Double(engineLoss) * 100 / Double(lost)).rounded()) : nil,
            revBands: totalBand == 0 ? [] : bands.enumerated().map { i, b in
                RevBand(label: b.0, seconds: bandS[i], pct: Int((Double(bandS[i]) * 100 / Double(totalBand)).rounded()))
            },
            before10Pct: riding > 0 ? Int((before10 * 100 / riding).rounded()) : nil,
            earliestStart: earliest,
            ratios: perGear.filter { $0.value.count >= 5 }.mapValues { xs in xs.sorted()[xs.count / 2] },
            hourS: hourS,
            fastPct: movingS > 0 ? Int((Double(fastS) * 100 / Double(movingS)).rounded()) : nil
        )
    }

    /// The median, rounded to the nearest 100 rpm.
    static func median(_ xs: [Int]) -> Int {
        let s = xs.sorted()
        let m = s.count % 2 == 1 ? s[s.count / 2] : (s[s.count / 2 - 1] + s[s.count / 2]) / 2
        return Int((Double(m) / 100).rounded()) * 100
    }
}
