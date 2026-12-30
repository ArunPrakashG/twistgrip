import XCTest
@testable import TwistgripRides

/// The rides of Android's `RegularRoutesFlowTest`: six from Thrissur to Palakkad, one of them held up for an hour and a
/// half, three back, and two to Chalakudy, which is one short of a route.
final class RegularRoutesTests: XCTestCase {
    private let thrissur = Fix(lat: 10.51667, lon: 76.21667)
    private let palakkad = Fix(lat: 10.77319, lon: 76.65366)
    private let chalakudy = Fix(lat: 10.30000, lon: 76.33333)
    private let calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(secondsFromGMT: 19_800)!
        return c
    }()

    private func at(_ day: Int, _ hour: Int, _ minute: Int = 0) -> Date {
        calendar.date(from: DateComponents(year: 2026, month: 11, day: day, hour: hour, minute: minute))!
    }

    private func ride(_ start: Date, _ minutes: Double, _ from: Fix, _ to: Fix, off: Double = 0, place: String?) -> RegularRoute.Ride {
        let d = off * 0.0003
        let ends = RouteEnds(from: Fix(lat: from.lat + d, lon: from.lon), to: Fix(lat: to.lat + d, lon: to.lon))
        return .init(start: start, seconds: minutes * 60, km: 30, ends: ends, place: place)
    }

    private lazy var there: [RegularRoute.Ride] = {
        let name = "Thrissur → Palakkad"
        return [
            ride(at(1, 7, 30), 28, thrissur, palakkad, place: name),
            ride(at(2, 8, 5), 33, thrissur, palakkad, off: 3, place: name),
            ride(at(3, 8, 10), 34, thrissur, palakkad, off: -3, place: name),
            ride(at(4, 8, 20), 35, thrissur, palakkad, place: nil),
            ride(at(5, 9), 90, thrissur, palakkad, place: name),
            ride(at(6, 9, 15), 36, thrissur, palakkad, place: name),
        ]
    }()
    private lazy var back = (1...3).map { ride(at($0, 18), 40, palakkad, thrissur, place: "Palakkad → Thrissur") }
    private lazy var rest = (7...8).map { ride(at($0, 10), 45, thrissur, chalakudy, place: "Thrissur → Chalakudy") }
    private func routes(_ saved: [SavedRoute] = []) -> [RegularRoute] { RegularRoute.all(there + back + rest, saved, calendar: calendar) }

    func testEachDirectionIsItsOwnRouteFromTheThirdRide() {
        let r = routes()
        XCTAssertEqual(r.map(\.title), ["Thrissur → Palakkad", "Palakkad → Thrissur"])
        XCTAssertEqual(r.map(\.rides.count), [6, 3])
        XCTAssertEqual(r.map { ($0.time.middle / 60).rounded() }, [35, 40])
        // The hour and a half and the quickest are both outside the band.
        XCTAssertEqual((r[0].time.low / 60).rounded(), 31)
        XCTAssertEqual((r[0].time.high / 60).rounded(), 38)
        XCTAssertEqual(r[0].number(at(5, 9)), 5)
        XCTAssertEqual(r[0].number(at(1, 7, 30)), 1)
    }

    func testTheDayIsCutAroundTheHoursMostRidden() {
        let rows = routes()[0].leaving(calendar: calendar)
        XCTAssertEqual(rows.map(\.from), [nil, 8, 9])
        XCTAssertEqual(rows.map(\.to), [8, 9, 10])
        XCTAssertEqual(rows.map(\.few), [true, false, true])
        XCTAssertEqual(rows.map { $0.middle / 60 }, [28, 34, 63])
        XCTAssertEqual(rows[2].low / 60, 36)
        XCTAssertEqual(rows[2].high / 60, 90)
        // Three rides at six in the evening have nothing to be compared with.
        XCTAssertEqual(routes()[1].leaving(calendar: calendar).count, 1)
    }

    func testANameStaysWithTheRouteAndItsRides() {
        var saved = routes()[0].renamed("  To work ", in: [], now: at(9, 9))
        XCTAssertEqual(routes(saved).map(\.title), ["To work", "Palakkad → Thrissur"])
        XCTAssertEqual(SavedRoute.name(there[1].ends, in: saved), "To work")
        XCTAssertNil(SavedRoute.name(back[0].ends, in: saved))
        XCTAssertNil(SavedRoute.name(rest[0].ends, in: saved))
        // Renaming keeps the same entry; a blank name goes back to the places and leaves nothing behind.
        let id = saved[0].id
        saved = routes(saved)[0].renamed(String(repeating: "a", count: 60), in: saved)
        XCTAssertEqual(saved.map(\.id), [id])
        XCTAssertEqual(saved[0].name?.count, 40)
        saved = routes(saved)[0].renamed(" ", in: saved)
        XCTAssertEqual(saved, [])
        XCTAssertEqual(routes(saved)[0].title, "Thrissur → Palakkad")
    }

    func testARouteLeftOutComesBackAsItWas() {
        var saved = routes()[1].leftOut(in: [])
        XCTAssertEqual(routes(saved).map(\.title), ["Thrissur → Palakkad"])
        XCTAssertEqual(saved.map(\.label), ["Palakkad → Thrissur"])
        XCTAssertEqual(RegularRoute.broughtBack(saved[0].id, in: saved), [])
        // One with a name keeps it, but its rides don't show it meanwhile.
        saved = routes()[1].renamed("Home", in: [])
        saved = routes(saved)[1].leftOut(in: saved)
        XCTAssertNil(SavedRoute.name(back[0].ends, in: saved))
        saved = RegularRoute.broughtBack(saved[0].id, in: saved)
        XCTAssertEqual(routes(saved).map(\.title), ["Thrissur → Palakkad", "Home"])
    }

    func testARoundTripIsNoRouteAndATownRouteSaysWhen() {
        let loops = (1...4).map { ride(at($0, 7), 60, thrissur, thrissur, off: 1, place: "Thrissur to Palakkad and back") }
        XCTAssertEqual(RegularRoute.all(loops, [], calendar: calendar), [])
        let near = Fix(lat: thrissur.lat + 0.03, lon: thrissur.lon)
        let inTown = (1...3).map { ride(at($0, 18), 12, thrissur, near, place: "Around Thrissur") }
        XCTAssertEqual(RegularRoute.all(inTown, [], calendar: calendar)[0].title, "Evenings around Thrissur")
        let unnamed = (1...3).map { ride(at($0, 7), 12, thrissur, near, place: nil) }
        XCTAssertEqual(RegularRoute.all(unnamed, [], calendar: calendar)[0].title, "Morning route")
    }

    func testAStartFurtherAwayIsAnotherRoute() {
        // 500 m off is another start, however often it was used.
        let far = Fix(lat: thrissur.lat + 0.0045, lon: thrissur.lon)
        let other = (10...12).map { ride(at($0, 8), 50, far, palakkad, place: "Thrissur → Palakkad") }
        let r = RegularRoute.all(there + other, [], calendar: calendar)
        XCTAssertEqual(r.map(\.rides.count), [6, 3])
    }

    func testStandingStillCountsFromTheFirstMoveToTheLast() {
        func s(_ t: Int, _ v: Int, _ rpm: Int?) -> InsightSample { InsightSample(t: Double(t), speedKmh: v, rpm: rpm, gear: nil, throttlePct: nil, brake: nil) }
        // A minute warming up, two minutes at a light, 30 s parked with the engine off, then a minute before switching off.
        var ride: [InsightSample] = (0..<60).map { s($0, 0, 1_500) }
        ride += (60..<120).map { s($0, 50, 4_500) }
        ride += (120..<240).map { s($0, 0, 1_500) }
        ride += (240..<270).map { s($0, 0, nil) }
        ride += (270..<300).map { s($0, 50, 4_500) }
        ride += (300..<360).map { s($0, 0, 1_500) }
        XCTAssertEqual(RegularRoute.standingS(ride), 120)
        XCTAssertNil(RegularRoute.standingS(Array(ride[0..<60])))
        XCTAssertNil(RegularRoute.standingS([s(0, 20, nil), s(1, 0, nil), s(2, 20, nil)]))
    }

    func testAMileageBandNeedsAFigureFromNearlyEveryRide() {
        let clear = [32.0, 33, 34, 35].map { GaugeFuel.Ride(km: 30, pct: Int((30 / $0 / 0.11).rounded())) }
        XCTAssertNotNil(GaugeFuel.usual(clear, litresPerPoint: 0.11))
        let short = [GaugeFuel.Ride(km: 4, pct: 1), GaugeFuel.Ride(km: 4, pct: 1)]
        XCTAssertNil(GaugeFuel.usual(clear + short, litresPerPoint: 0.11))
    }
}
