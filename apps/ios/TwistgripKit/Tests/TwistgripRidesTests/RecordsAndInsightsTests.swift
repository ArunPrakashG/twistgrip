import XCTest
@testable import TwistgripProtocol
@testable import TwistgripRides

final class RecordsAndInsightsTests: XCTestCase {
    var cal: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }()

    func at(_ day: Int, _ hour: Int, month: Int = 11) -> Date {
        cal.date(from: DateComponents(year: 2026, month: month, day: day, hour: hour))!
    }

    func ride(_ id: Int, _ start: Date, km: Double, top: Int = 80, score: Int? = nil) -> RideFacts<Int> {
        RideFacts(id: id, start: start, km: km, seconds: km * 120, topSpeedKmh: top, score: score)
    }

    func testRecordsClimbAndTiesDoNotBreakThem() {
        let rides = [ride(1, at(1, 8), km: 20, top: 90), ride(2, at(2, 8), km: 35, top: 90), ride(3, at(2, 18), km: 10, top: 112),
                     ride(4, at(5, 9), km: 35, top: 100)]
        let b = RecordBook.build(rides, now: at(6, 12), calendar: cal)
        XCTAssertEqual(b.records[.longest]?.climb.map(\.rideID), [1, 2], "35 km again is a tie, not a record")
        XCTAssertEqual(b.records[.longest]?.nextBest?.rideID, 4)
        XCTAssertEqual(b.records[.topSpeed]?.best.rideID, 3)
        XCTAssertEqual(b.records[.day]?.best.value, 45)
        XCTAssertNil(b.records[.day]?.best.rideID, "a day of two rides isn't one ride")
        XCTAssertEqual(b.records[.month]?.best.value, 100)
        XCTAssertEqual(b.records[.streak]?.best.value, 2)
        XCTAssertEqual(b.streakNow, 1, "rode yesterday")
        XCTAssertEqual(b.usualDayKm, 35)
        XCTAssertEqual(b.holders, [2, 3])
        XCTAssertEqual(RecordBook.build(rides, now: at(8, 12), calendar: cal).streakNow, 0, "lapsed")
    }

    func testMonthsAndEmpty() {
        let b = RecordBook.build([ride(1, at(30, 8), km: 50), ride(2, at(1, 8, month: 12), km: 20)], now: at(1, 20, month: 12), calendar: cal)
        XCTAssertEqual(b.thisMonthKm, 20)
        XCTAssertEqual(b.records[.month]?.best.value, 50)
        XCTAssertEqual(b.records[.streak]?.best.value, 2, "30 Nov and 1 Dec are consecutive")
        XCTAssertTrue(RecordBook.build([RideFacts<Int>](), calendar: cal).records.isEmpty)
    }

    func testTheSmoothestRideNeedsFiveKilometres() {
        let b = RecordBook.build([ride(1, at(1, 8), km: 12, score: 70), ride(2, at(2, 8), km: 4, score: 95), ride(3, at(3, 8), km: 9, score: 78), ride(4, at(4, 8), km: 30)],
                                 now: at(4, 12), calendar: cal)
        XCTAssertEqual(b.records[.smoothest]?.climb.map(\.rideID), [1, 3])
        XCTAssertTrue(b.holders.contains(3))
    }

    func testARideSetsARecordOnlyWhenItTakesItPast() {
        func set(_ rides: [RideFacts<Int>], _ id: Int) -> NewRecord<Int>? { RecordBook.setBy(id, in: rides, calendar: cal) }
        let first = ride(1, at(1, 8), km: 20, top: 90)
        XCTAssertNil(set([first], 1), "nothing to beat")
        let longer = set([first, ride(2, at(5, 8), km: 35, top: 80)], 2)
        XCTAssertEqual(longer?.kind, .longest)
        XCTAssertEqual(longer?.old.value, 20)
        XCTAssertEqual(longer?.nth, 2)
        XCTAssertNil(set([first, ride(2, at(5, 8), km: 20, top: 90)], 2), "a tie")
        // Three short rides on one day: the second takes the day past the old best, the third adds to it.
        let day = [first, ride(2, at(5, 8), km: 12), ride(3, at(5, 10), km: 12), ride(4, at(5, 12), km: 12)]
        XCTAssertEqual(set(day, 3)?.kind, .day)
        XCTAssertEqual(set(day, 3)?.value, 24)
        XCTAssertNil(set(day, 4), "already past it")
        // A later ride doesn't change what an earlier one set.
        XCTAssertEqual(set(day + [ride(5, at(9, 8), km: 300, top: 140)], 3)?.kind, .day)
    }

    /// The demo ride, decoded and sampled once a second as the recorder does.
    func testInsightsFromTheDemoRide() {
        var t = Telemetry()
        var samples: [InsightSample] = []
        var last = -1.0
        for f in DemoRide.frames(minutes: 6) {
            guard FrameDecoder.decode(f.bytes, into: &t, at: Date(timeIntervalSince1970: f.at)) else { continue }
            if f.at - last >= 1, f.bytes[1] == Frame.idLive {
                last = f.at
                samples.append(InsightSample(t: f.at, speedKmh: t.value(Field.speedKmh), rpm: t.value(Field.rpm), gear: t.gear,
                                             throttlePct: t.value(Field.throttlePct), brake: t.value(Field.brake).map { $0 != 0 }))
            }
        }
        let i = InsightMath.of([(ride(1, at(3, 7), km: 5), samples)], calendar: cal)
        XCTAssertEqual(i.revBands.map(\.seconds).reduce(0, +), samples.filter { $0.rpm != nil }.count)
        XCTAssertEqual(i.revBands.map(\.pct).reduce(0, +), 100, accuracy: 2)
        XCTAssertGreaterThan(i.upshiftCount, 0)
        XCTAssertNotNil(i.upshiftRpm)
        XCTAssertNotNil(i.enginePct)
        XCTAssertLessThanOrEqual(i.enginePct! + i.brakePct!, 100)
        XCTAssertFalse(i.ratios.isEmpty)
        // Higher gears cover more road per rev.
        let gears = i.ratios.keys.sorted()
        XCTAssertEqual(gears.map { i.ratios[$0]! }, gears.map { i.ratios[$0]! }.sorted())
        XCTAssertEqual(i.before10Pct, 100)
        XCTAssertEqual(i.hourS[7], 600)
        XCTAssertNotNil(i.rider?.overall)
        XCTAssertNotNil(i.rollOffS)
    }

    /// Every 60 seconds the bike slows three times from 60: by 20 on the brake, by 20 on the engine, by 10 with the clutch in.
    func testSlowingIsSplitThreeWays() {
        let samples = (0..<600).map { i -> InsightSample in
            let k = i % 60
            let slowing = [10, 30, 50].contains(k)
            return InsightSample(t: Double(i), speedKmh: k == 10 || k == 30 ? 40 : k == 50 ? 50 : 60, rpm: k == 50 ? 1_200 : 4_000,
                                 gear: 4, throttlePct: slowing ? 0 : 20, brake: k == 10)
        }
        let i = InsightMath.of([(ride(1, at(3, 7), km: 5), samples)], calendar: cal)
        XCTAssertEqual(i.enginePct, 40)
        XCTAssertEqual(i.brakePct, 40, "the other 20% is neither")
    }

    /// Three rides at each speed, a step of the gauge every so many seconds at 20 m a second.
    func testANearTieHasNoCheapestSpeed() {
        func rides(_ speed: Int, step: Int, from id: Int) -> [(facts: RideFacts<Int>, samples: [InsightSample])] {
            (id..<id + 3).map { n in
                var samples: [InsightSample] = []
                for i in 0..<step * 3 {
                    let odo = Double(n) * 100 + Double(i) * 0.02
                    samples.append(InsightSample(t: Double(i), speedKmh: speed, rpm: 4_000, gear: 4, throttlePct: 20, brake: false, fuelPct: 60 - i / step * 2, odoKm: odo))
                }
                return (facts: ride(n, at(n, 7), km: 10), samples: samples)
            }
        }
        let level = InsightMath.of(rides(45, step: 360, from: 1) + rides(72, step: 364, from: 4), calendar: cal)
        XCTAssertEqual(level.econBands.map(\.fromKmh), [40, 70])
        XCTAssertTrue(level.level)
        XCTAssertNil(level.sweet)

        let apart = InsightMath.of(rides(45, step: 360, from: 1) + rides(72, step: 420, from: 4), calendar: cal)
        XCTAssertFalse(apart.level)
        XCTAssertEqual(apart.sweet?.fromKmh, 70)
    }

    func testRidingIsSplitByTheClock() {
        // 9:30 to 12:30 on a clock half an hour off UTC's, as in India.
        cal.timeZone = TimeZone(identifier: "Asia/Kolkata")!
        let start = at(3, 9).addingTimeInterval(1_800)
        let i = InsightMath.of([(RideFacts(id: 1, start: start, km: 90, seconds: 10_800, topSpeedKmh: 80), [])], calendar: cal)
        XCTAssertEqual(Array(i.hourS[8...13]), [0, 1_800, 3_600, 3_600, 1_800, 0])
        XCTAssertEqual(i.before10Pct, 17)
        XCTAssertEqual(i.ridingS, 10_800)
    }

    /// Ten minutes from 60% to 50%, `standing` seconds at a pump, then ten more minutes from `after`, down 10 again.
    func fuel(standing: Double, after: Int) -> [FuelReading] {
        let out = (0..<600).map { FuelReading(t: Double($0), speedKmh: 50, fuelPct: 60 - $0 / 60) } + [FuelReading(t: 600, speedKmh: 50, fuelPct: 50)]
        let stand = stride(from: 601.0, to: 601 + standing, by: 1).map { FuelReading(t: $0, speedKmh: 0, fuelPct: 55) }
        let on = 601 + standing
        return out + stand + (0..<600).map { FuelReading(t: on + Double($0), speedKmh: 50, fuelPct: after - $0 / 60) } + [FuelReading(t: on + 600, speedKmh: 50, fuelPct: after - 10)]
    }

    func testAFillUpOnTheWayHidesNoFuel() {
        XCTAssertEqual(RideMath.fuelUsedPct(fuel(standing: 90, after: 95)), 20, "filled with the key on")
        XCTAssertEqual(RideMath.fuelUsedPct(fuel(standing: 90, after: 50)), 20, "only stood there; the side stand's reading doesn't count")
        XCTAssertEqual(RideMath.fuelUsedPct(fuel(standing: 10, after: 50)), 20, "a traffic light")
        // The key off for two minutes: a hole in the samples, and a fuller tank after it.
        XCTAssertEqual(RideMath.fuelUsedPct(fuel(standing: 120, after: 95).filter { $0.speedKmh != 0 }), 20)
        XCTAssertEqual(RideMath.fuelUsedPct([FuelReading(t: 0, speedKmh: 50, fuelPct: 40), FuelReading(t: 1, speedKmh: 50, fuelPct: 40)]), 0, "read, and not a point used")
        XCTAssertNil(RideMath.fuelUsedPct([FuelReading(t: 0, speedKmh: 0, fuelPct: 40), FuelReading(t: 1, speedKmh: 50, fuelPct: nil)]))
    }

    func testMedianRoundsTo100() {
        XCTAssertEqual(InsightMath.median([6_420, 6_480]), 6_500)
        XCTAssertEqual(InsightMath.median([5_940]), 5_900)
    }
}

