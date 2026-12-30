import XCTest
@testable import TwistgripRides

final class RideLegsTests: XCTestCase {
    private func leg(_ from: Double, _ to: Double, _ km: Double, top: Int = 60, shifts: Int = 10, unheard: Double? = nil) -> RideLeg {
        RideLeg(fromS: from, toS: to, km: km, topKmh: top, upshifts: shifts, unheardKm: unheard)
    }

    private func on(_ minutes: Double, window: Double = 30, kmh: Int = 0, _ a: Double?, _ b: Double?) -> Bool {
        RideLegs.continues(gapS: minutes * 60, windowS: window * 60, lastKmh: kmh, lastOdoKm: a, odoKm: b)
    }

    func testCarriesOnOnlyFromWhereItStood() {
        XCTAssertTrue(on(20, 100, 100))
        XCTAssertTrue(on(20, 100, 100.2), "pushed to the pump")
        XCTAssertFalse(on(20, 100, 100.4), "somebody rode it")
        XCTAssertFalse(on(20, 100, 99), "another bike, or the demo again")
        XCTAssertTrue(on(30, 100, 100))
        XCTAssertFalse(on(31, 100, 100))
        XCTAssertFalse(on(5, window: 0, 100, 100), "switched off")
        XCTAssertFalse(on(5, nil, 100))
        XCTAssertFalse(on(5, 100, nil))
        XCTAssertFalse(on(-1, 100, 100))
    }

    func testCarriesOnWhenTheLinkDroppedOnTheMove() {
        XCTAssertTrue(on(6, kmh: 60, 100, 106))
        XCTAssertFalse(on(6, kmh: 0, 100, 106), "it had stopped")
        XCTAssertFalse(on(6, kmh: 60, 100, 130), "faster than it can go")
        XCTAssertEqual(RideLegs.unheardKm(gapS: 360, lastKmh: 60, lastOdoKm: 100, odoKm: 106) ?? 0, 6, accuracy: 0.001)
        XCTAssertNil(RideLegs.unheardKm(gapS: 1_500, lastKmh: 30, lastOdoKm: 100, odoKm: 101), "rode to a café and sat there")
        XCTAssertNil(RideLegs.unheardKm(gapS: 360, lastKmh: 0, lastOdoKm: 100, odoKm: 100))
    }

    func testStopsLeaveOutWhatWasRiddenUnheard() {
        let legs = [leg(0, 1_200, 15), leg(2_400, 3_000, 8, top: 82, unheard: 4), leg(3_240, 4_000, 14, shifts: 5), leg(4_600, 5_800, 20)]
        XCTAssertEqual(RideLegs.stoppedS(legs), 1_200 + 600)
        let shown = RideLegs.shown(legs)
        XCTAssertEqual(shown.count, 3)
        XCTAssertEqual(shown[1], leg(2_400, 4_000, 22, top: 82, shifts: 15))
        XCTAssertEqual(RideLegs.stops(shown).map(\.seconds), [1_200, 600])
    }

    func testMovingTheBikeAtAStopIsNoLeg() {
        let legs = [leg(0, 1_200, 15), leg(1_500, 1_520, 0.1), leg(2_000, 3_000, 9)]
        XCTAssertEqual(RideLegs.stops(RideLegs.shown(legs)), [RideStop(fromS: 1_200, toS: 2_000)])
        XCTAssertEqual(RideLegs.shown([legs[0], legs[1]]), [], "parked again: one leg is a plain ride")
        XCTAssertEqual(RideLegs.shown([]), [])
    }

    func testFuelStops() {
        let stops = [RideStop(fromS: 1_000, toS: 1_600), RideStop(fromS: 3_000, toS: 3_300)]
        XCTAssertEqual(RideLegs.fuelStops(stops, fillsAtS: [3_400, 1_100]), [1: 0, 0: 1])
        XCTAssertEqual(RideLegs.fuelStops(stops, fillsAtS: [2_000, 3_500]), [:])
    }

    func testSplitSharesOutExactlyWhatTheRideHad() {
        let legs = [leg(0, 1_200, 15, top: 91, shifts: 30, unheard: nil), leg(2_400, 3_000, 8, shifts: 12), leg(3_500, 4_000, 6, shifts: 7)]
        let two = RideLegs.split(legs, atS: 2_400)
        XCTAssertEqual(two?.first, [legs[0]])
        XCTAssertEqual(two?.second, [leg(0, 600, 8, shifts: 12), leg(1_100, 1_600, 6, shifts: 7)])
        XCTAssertNil(RideLegs.split(legs, atS: 0))
        XCTAssertNil(RideLegs.split(legs, atS: 9_000))
    }

    func testHoursOfTheDayLeaveOutTheBreak() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let start = Date(timeIntervalSince1970: 1_800_000_000 - 1_800_000_000.truncatingRemainder(dividingBy: 86_400) + 9 * 3_600)
        let rode = [DateInterval(start: start, duration: 1_800), DateInterval(start: start.addingTimeInterval(7_200), duration: 1_800)]
        let i = InsightMath.of([(RideFacts(id: 1, start: start, km: 40, seconds: 3_600, topSpeedKmh: 80, rode: rode), [])], calendar: cal)
        XCTAssertEqual(i.hourS[9], 1_800)
        XCTAssertEqual(i.hourS[10], 0)
        XCTAssertEqual(i.hourS[11], 1_800)
    }

    func testCountsCarryOn() {
        let c = RideCounts(topKmh: 90, shifts: [.init(gear: 1, kmh: 20, rpm: 4_000)])
        XCTAssertNil(c.kmh)
        XCTAssertEqual(c.topKmh, 90)
        XCTAssertEqual(c.shifts.count, 1)
    }
}
