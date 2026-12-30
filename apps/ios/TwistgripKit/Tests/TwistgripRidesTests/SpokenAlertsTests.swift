import XCTest
@testable import TwistgripProtocol
@testable import TwistgripRides

/// What a rider hears, as Android's `SpokenAlertsFlowTest` and `RidingAidsFlowTest` check it, without the sound.
final class SpokenAlertsTests: XCTestCase {
    func testTheSpeedAlertFiresOnceUntilTheSpeedHasDropped() {
        var a = SpeedAlert()
        func at(_ speeds: [Int], _ limit: Int = 80) -> Int { speeds.filter { a.onFrame(speed: $0, limit: limit) }.count }
        XCTAssertEqual(at([79, 80, 81, 90, 80]), 1)
        // Riding at the limit: 75 isn't far enough below it, 74 is.
        XCTAssertEqual(at([79, 80, 75, 85]), 0)
        XCTAssertEqual(at([74, 80]), 1)
        // Off, and on again at a speed already passed.
        XCTAssertEqual(at([90, 90], 0), 0)
        XCTAssertEqual(at([90, 90]), 1)
    }

    func testTheSpeedGoesInFivesAndOffBelowSixty() {
        XCTAssertEqual(SpeedAlert.lower(100), 95)
        XCTAssertEqual(SpeedAlert.lower(60), 0)
        XCTAssertEqual(SpeedAlert.raise(0), 60)
        XCTAssertEqual(SpeedAlert.raise(100), 105)
        XCTAssertEqual(SpeedAlert.raise(150), 150)
        // One set in miles on Android sits between two.
        XCTAssertEqual(SpeedAlert.lower(97), 95)
        XCTAssertEqual(SpeedAlert.raise(97), 100)
        XCTAssertTrue(SpeedAlert.note(115, clusterLimit: 110).hasPrefix("Your bike warns first"))
        XCTAssertTrue(SpeedAlert.note(100, clusterLimit: 110).hasPrefix("The bike's own warning stays"))
    }

    /// Fuel and a fault come while the speed is being said: the fault goes first, whatever came first.
    func testFaultsGoFirstAndOldNewsIsDropped() {
        var q = SpokenLines()
        q.add("Over 80.", rank: Says.speed.rank, nowMs: 1_000)
        XCTAssertEqual(q.next(nowMs: 1_000), "Over 80.")
        q.add("Fuel is at 9 percent.", rank: Says.fuel.rank, nowMs: 1_500)
        q.add("The engine is hot.", rank: Says.faults.rank, nowMs: 1_600)
        XCTAssertNil(q.next(nowMs: 1_700))
        q.done()
        XCTAssertEqual(q.next(nowMs: 2_500), "The engine is hot.")
        q.done()
        XCTAssertEqual(q.next(nowMs: 4_000), "Fuel is at 9 percent.")
        q.done()
        XCTAssertNil(q.next(nowMs: 4_100))
        XCTAssertFalse(q.saying)

        // Eight seconds later nobody needs it any more, and one that never ends doesn't silence the ride.
        q.add("Over 80.", rank: 1, nowMs: 10_000)
        XCTAssertNotNil(q.next(nowMs: 10_000))
        q.add("The side stand is down.", rank: 2, nowMs: 10_100)
        q.add("Your indicator is still on.", rank: 2, nowMs: 24_000)
        XCTAssertEqual(q.next(nowMs: 25_000), "Your indicator is still on.")
    }

    func testEveryAlertThatIsReadOutHasWords() {
        let w = AlertWatch()
        var t = Telemetry()
        for (f, v) in [Field.speedKmh: 40, Field.rpm: 5000, Field.fuelPct: 9, Field.rangeKm: 30, Field.batteryV: 12, Field.sideStandDown: 0,
                       Field.indicator: Indicator.left, Field.mil: 1, Field.sensorFaults: 1, Field.engineTempRaw: 110 + EngineTemp.offsetA,
                       Field.tpmsFrontPaired: 1, Field.tpmsFrontPsi: 20, Field.tpmsRearPaired: 0] { t.set(f, v) }
        var fired: [FiredAlert] = []
        for s in 0..<60 { fired += w.onFrame(t, nowMs: 1_000_000 + Int64(s) * 1000, fromBike: true, settings: AlertSettings()) }
        t.set(Field.sideStandDown, 1)
        fired += w.onFrame(t, nowMs: 1_060_000, fromBike: true, settings: AlertSettings())
        let said = Dictionary(uniqueKeysWithValues: fired.compactMap { a in a.say.map { (a.kind, $0) } })
        XCTAssertEqual(said[.fuelLow], "Fuel is at 9 percent.")
        XCTAssertEqual(said[.tyreLow], "The front tyre is low.")
        XCTAssertEqual(said[.stand], "The side stand is down.")
        XCTAssertEqual(Set(said.keys), [.fuelLow, .tyreLow, .stand, .indicator, .mil, .sensor, .engineHot, .notCharging])
        for a in fired { XCTAssertEqual(a.say != nil, Says.of(a.kind) != nil, a.kind.rawValue) }
    }
}