/// The end of the records page: time in each gear, and the score week by week.
final class RecentRidingTests: XCTestCase {
    private func second(_ t: Double, _ v: Int, _ rpm: Int?, _ gear: Int?) -> InsightSample {
        InsightSample(t: t, speedKmh: v, rpm: rpm, gear: gear, throttlePct: 10, brake: false)
    }

    func testTimeInGearLeavesOutStandingAndSilences() {
        var ride = (0..<10).map { second(Double($0), 0, 1_500, 1) }          // standing
        ride += (10..<40).map { second(Double($0), 40, 5_000, 3) }
        ride += (40..<50).map { second(Double($0), 20, 1_800, 2) }           // lugging
        ride.append(second(50, 90, 10_400, 4))                               // then nothing for a while
        ride += [second(80, 60, 1_700, nil), second(81, 60, 4_000, nil)]     // clutch in: neither a gear nor lugging
        let g = GearTime(ride)
        XCTAssertEqual(g.gearS, [0, 0, 10, 30, 0, 0, 0, 0])
        XCTAssertEqual(g.lugS, 10)
        XCTAssertEqual(g.limiterS, 0)
        XCTAssertEqual(g.movingS, 41)
        XCTAssertEqual(g.shares.map(\.gear), [2, 3])
        XCTAssertEqual(g.shares.map(\.pct), [25, 75])
        XCTAssertEqual((g + g).gearS[3], 60)
        XCTAssertTrue(GearTime().shares.isEmpty)
    }

