import Foundation

/// One second of a ride, as the insights read it. Unknown readings are nil.
public struct InsightSample: Sendable {
    /// Seconds from the ride's start.
    public let t: Double
    public let speedKmh: Int?
    public let rpm: Int?
    public let gear: Int?
    public let throttlePct: Int?
    public let brake: Bool?
    public let fuelPct: Int?
    public let odoKm: Double?
    public let lat: Double?
    public let lon: Double?
    public let altM: Double?
    /// The engine temperature byte as the bike sent it, before any offset.
    public let engineTempRaw: Int?
    public init(t: Double, speedKmh: Int?, rpm: Int?, gear: Int?, throttlePct: Int?, brake: Bool?, fuelPct: Int? = nil, odoKm: Double? = nil,
                lat: Double? = nil, lon: Double? = nil, altM: Double? = nil, engineTempRaw: Int? = nil) {
        self.t = t; self.speedKmh = speedKmh; self.rpm = rpm; self.gear = gear; self.throttlePct = throttlePct; self.brake = brake
        self.fuelPct = fuelPct; self.odoKm = odoKm
        self.lat = lat; self.lon = lon; self.altM = altM; self.engineTempRaw = engineTempRaw
    }
}

public struct RevBand: Sendable, Equatable {
    public let label: String
    public let seconds: Int
    public let pct: Int
}

/// Economy over riding between `fromKmh` and 10 km/h more, with the distance and stretches it rests on.
public struct EconBand: Sendable, Equatable {
    public let fromKmh: Int
    public let km: Double
    public let kmPerLitre: Double
    public let stretches: Int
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
    /// The speed and revs of each upshift the bike's frames showed.
    public let shiftPoints: [RideCounts.Shift]
    /// Percent of `clutchlessOf` upshifts made with the throttle held open, an estimate; nil until there are enough.
    public let clutchlessPct: Int?
    /// The upshifts whose throttle was looked at.
    public let clutchlessOf: Int
    /// Seconds off the bike in each stop a ride was joined across, oldest first.
    public let breaks: [Double]
    /// Of the speed shed, the share lost on the engine: throttle shut, in gear, no brake.
    public let enginePct: Int?
    /// And the share lost with the brake on. What is left went to wind, hills and coasting.
    public let brakePct: Int?
    /// All the speed shed, in km/h: what the two shares are of.
    public let speedLostKmh: Int
    /// Times the brake went on. A tap within the second of another isn't told apart from it.
    public let presses: Int
    public let pressesPer10Km: Double?
    public let revBands: [RevBand]
    public let before10Pct: Int?
    public let earliestStart: Date?
    /// km/h per 1,000 rpm in each gear, from the bike's own speed and rpm.
    public let ratios: [Int: Double]
    /// Riding seconds by hour of the day, each ride split at the hours it crosses.
    public let hourS: [Double]
    /// Share of moving time at 90 km/h or more.
    public let fastPct: Int?
    /// Every firm, hard or panic stop.
    public let hardStops: [HardBrake]
    /// Every stop to a standstill from 30 km/h or more with the brake on.
    public let stops: [Stop]
    /// Seconds from closing the throttle to pressing the brake, on average.
    public let rollOffS: Double?
    /// Economy by cruising speed, from stretches where the gauge stepped down, slowest first.
    public let econBands: [EconBand]
    /// The band that returns the most; nil until there is enough riding, or when they are `level`.
    public let sweet: EconBand?
    /// Enough riding at several speeds, and they all come out much the same: none of them is the cheapest.
    public let level: Bool
    /// How the month was ridden; nil without samples.
    public let rider: RiderMetrics?
}

/// Android's `insights/InsightMath.kt`.
public enum InsightMath {
    /// At or under this the throttle is shut.
    static let throttleClosedPct = 8
    /// Below this the clutch is in or the engine is idling, so it isn't what slows the bike.
    static let engineBrakingRpm = 1_800
    /// Fewer upshifts than this say nothing about the clutch.
    static let clutchlessMin = 10

    static let bands: [(String, Range<Int>)] = [
        ("Idle, under 2,000 rpm", 0..<2_000),
        ("2,000 – 4,000 rpm", 2_000..<4_000),
        ("4,000 – 6,000 rpm", 4_000..<6_000),
        ("6,000 – 8,000 rpm", 6_000..<8_000),
        ("Over 8,000 rpm", 8_000..<Int.max),
    ]

