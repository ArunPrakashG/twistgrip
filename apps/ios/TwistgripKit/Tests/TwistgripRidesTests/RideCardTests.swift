import XCTest
@testable import TwistgripRides

/// The picture of one ride. Placeholder coordinates in open sea.
final class RideCardTests: XCTestCase {
    /// A fix every `step` metres going north, `n` of them, from `at` metres on.
    private func north(_ n: Int, step: Double = 10, from at: Double = 0, east: Double = 0) -> [Fix] {
        (0..<n).map { Fix(lat: (at + Double($0) * step) / 111_195, lon: east / 111_195) }
    }

    func testTheEndsAreLeftOff() throws {
        let all = north(301) // 3 km
        let kept = try XCTUnwrap(RideCard.withoutEnds(all))
        XCTAssertGreaterThanOrEqual(kept.first!.metres(to: all.first!), 500)
        XCTAssertGreaterThanOrEqual(kept.last!.metres(to: all.last!), 500)
        XCTAssertTrue((199...203).contains(kept.count))
    }

    /// Ten minutes of a phone wandering a few metres around home add up to far more than 500 m of "route".
    func testWanderingWhileParkedDoesNotUncoverHome() throws {
        let home = Fix(lat: 0, lon: 0)
        let parked = (0..<600).map { Fix(lat: Double($0 % 2) * 6 / 111_195, lon: Double($0 % 3) * 4 / 111_195) }
        let kept = try XCTUnwrap(RideCard.withoutEnds(parked + north(301)))
        XCTAssertTrue(kept.allSatisfy { $0.metres(to: home) >= 499 })
    }

    func testARideThatNeverGetsFarShowsNoRoute() {
        XCTAssertNil(RideCard.withoutEnds(north(100)), "1 km: nothing is 500 m from both ends")
        XCTAssertNil(RideCard.withoutEnds(north(110)), "1.1 km: only a stub would be left")
        XCTAssertNil(RideCard.withoutEnds([]))
        XCTAssertNil(RideCard.withoutEnds(north(1)))
    }

    /// There and back home the same way: both ends are the same place.
    func testThereAndBack() throws {
        let kept = try XCTUnwrap(RideCard.withoutEnds(north(201) + north(201).reversed()))
        XCTAssertTrue(kept.allSatisfy { $0.metres(to: Fix(lat: 0, lon: 0)) >= 499 })
        XCTAssertGreaterThan(kept.count, 250)
    }

    func testTheRouteKeepsItsShape() throws {
        let box = try XCTUnwrap(RideOutline.route(north(101) + north(1, from: 1_000, east: 500)))
        XCTAssertEqual(box.height, 1_000, accuracy: 1)
        XCTAssertEqual(box.width, 500, accuracy: 1)
        XCTAssertEqual(box.points.first!.y, 1_000, accuracy: 1, "north is up, so the start is at the bottom")
        XCTAssertNil(RideOutline.route((0..<50).map { Fix(lat: Double($0 % 3) * 2e-5, lon: 0) }), "a parked phone")
    }

    func testTheSpeedLine() throws {
        let line = try XCTUnwrap(RideOutline.speed((0..<3_600).map { $0 < 1_800 ? 20 : 60 }))
        XCTAssertEqual(line.points.count, 120)
        XCTAssertEqual(line.points.first!.y, 40, accuracy: 0.001)
        XCTAssertEqual(line.points.last!.y, 0, accuracy: 0.001)
        XCTAssertFalse(line.isRoute)
        XCTAssertNotNil(RideOutline.speed([0, 30, 0]))
        XCTAssertNil(RideOutline.speed([0, 0, 0]))
        XCTAssertNil(RideOutline.speed([30]))
    }

    func testTheFigures() {
        XCTAssertEqual(RideCard.tiles(km: 42.64, seconds: 3_659, topKmh: 96, top: true).map { "\($0.value) \($0.label)" },
                       ["42.6 KM", "60 MIN", "96 TOP KM/H", "42 AVG KM/H"])
        XCTAssertEqual(RideCard.tiles(km: 0, seconds: 0, topKmh: 0, top: false).map(\.value), ["0.0", "0", "0"])
    }

    func testFuel() {
        func line(_ km: Double, _ pct: Int?) -> String? { RideCard.fuelLine(km: km, usedPct: pct, litresPerPoint: 0.11, price: 100) }
        XCTAssertEqual(line(33, 10), "30.0 km/l   ·   ≈ ₹ 110 · ₹ 3.3/km")
        XCTAssertEqual(line(15, 1), "≈ ₹ 11", "one point is mostly rounding: no mileage from it")
        XCTAssertEqual(line(60, 3), "≈ ₹ 33", "182 km/l is the gauge lagging")
        XCTAssertNil(line(15, 0))
        XCTAssertNil(line(15, nil))
    }
}
