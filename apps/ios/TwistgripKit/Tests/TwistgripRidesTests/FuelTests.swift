import XCTest
@testable import TwistgripRides

/// The gauge readings and prices of Android's `SpottedFlowTest`, `FuelPriceFlowTest` and `FuelTypesFlowTest`.
final class FuelTests: XCTestCase {
    /// A bike whose gauge is read once a second.
    private struct Gauge {
        var jump = FuelJump(), baseline = FuelBaseline(), at: Int64 = 1_000_000
        var fills: [FuelBaseline.Jump] = []

        mutating func hold(_ pct: Int, stand: Bool, seconds: Int, speed: Int = 0) {
            for _ in 0...seconds {
                if let s = jump.onFrame(fuelPct: pct, sideStandDown: stand, speedKmh: speed, nowMs: at), let j = baseline.take(s) { fills.append(j) }
                at += 1_000
            }
        }
    }

    func testAJumpOnTheStandIsOneFillUp() throws {
        var g = Gauge()
        g.hold(20, stand: true, seconds: 25)
        XCTAssertTrue(g.fills.isEmpty)
        g.at += 60_000
        let began = g.at
        g.hold(80, stand: true, seconds: 25)
        let j = try XCTUnwrap(g.fills.first)
        XCTAssertEqual(j, .init(fromPct: 20, toPct: 80, atMs: began), "timed from when the gauge got there")
        XCTAssertEqual(j.litres(perPoint: 0.11), 6.5, "60% of 11 L, to the half litre")
        XCTAssertFalse(j.full)
        // Standing the bike up reads differently, but that is no second fill-up, nor is waiting at the pump.
        g.hold(74, stand: false, seconds: 120)
        XCTAssertEqual(g.fills.count, 1)
    }

    func testReadingsThatDoNotHoldAreNothing() {
        var g = Gauge()
        g.hold(40, stand: false, seconds: 25)
        for pct in [10, 25, 58, 60] { g.hold(pct, stand: false, seconds: 3) }
        g.hold(40, stand: false, seconds: 25)
        g.hold(48, stand: true, seconds: 8)
        g.hold(40, stand: false, seconds: 25)
        g.hold(57, stand: false, seconds: 12)
        g.hold(40, stand: false, seconds: 25)
        XCTAssertTrue(g.fills.isEmpty)
    }

    func testRidingOffStraightFromThePumpIsOneFillUp() {
        var g = Gauge()
        g.hold(30, stand: false, seconds: 25)
        // Filled with the key off: the link dropped, and the new level only holds on the move.
        g.jump.reset()
        g.at += 120_000
        g.hold(62, stand: false, seconds: 40, speed: 40)
        XCTAssertEqual(g.fills.map { $0.litres(perPoint: 0.11) }, [3.5])
        g.hold(57, stand: false, seconds: 40, speed: 40)
        g.hold(57, stand: false, seconds: 90)
        XCTAssertEqual(g.fills.count, 1)
    }

    func testNothingIsReadWithoutAGaugeOrAStand() {
        var j = FuelJump()
        for s in 0..<60 {
            XCTAssertNil(j.onFrame(fuelPct: 40, sideStandDown: nil, speedKmh: 0, nowMs: Int64(s) * 1_000))
            XCTAssertNil(j.onFrame(fuelPct: nil, sideStandDown: true, speedKmh: 0, nowMs: Int64(s) * 1_000))
        }
    }

    func testTheNewerPriceCounts() {
        func price(_ v: Double, _ day: Double, _ s: FuelPrice.Source) -> FuelPrice { .init(perLitre: v, at: Date(timeIntervalSince1970: day * 86_400), source: s) }
        let set = price(100, 5, .rider)
        XCTAssertNil(FuelPrice.last(set: nil, paid: nil))
        XCTAssertEqual(FuelPrice.last(set: set, paid: nil), set)
        XCTAssertEqual(FuelPrice.last(set: set, paid: price(120, 6, .fillUp))?.perLitre, 120)
        XCTAssertEqual(FuelPrice.last(set: set, paid: price(120, 4, .fillUp))?.perLitre, 100)
        XCTAssertEqual(FuelPrice.typed("118,5"), 118.5)
        XCTAssertNil(FuelPrice.typed("5"), "nonsense is not a price")
        XCTAssertNil(FuelPrice.typed(""))
    }

    func testANameTheRiderTypes() {
        XCTAssertNil(Fuels.named("  \n ", in: Fuels.builtIn))
        XCTAssertEqual(Fuels.named("xp95", in: Fuels.builtIn), "XP95")
        XCTAssertEqual(Fuels.named("e20 Petrol", in: Fuels.builtIn), "E20")
        XCTAssertEqual(Fuels.named(" Power 99 ", in: Fuels.builtIn), "Power 99")
        XCTAssertEqual(Fuels.named("Something far too long", in: Fuels.builtIn), "Something far to")
    }
}