    public static func of<ID>(_ rides: [(facts: RideFacts<ID>, samples: [InsightSample])],
                              litresPerPoint: Double = 0.11, calendar: Calendar = .current) -> Insights {
        var shiftRpms: [Int: [Int]] = [:]
        var brakeLoss = 0, engineLoss = 0, otherLoss = 0
        var bandS = [Int](repeating: 0, count: bands.count)
        var perGear: [Int: [Double]] = [:]
        var movingS = 0, fastS = 0

        for (facts, list) in rides {
            for s in facts.shifts ?? [] where s.rpm > 0 { shiftRpms[s.gear, default: []].append(s.rpm) }
            for s in list {
                if let v = s.speedKmh, v > 0 { movingS += 1; if v >= 90 { fastS += 1 } }
                if let g = s.gear, (1...8).contains(g), let v = s.speedKmh, v > 5, let r = s.rpm, r > 1_500 {
                    perGear[g, default: []].append(Double(v) * 1000 / Double(r))
                }
                if let rpm = s.rpm, let i = bands.firstIndex(where: { $0.1.contains(rpm) }) { bandS[i] += 1 }
            }
            for i in list.indices.dropFirst() {
                let a = list[i - 1], b = list[i]
                // Speed before a stop against speed after it is not slowing down.
                guard b.t - a.t <= RideMath.stopGapS else { continue }
                // Without the ride's own count: the rpm of the second before the gear went up, which can be early.
                if facts.shifts == nil, let ga = a.gear, let gb = b.gear, (1...8).contains(ga), gb == ga + 1, let rpm = a.rpm, rpm > 0 {
                    shiftRpms[ga, default: []].append(rpm)
                }
                if let sa = a.speedKmh, let sb = b.speedKmh, sb < sa {
                    if b.brake == true || a.brake == true {
                        brakeLoss += sa - sb
                    } else if (b.throttlePct ?? 100) <= throttleClosedPct, (b.gear ?? 0) >= 1, (b.rpm ?? 0) >= engineBrakingRpm {
                        engineLoss += sa - sb
                    } else {
                        otherLoss += sa - sb
                    }
                }
            }
        }
        let all = shiftRpms.values.flatMap { $0 }

        let parts = rides.flatMap { Self.parts($0.samples, km: $0.facts.km) }
        let econ = economy(parts.map(\.list), litresPerPoint: litresPerPoint)
        let known = econ.filter { $0.km >= sweetMinKm && $0.stretches >= sweetMinStretches }.sorted { $0.kmPerLitre < $1.kmPerLitre }
        let level = known.count > 1 && known[known.count - 1].kmPerLitre < known[0].kmPerLitre * levelWithin
        let sweet = level ? nil : known.last
        let sweetKmh = sweet.map { $0.fromKmh + 5 } ?? Eco.defaultSweetKmh
        let rollOffs = parts.flatMap { Self.rollOffs($0.list) }
        let totalBand = bandS.reduce(0, +)

        var hourS = [Double](repeating: 0, count: 24)
        var earliest: Date?
        var earliestMin = Int.max
        for (r, _) in rides {
            let c = calendar.dateComponents([.hour, .minute], from: r.start)
            for part in r.rode.isEmpty ? [DateInterval(start: r.start, duration: max(0, r.seconds))] : r.rode {
                addByHour(from: part.start, to: part.end, into: &hourS, calendar: calendar)
            }
            let m = (c.hour ?? 0) * 60 + (c.minute ?? 0)
            if m < earliestMin { earliestMin = m; earliest = r.start }
        }
        let riding = rides.reduce(0) { $0 + $1.facts.seconds }
        let byHour = hourS.reduce(0, +)
        let lost = brakeLoss + engineLoss + otherLoss
        let km = rides.reduce(0) { $0 + $1.facts.km }
        let presses = parts.reduce(0) { n, p in n + p.list.indices.filter { p.list[$0].brake == true && ($0 == 0 || p.list[$0 - 1].brake != true) }.count }
        let looked = rides.flatMap { ($0.facts.shifts ?? []).compactMap(\.open) }
        let braked = parts.contains { $0.list.contains { $0.brake != nil } }

        return Insights(
            rides: rides.count,
            km: km,
            ridingS: riding,
            upshifts: shiftRpms.mapValues(median),
            upshiftRpm: all.isEmpty ? nil : median(all),
            upshiftCount: all.count,
            shiftPoints: rides.flatMap { ($0.facts.shifts ?? []).filter { $0.rpm > 0 } },
            clutchlessPct: looked.count >= clutchlessMin ? looked.filter { $0 }.count * 100 / looked.count : nil,
            clutchlessOf: looked.count,
            breaks: rides.flatMap { r in zip(r.facts.rode, r.facts.rode.dropFirst()).map { max(0, $1.start.timeIntervalSince($0.end)) } },
            enginePct: lost > 0 ? Int((Double(engineLoss) * 100 / Double(lost)).rounded()) : nil,
            brakePct: lost > 0 ? Int((Double(brakeLoss) * 100 / Double(lost)).rounded()) : nil,
            speedLostKmh: lost,
            presses: presses,
            pressesPer10Km: km >= 1 && braked ? Double(presses) * 10 / km : nil,
            revBands: totalBand == 0 ? [] : bands.enumerated().map { i, b in
                RevBand(label: b.0, seconds: bandS[i], pct: Int((Double(bandS[i]) * 100 / Double(totalBand)).rounded()))
            },
            before10Pct: byHour > 0 ? Int((hourS[..<10].reduce(0, +) * 100 / byHour).rounded()) : nil,
            earliestStart: earliest,
            ratios: perGear.filter { $0.value.count >= 5 }.mapValues { xs in xs.sorted()[xs.count / 2] },
            hourS: hourS,
            fastPct: movingS > 0 ? Int((Double(fastS) * 100 / Double(movingS)).rounded()) : nil,
            hardStops: parts.flatMap { Braking.detect($0.list) },
            stops: parts.flatMap { Braking.stops($0.list) },
            rollOffS: rollOffs.isEmpty ? nil : rollOffs.reduce(0, +) / Double(rollOffs.count),
            econBands: econ,
            sweet: sweet,
            level: level,
            rider: RiderMetrics.combine(parts.map { RiderMetrics.of($0.list, km: $0.km, sweetKmh: sweetKmh) })
        )
    }