    func testWeeksAreScoredOverAllTheirRidingAndCompared() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func ridden(_ daysAgo: Double, _ score: Int, _ seconds: Int) -> (start: Date, parts: [RiderMetrics]) {
            var m = RiderMetrics.of([], km: 10)
            m.movingS = seconds
            (m.smooth, m.anticipation, m.eco) = (score, score, score)
            return (now.addingTimeInterval(-daysAgo * 86_400), [m])
        }
        let two = ScoreWeeks([ridden(60, 10, 900), ridden(22, 70, 900), ridden(8, 60, 900), ridden(9, 90, 300)], now: now)
        XCTAssertEqual(two.scores, [nil, nil, nil, nil, 70, nil, 68, nil])   // 60 for three times as long as 90
        XCTAssertEqual(two.trend, "Down 2 points on 2 weeks before.")
        let next = ScoreWeeks([ridden(8, 60, 900), ridden(1, 61, 900)], now: now)
        XCTAssertEqual(next.trend, "Up 1 point on the week before.")
        XCTAssertEqual(ScoreWeeks([ridden(8, 60, 900), ridden(1, 60, 900)], now: now).trend, "Level with the week before.")
        XCTAssertNil(ScoreWeeks([ridden(1, 60, 900)], now: now).trend)
    }

    func testHighestRevsLeaveOutAReadingNothingBearsOut() {
        var counts = RideCounts(maxRpm: 6_000)
        XCTAssertEqual(counts.maxRpm, 6_000)
        for (i, rpm) in [4_000, 7_000, 7_200, 16_000, 7_300, 7_100].enumerated() {
            var t = Telemetry()
            t.set(Field.speedKmh, 50)
            t.set(Field.rpm, rpm)
            counts.push(t, live: true, atMs: Int64(i) * 100)
        }
        XCTAssertEqual(counts.maxRpm, 7_300)
    }

    func testAShiftWithTheThrottleHeldOpenIsWithoutTheClutch() throws {
        var counts = RideCounts()
        func ride(_ frames: [(ms: Int64, gear: Int, throttle: Int?)]) {
            for f in frames {
                var t = Telemetry()
                t.set(Field.speedKmh, 40)
                t.set(Field.rpm, 5_000)
                t.set(Field.gear, f.gear)
                if let pct = f.throttle { t.set(Field.throttlePct, pct) }
                counts.push(t, live: true, atMs: f.ms)
            }
        }
        ride([(0, 1, 40), (100, 1, 42), (200, 2, 41)])                      // held open
        ride([(2_000, 2, 40), (2_300, 2, 4), (2_600, 3, 30)])               // rolled off inside the window
        ride([(4_000, 3, 4), (4_800, 3, 35), (4_900, 3, 35), (5_000, 4, 35)]) // rolled off too long ago to be this shift's
        ride([(9_000, 5, 50)])                                              // one reading says nothing
        XCTAssertEqual(counts.shifts.map(\.open), [true, false, true, nil])

        // Kept before the app looked at the throttle.
        let old = try JSONDecoder().decode([RideCounts.Shift].self, from: Data(#"[{"gear":1,"kmh":20,"rpm":4000}]"#.utf8))
        XCTAssertNil(old[0].open)
        func month(_ shifts: [RideCounts.Shift]) -> Insights {
            InsightMath.of([(RideFacts(id: 1, start: .now, km: 5, seconds: 600, topSpeedKmh: 60, shifts: shifts), [])])
        }
        let nine = Array(counts.shifts.prefix(3)) + Array(counts.shifts.prefix(3)) + Array(counts.shifts.prefix(3))
        XCTAssertNil(month(nine + old + [counts.shifts[3]]).clutchlessPct, "one that can't be told isn't one of the ten")
        let ten = month(nine + old + [counts.shifts[1]])
        XCTAssertEqual(ten.clutchlessPct, 60)
        XCTAssertEqual(ten.clutchlessOf, 10)
        XCTAssertEqual(ten.upshiftCount, 11)
    }

    func testBreaksAreTheTimeBetweenTheStretchesRidden() {
        let t = Date(timeIntervalSince1970: 1_700_000_000)
        func from(_ a: Double, _ b: Double) -> DateInterval { DateInterval(start: t.addingTimeInterval(a), end: t.addingTimeInterval(b)) }
        let one = RideFacts(id: 1, start: t, km: 20, seconds: 2_400, topSpeedKmh: 60, rode: [from(0, 1_200), from(1_800, 2_400), from(3_300, 3_900)])
        let two = RideFacts(id: 2, start: t, km: 5, seconds: 600, topSpeedKmh: 60)
        XCTAssertEqual(InsightMath.of([(one, []), (two, [])]).breaks, [600, 900])
    }
}
