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

    func ride(_ id: Int, _ start: Date, km: Double, top: Int = 80) -> RideFacts<Int> {
        RideFacts(id: id, start: start, km: km, seconds: km * 120, topSpeedKmh: top)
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

    /// The demo ride, decoded and sampled once a second as the recorder does.
    func testInsightsFromTheDemoRide() {
        var t = Telemetry()
        var samples: [InsightSample] = []
        var last = -1.0
        for f in DemoRide.frames(minutes: 6) {
            guard FrameDecoder.decode(f.bytes, into: &t, at: Date(timeIntervalSince1970: f.at)) else { continue }
            if f.at - last >= 1, f.bytes[1] == Frame.idLive {
                last = f.at
                samples.append(InsightSample(speedKmh: t.value(Field.speedKmh), rpm: t.value(Field.rpm), gear: t.gear,
                                             brake: t.value(Field.brake).map { $0 != 0 }))
            }
        }
        let i = InsightMath.of([(ride(1, at(3, 7), km: 5), samples)], calendar: cal)
        XCTAssertEqual(i.revBands.map(\.seconds).reduce(0, +), samples.filter { $0.rpm != nil }.count)
        XCTAssertEqual(i.revBands.map(\.pct).reduce(0, +), 100, accuracy: 2)
        XCTAssertGreaterThan(i.upshiftCount, 0)
        XCTAssertNotNil(i.upshiftRpm)
        XCTAssertNotNil(i.enginePct)
        XCTAssertFalse(i.ratios.isEmpty)
        // Higher gears cover more road per rev.
        let gears = i.ratios.keys.sorted()
        XCTAssertEqual(gears.map { i.ratios[$0]! }, gears.map { i.ratios[$0]! }.sorted())
        XCTAssertEqual(i.before10Pct, 100)
        XCTAssertEqual(i.hourS[7], 600)
    }

    func testMedianRoundsTo100() {
        XCTAssertEqual(InsightMath.median([6_420, 6_480]), 6_500)
        XCTAssertEqual(InsightMath.median([5_940]), 5_900)
    }
}