    /// A ride cut at each long silence, with each piece's distance: speed before a stop against speed after it is not slowing down.
    static func parts(_ samples: [InsightSample], km: Double) -> [(list: [InsightSample], km: Double)] {
        RideMath.segments(samples, at: \.t).map { list in
            let odo = list.compactMap(\.odoKm)
            return (list, odo.isEmpty ? Double(list.count) / Double(samples.count) * km : max(0, odo[odo.count - 1] - odo[0]))
        }
    }

    /// Readings looked back over for where the throttle shut before a press.
    private static let rollOffLookBack = 10
    private static let sweetMinKm = 8.0, sweetMinStretches = 2
    /// Closer together than this the gauge can't tell which speed is the cheapest.
    private static let levelWithin = 1.03
    /// A stretch has to burn at least this much of the gauge and cover this far for its economy to mean anything.
    private static let stretchMinPoints = 2, stretchMinKm = 3.0, stretchMinMoving = 60

    /// For each brake press while moving, the seconds since the throttle shut. Straight from throttle to brake is 0;
    /// shut for the whole look back counts as the look back.
    static func rollOffs(_ list: [InsightSample]) -> [Double] {
        list.indices.dropFirst().filter { list[$0].brake == true && list[$0 - 1].brake != true && (list[$0].speedKmh ?? 0) > 15 }.map { i in
            let first = max(0, i - rollOffLookBack)
            guard let open = (first..<i).last(where: { (list[$0].throttlePct ?? 0) > throttleClosedPct }) else { return list[i].t - list[first].t }
            return open == i - 1 ? 0 : list[i].t - list[open + 1].t
        }
    }

    /// Economy by speed. The gauge steps down in whole points, so one step says little: a stretch runs from one step to
    /// a later one at least `stretchMinPoints` lower, and counts under its average moving speed. Only a reading below the
    /// lowest so far is a step, so a wobbling sender adds nothing. The first reading is somewhere inside a step, so the
    /// first stretch waits for the first step down.
    static func economy(_ rides: [[InsightSample]], litresPerPoint: Double) -> [EconBand] {
        var bands: [Int: (km: Double, points: Int, stretches: Int)] = [:]
        for ride in rides {
            var at = 0
            for stretch in RideMath.fuelStretches(ride.map { FuelReading(t: $0.t, speedKmh: $0.speedKmh, fuelPct: $0.fuelPct) }) {
                let list = Array(ride[at..<(at + stretch.count)])
                at += stretch.count
                var low: Int?, from: Int?
                for (i, s) in list.enumerated() {
                    // Parked, the sender reads the tank at a lean.
                    guard (s.speedKmh ?? 0) > 0, let f = s.fuelPct else { continue }
                    guard let l = low else { low = f; continue }
                    guard f < l else { continue }
                    low = f
                    guard let a = from else { from = i; continue }
                    let points = list[a].fuelPct! - f
                    guard points >= stretchMinPoints, let end = s.odoKm, let start = list[a].odoKm else { continue }
                    let moving = list[a...i].compactMap(\.speedKmh).filter { $0 > 0 }
                    if end - start >= stretchMinKm, moving.count >= stretchMinMoving {
                        var b = bands[moving.reduce(0, +) / moving.count / 10 * 10] ?? (0, 0, 0)
                        b = (b.km + end - start, b.points + points, b.stretches + 1)
                        bands[moving.reduce(0, +) / moving.count / 10 * 10] = b
                    }
                    from = i
                }
            }
        }
        return bands.sorted { $0.key < $1.key }.map { band, e in
            EconBand(fromKmh: band, km: e.km, kmPerLitre: e.km / (Double(e.points) * litresPerPoint), stretches: e.stretches)
        }
    }

    /// Adds the time from `from` to `to` to the hours of the day it covers.
    static func addByHour(from: Date, to: Date, into hourS: inout [Double], calendar: Calendar) {
        var at = from
        while at < to {
            guard let hour = calendar.dateInterval(of: .hour, for: at), hour.end > at else { return }
            let next = min(hour.end, to)
            hourS[calendar.component(.hour, from: at)] += next.timeIntervalSince(at)
            at = next
        }
    }

    /// The median, rounded to the nearest 100 rpm.
    static func median(_ xs: [Int]) -> Int {
        let s = xs.sorted()
        let m = s.count % 2 == 1 ? s[s.count / 2] : (s[s.count / 2 - 1] + s[s.count / 2]) / 2
        return Int((Double(m) / 100).rounded()) * 100
    }
}
