import XCTest
@testable import TwistgripRides

final class LongTripMathTests: XCTestCase {
    private func day(_ y: Int, _ m: Int, _ d: Int) -> CalendarDay { CalendarDay(year: y, month: m, day: d) }

    func testSpan() {
        XCTAssertEqual(LongTripMath.span(day(2026, 12, 18), day(2026, 12, 20)), "18 to 20 Dec 2026")
        XCTAssertEqual(LongTripMath.span(day(2026, 12, 18), day(2026, 12, 20), year: false), "18 to 20 Dec")
        XCTAssertEqual(LongTripMath.span(day(2026, 11, 29), day(2026, 12, 2)), "29 Nov to 2 Dec 2026")
        XCTAssertEqual(LongTripMath.span(day(2026, 12, 30), day(2027, 1, 2), year: false), "30 Dec 2026 to 2 Jan 2027")
        XCTAssertEqual(LongTripMath.span(day(2026, 12, 18), day(2026, 12, 18)), "18 Dec 2026")
        XCTAssertEqual(LongTripMath.span(day(2026, 12, 18), day(2026, 12, 18), year: false), "18 Dec")
    }

    func testTheOtherEndMovesAlong() {
        let a = day(2026, 12, 18), b = day(2026, 12, 20)
        XCTAssertEqual(LongTripMath.days(first: a, keeping: b), a...b)
        XCTAssertEqual(LongTripMath.days(first: b.adding(3), keeping: b), b.adding(3)...b.adding(3))
        XCTAssertEqual(LongTripMath.days(last: a.adding(-3), keeping: a), a.adding(-3)...a.adding(-3))
        XCTAssertEqual(LongTripMath.days(first: a.adding(-200), keeping: b), a.adding(-200)...a.adding(-141))
        XCTAssertEqual(LongTripMath.days(last: b.adding(200), keeping: a), b.adding(141)...b.adding(200))
    }

    func testLongestWithoutABreak() {
        XCTAssertNil(LongTripMath.longestS(moving: []))
        let hour = Array(stride(from: 0.0, through: 3_600, by: 10))
        XCTAssertEqual(LongTripMath.longestS(moving: hour), 3_600)
        // Nine minutes at the pump is no break; ten is.
        XCTAssertEqual(LongTripMath.longestS(moving: hour + hour.map { $0 + 3_600 + 540 }), 7_740)
        XCTAssertEqual(LongTripMath.longestS(moving: hour + hour.dropLast(60).map { $0 + 3_600 + 600 }), 3_600)
    }

    private func fill(_ litres: Double, _ price: Double?) -> RunningCost.Fill {
        .init(date: .now, litres: litres, pricePerLitre: price, odoKm: nil, full: false, fuel: Fuels.e20, auto: false)
    }

    func testFuel() throws {
        let read = [GaugeFuel.Ride(km: 100, pct: 20), .init(km: 80, pct: 10)]
        let two = try XCTUnwrap(TripFuel(rides: read, usual: 30, litresPerPoint: 0.11, fills: [fill(3, 100), fill(1, 120), fill(5, nil)], perLitre: 90))
        XCTAssertEqual(two.litres, 3.3, accuracy: 0.001)
        XCTAssertEqual(two.rupees, 3.3 * 105, accuracy: 0.001)
        XCTAssertEqual(two.basis, "From 2 fill-ups on the way and the gauge")
        XCTAssertEqual(TripFuel(rides: read, usual: nil, litresPerPoint: 0.11, fills: [fill(3, 100)], perLitre: 90)?.basis, "From 1 fill-up on the way and the gauge")
        let far = try XCTUnwrap(TripFuel(rides: [.init(km: 90, pct: nil)], usual: 30, litresPerPoint: 0.11, fills: [], perLitre: 90))
        XCTAssertEqual(far.rupees, 270, accuracy: 0.001)
        XCTAssertEqual(far.basis, "From the distance, at your usual price")
        XCTAssertNil(TripFuel(rides: [.init(km: 90, pct: nil)], usual: nil, litresPerPoint: 0.11, fills: [fill(3, 100)], perLitre: 90))
        XCTAssertNil(TripFuel(rides: [], usual: 30, litresPerPoint: 0.11, fills: [], perLitre: 90))
    }
}
