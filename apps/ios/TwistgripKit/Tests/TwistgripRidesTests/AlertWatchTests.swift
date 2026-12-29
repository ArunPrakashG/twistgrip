import XCTest
@testable import TwistgripProtocol
@testable import TwistgripRides

/// Android's `Watch` rules, frame by frame. The same situations as its alert flows, fed straight into the watch.
final class AlertWatchTests: XCTestCase {
    let s = AlertSettings()

    /// A bike riding along with nothing wrong, then the changes the test makes.
    func frame(_ changes: [Int: Int] = [:]) -> Telemetry {
        var t = Telemetry()
        let base: [Int: Int] = [Field.speedKmh: 40, Field.rpm: 5000, Field.gear: 3, Field.fuelPct: 60, Field.rangeKm: 200,
                                Field.batteryV: 14, Field.sideStandDown: 0, Field.indicator: Indicator.off, Field.mil: 0,
                                Field.sensorFaults: 0, Field.overspeedOn: 0, Field.engineTempRaw: 90 + EngineTemp.offsetA,
                                Field.tpmsFrontPaired: 0, Field.tpmsRearPaired: 0]
        for (f, v) in base.merging(changes, uniquingKeysWith: { $1 }) { t.set(f, v) }
        return t
    }

    /// The clock in ms for second `s` of a test. Like Android's elapsed-realtime clock it never reads 0, which the
    /// rules use for "not started".
    func ms(_ s: Int) -> Int64 { 1_000_000 + Int64(s) * 1000 }

    /// Runs one frame a second from `fromS` for `seconds`, returning every alert by kind.
    func run(_ w: AlertWatch, _ t: Telemetry, seconds: Int, fromS: Int = 0, bike: Bool = true) -> [AlertKind] {
        (fromS..<(fromS + seconds)).flatMap { w.onFrame(t, nowMs: ms($0), fromBike: bike, settings: s).map(\.kind) }
    }

    /// Fuel moves in a scooter's tank: a moment at one bar says nothing, ten seconds of it does, and only once.
    func testAScootersBarsHaveToStayLow() {
        let w = AlertWatch()
        func at(_ bars: Int, _ fromS: Int, _ seconds: Int, speed: Int = 40) -> [AlertKind] {
            run(w, frame([Field.fuelPct: Telemetry.unknown, Field.rangeKm: Telemetry.unknown, Field.fuelBars: bars, Field.speedKmh: speed]),
                seconds: seconds, fromS: fromS)
        }
        XCTAssertEqual(at(2, 0, 30), [])
        XCTAssertEqual(at(1, 30, 9), [])
        XCTAssertEqual(at(2, 39, 1), [])
        XCTAssertEqual(at(1, 40, 60), [.fuelLow])
        XCTAssertEqual(AlertWatch.lowBarsTitle(1), "Fuel: 1 bar left")
        XCTAssertEqual(AlertWatch.lowBarsTitle(0), "Fuel: no bars left")
    }

    /// The demo ride leaves the left indicator on twice; nothing else is wrong with it. Its frames are Android's byte
    /// for byte, so Android's demo raises the same two (logged, never notified).
    func testDemoRideRaisesOnlyItsForgottenIndicator() {
        let w = AlertWatch()
        var t = Telemetry()
        var fired: [FiredAlert] = []
        for f in DemoRide.frames(minutes: 6) {
            _ = FrameDecoder.decode(f.bytes, into: &t, at: Date(timeIntervalSince1970: f.at))
            fired += w.onFrame(t, nowMs: 1_000_000 + Int64(f.at * 1000), fromBike: false, settings: s)
        }
        XCTAssertEqual(fired.map(\.title), ["Left indicator on for 25 s", "Left indicator on for 25 s"])
    }

    func testIndicatorLeftOnFiresOnceAfterItsTime() {
        let w = AlertWatch()
        XCTAssertEqual(run(w, frame([Field.indicator: Indicator.left]), seconds: 25), [])
        XCTAssertEqual(run(w, frame([Field.indicator: Indicator.left]), seconds: 30, fromS: 25), [.indicator])
        // Off, then on again: a new occurrence.
        XCTAssertEqual(run(w, frame(), seconds: 1, fromS: 55), [])
        XCTAssertEqual(run(w, frame([Field.indicator: Indicator.right]), seconds: 26, fromS: 56), [.indicator])
        // Blinking at walking pace isn't forgotten, it's turning.
        XCTAssertEqual(run(AlertWatch(), frame([Field.indicator: Indicator.left, Field.speedKmh: 12]), seconds: 60), [])
    }

    func testLowFuelOnlyUprightAndMoving() {
        XCTAssertEqual(run(AlertWatch(), frame([Field.fuelPct: 8, Field.sideStandDown: 1, Field.speedKmh: 0]), seconds: 5), [])
        let w = AlertWatch()
        let fired = w.onFrame(frame([Field.fuelPct: 8, Field.rangeKm: 30]), nowMs: ms(0), fromBike: true, settings: s)
        XCTAssertEqual(fired.map(\.title), ["Fuel at 8%"])
        XCTAssertEqual(fired.first?.detail, "About 30 km of range left")
        XCTAssertEqual(run(w, frame([Field.fuelPct: 7]), seconds: 30, fromS: 1), [], "once per occurrence")
    }

    func testEngineLightIgnoresTheBulbCheck() {
        let w = AlertWatch()
        XCTAssertEqual(run(w, frame([Field.mil: 1, Field.rpm: 0, Field.speedKmh: 0]), seconds: 5), [], "key-on bulb check")
        XCTAssertEqual(run(w, frame([Field.mil: 1, Field.rpm: 1400, Field.speedKmh: 0]), seconds: 10, fromS: 5), [])
        XCTAssertEqual(run(w, frame([Field.mil: 1, Field.rpm: 1400, Field.speedKmh: 0]), seconds: 5, fromS: 15), [.mil])
    }

