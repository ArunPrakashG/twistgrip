import XCTest
@testable import TwistgripProtocol
@testable import TwistgripRides

/// The rules both phones share for what a reading means: fuel on the side stand, the battery, one wrong frame, the
/// revs at an upshift, and the demo bike's laps. The situations are Android's own flows'.
final class LiveRulesTests: XCTestCase {
    func bike(_ values: [Int: Int]) -> Telemetry {
        var t = Telemetry()
        for (f, v) in values { t.set(f, v) }
        return t
    }

    func testFuelIsTheLastUprightReading() {
        var f = UprightFuel()
        // Parked: the bike sends its fuel a moment before it says the stand is down.
        f.push(bike([Field.fuelPct: 58]))
        XCTAssertEqual(f.pct, 58)
        f.push(bike([Field.fuelPct: 58, Field.rangeKm: 190, Field.sideStandDown: 1]))
        XCTAssertNil(f.pct, "a stand reading, and nothing upright yet")
        XCTAssertNil(f.rangeKm)
        f.push(bike([Field.fuelPct: 50, Field.rangeKm: 165, Field.sideStandDown: 0]))
        f.push(bike([Field.fuelPct: 58, Field.rangeKm: 190, Field.sideStandDown: 1]))
        XCTAssertEqual(f.pct, 50, "back on the stand: the upright reading stays")
        XCTAssertEqual(f.rangeKm, 165)
    }

    func testBatteryIsJudgedOverTime() {
        var c = ChargeRule()
        func run(_ volts: Int, _ rpm: Int, _ from: Int, _ to: Int) -> Charge {
            for s in from...to { c.push(volts: volts, rpm: rpm, nowMs: Int64(s) * 1000) }
            return c.shown
        }
        XCTAssertEqual(c.shown, .unknown)
        XCTAssertEqual(run(12, 0, 0, 5), .resting)
        XCTAssertEqual(run(10, 0, 6, 8), .resting, "the self-start's dip")
        XCTAssertEqual(run(12, 1_400, 9, 60), .running, "12 V at idle says little")
        XCTAssertEqual(run(14, 1_400, 61, 62), .charging)
        XCTAssertEqual(run(12, 5_000, 63, 80), .running)
        XCTAssertEqual(run(12, 5_000, 81, 93), .notCharging, "30 s above 2,000 rpm")
        XCTAssertEqual(run(12, 1_400, 94, 200), .notCharging, "easing to idle isn't a recovery")
        XCTAssertEqual(run(14, 3_000, 201, 206), .charging)
        XCTAssertEqual(run(11, 0, 207, 222), .low)
    }

    func testOneWrongFrameIsNotTheTopSpeed() {
        var c = RideCounts()
        for i in 0..<50 {
            c.push(bike([Field.speedKmh: i == 20 ? 187 : 60 + i / 10, Field.rpm: 5_000, Field.gear: 4]), live: true, atMs: Int64(i) * 100)
            XCTAssertLessThan(c.kmh!, 70)
        }
        XCTAssertEqual(c.topKmh, 64)
        // Three frames at a speed between two samples do count.
        for i in 50..<53 { c.push(bike([Field.speedKmh: 71, Field.rpm: 5_000, Field.gear: 4]), live: true, atMs: Int64(i) * 100) }
        XCTAssertEqual(c.topKmh, 71)
    }

    /// Revs climb to 9,000 in second and have fallen to 6,000 by the frame that says third.
    func testAnUpshiftIsMadeAtTheRevsBeforeIt() {
        var c = RideCounts()
        var ms: Int64 = 0
        func ride(_ rpm: Int, _ gear: Int, _ kmh: Int, live: Bool = true) {
            c.push(bike([Field.speedKmh: kmh, Field.rpm: rpm, Field.gear: gear]), live: live, atMs: ms)
            ms += 100
        }
        for r in stride(from: 5_000, through: 9_000, by: 250) { ride(r, 2, 50) }
        ride(9_000, 2, 52); ride(7_000, 2, 52); ride(6_000, 2, 52)
        ride(6_000, 3, 52, live: false)
        XCTAssertEqual(c.shifts, [.init(gear: 2, kmh: 50, rpm: 9_000)])
        for _ in 0..<10 { ride(5_000, 3, 52) }
        ride(5_000, 2, 48, live: false)     // down again
        ride(5_000, 0, 5, live: false)      // neutral, then first at a standstill
        ride(1_400, 1, 0, live: false)
        ride(1_400, 2, 0, live: false)
        XCTAssertEqual(c.shifts.count, 1, "downshifts and clicking up at a standstill aren't upshifts")

        let facts = RideFacts(id: 1, start: Date(timeIntervalSince1970: 0), km: 1, seconds: 60, topSpeedKmh: 52, shifts: c.shifts)
        let samples = [InsightSample(t: 0, speedKmh: 50, rpm: 6_200, gear: 2, throttlePct: 40, brake: false),
                       InsightSample(t: 1, speedKmh: 52, rpm: 6_000, gear: 3, throttlePct: 40, brake: false)]
        XCTAssertEqual(InsightMath.of([(facts, samples)]).upshifts, [2: 9_000], "the ride's own count, not its samples")
    }

    func testABrakeTapBetweenTwoSamplesCounts() {
        var c = RideCounts()
        c.push(bike([Field.brake: 1]), live: false, atMs: 0)
        c.push(bike([Field.brake: 0]), live: false, atMs: 300)
        XCTAssertTrue(c.braked())
        XCTAssertFalse(c.braked())
    }

    func testTheDemoBikesOdometerNeverGoesBack() {
        let ride = DemoRide.frames(minutes: 6)
        var laps = DemoLaps()
        var t = Telemetry()
        var last = 0, lapKm: [Double] = []
        for _ in 0..<3 {
            for f in ride {
                XCTAssertTrue(FrameDecoder.decode(laps.next(f.bytes), into: &t, at: Date(timeIntervalSince1970: f.at)) || f.bytes[1] != Frame.idLive)
                guard let odo = t.value(Field.odoDeciKm) else { continue }
                XCTAssertGreaterThanOrEqual(odo, last)
                last = odo
            }
            lapKm.append(laps.metres / 1000)
        }
        XCTAssertGreaterThan(lapKm[0], 3)
        XCTAssertEqual(lapKm[2], lapKm[0] * 3, accuracy: 0.001)
    }
}