    func testBattery() {
        XCTAssertEqual(run(AlertWatch(), frame([Field.batteryV: 12, Field.rpm: 4000]), seconds: 31), [.notCharging])
        // The self-start dip lasts a moment; a battery that stays low with the engine off is weak.
        XCTAssertEqual(run(AlertWatch(), frame([Field.batteryV: 10, Field.rpm: 0, Field.speedKmh: 0]), seconds: 10), [])
        XCTAssertEqual(run(AlertWatch(), frame([Field.batteryV: 10, Field.rpm: 0, Field.speedKmh: 0]), seconds: 16), [.batteryLow])
    }

    func testStandTyreAndHotEngine() {
        XCTAssertEqual(run(AlertWatch(), frame([Field.sideStandDown: 1, Field.speedKmh: 6]), seconds: 10), [.stand])
        let tyre = frame([Field.tpmsRearPaired: 1, Field.tpmsRearPsi: 20, Field.tpmsFrontPaired: 1, Field.tpmsFrontPsi: 30])
        XCTAssertEqual(run(AlertWatch(), tyre, seconds: 10), [.tyreLow])
        XCTAssertEqual(run(AlertWatch(), frame([Field.tpmsRearPaired: 0, Field.tpmsRearPsi: 20]), seconds: 10), [], "no sensor paired")
        XCTAssertEqual(run(AlertWatch(), frame([Field.engineTempRaw: 108 + EngineTemp.offsetA]), seconds: 21), [.engineHot])
    }

    /// The cluster sends its limit and whether its alert is on all the time, so the speed decides.
    func testOverSpeedIsTheTimeSpentOverTheLimit() {
        let on = [Field.overspeedOn: 1, Field.overspeedLimit: 80]
        func at(_ kmh: Int) -> Telemetry { frame(on.merging([Field.speedKmh: kmh]) { $1 }) }

        let w = AlertWatch()
        XCTAssertEqual(run(w, at(60), seconds: 600), [], "the alert is only switched on")
        XCTAssertEqual(run(w, at(80), seconds: 60, fromS: 600), [], "at the limit isn't over it")
        XCTAssertEqual(run(w, at(92), seconds: 70, fromS: 660), [])
        XCTAssertEqual(run(w, at(79), seconds: 5, fromS: 730), [], "just under: still the same stretch")
        let fired = w.onFrame(at(77), nowMs: ms(735), fromBike: true, settings: s)
        XCTAssertEqual(fired.map(\.title), ["Over 80 km/h for 1 min 9 s"])
        XCTAssertEqual(fired.first?.detail, "Peak 92 km/h. The limit is the one set on the cluster.")
        XCTAssertEqual(fired.first?.quiet, true, "for the history, not a notification")

        // A moment over it isn't worth a line, and with the cluster's alert off there is no limit.
        let brief = AlertWatch()
        XCTAssertEqual(run(brief, at(92), seconds: 4), [])
        XCTAssertEqual(run(brief, at(60), seconds: 5, fromS: 4), [])
        XCTAssertEqual(run(AlertWatch(), frame([Field.overspeedLimit: 80, Field.speedKmh: 92]), seconds: 60), [])

        // Frames stop while over it: it ends where they did, not when they come back.
        let gap = AlertWatch()
        XCTAssertEqual(run(gap, at(92), seconds: 21), [])
        XCTAssertEqual(gap.onFrame(at(92), nowMs: ms(300), fromBike: true, settings: s).map(\.title), ["Over 80 km/h for 20 s"])
    }

    func testSensorFaultIsNamed() {
        func detail(_ byte: Int) -> String? {
            AlertWatch().onFrame(frame([Field.sensorFaults: byte]), nowMs: ms(0), fromBike: true, settings: s).first?.detail
        }
        XCTAssertEqual(detail(0x20), "The cluster reports a fault: side-stand sensor")
        XCTAssertEqual(detail(0x24), "The cluster reports a fault: side-stand sensor, code 4")
    }

    func testWalkedAwayWithTheKeyOn() {
        let w = AlertWatch()
        _ = run(w, frame([Field.speedKmh: 0, Field.rpm: 0]), seconds: 5)
        XCTAssertEqual(w.onLinkLost(nowMs: ms(6), settings: s)?.kind, .walkedAway)
        XCTAssertNil(w.onLinkLost(nowMs: ms(7), settings: s), "once")
        XCTAssertEqual(w.backAfterWalkAway(nowMs: ms(6 + 4 * 60)), "You were back in 4 min")

        // Key off: the cluster went quiet before the link dropped.
        let off = AlertWatch()
        _ = run(off, frame([Field.speedKmh: 0, Field.rpm: 0]), seconds: 5)
        XCTAssertNil(off.onLinkLost(nowMs: ms(15), settings: s))
        // Riding out of range isn't walking away, and the demo bike never counts.
        let riding = AlertWatch()
        _ = run(riding, frame(), seconds: 5)
        XCTAssertNil(riding.onLinkLost(nowMs: ms(5), settings: s))
        let demo = AlertWatch()
        _ = run(demo, frame([Field.speedKmh: 0]), seconds: 5, bike: false)
        XCTAssertNil(demo.onLinkLost(nowMs: ms(5), settings: s))
    }

    func testRulesCanBeTurnedOff() {
        var off = AlertSettings()
        off.fuel = false
        XCTAssertEqual(AlertWatch().onFrame(frame([Field.fuelPct: 5]), nowMs: ms(0), fromBike: true, settings: off), [])
    }
}
