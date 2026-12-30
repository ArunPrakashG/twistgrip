import XCTest
@testable import TwistgripRides

/// A rider's chain and service over some thousand kilometres, counted on the odometer.
final class UpkeepTests: XCTestCase {
    private func day(_ n: Int) -> Date { Date(timeIntervalSince1970: 1_780_000_000 + Double(n) * 86_400) }
    private func kinds(_ u: inout Upkeep, _ km: Double, hasChain: Bool = true) -> [AlertKind] {
        u.reminders(at: km, nowMs: 1, hasChain: hasChain).map(\.kind)
    }

    /// The record on the approved board: 467, 488, 690, 441, 495 and 474 km apart, then 320 km.
    private var board: Upkeep {
        var u = Upkeep()
        for (i, km) in [5037.0, 5504, 5992, 6682, 7123, 7618, 8092].enumerated() { u.log(Lube(at: day(i * 15), km: km)) }
        return u
    }

    func testTheRecordOnTheBoard() {
        let u = board
        XCTAssertEqual(u.gaps, [467, 488, 690, 441, 495, 474])
        XCTAssertEqual(u.gaps.map(u.isLate), [false, false, true, false, false, false])
        XCTAssertEqual(u.onTime, "5 of the last 6 on time")
        XCTAssertEqual(u.sinceLubeKm(8412), 320)
        XCTAssertEqual(u.lubeToGoKm(8412), 180)
        XCTAssertEqual(u.headline(8412, flagged: false), "Well looked after")
        XCTAssertEqual(u.summary(8412, flagged: false), "Chain lubed on time 5 of the last 6 times. Next up: chain in 180\u{00A0}km.")
        XCTAssertEqual(u.headline(8632, flagged: false), "Needs a look")
        XCTAssertEqual(u.summary(8632, flagged: false), "Chain lubed on time 5 of the last 6 times. The chain lube is 40\u{00A0}km past.")
    }

    func testTheChainReminderComesOnceForEachLube() {
        var u = Upkeep()
        XCTAssertEqual(kinds(&u, 9000), [], "nothing logged, nothing to say")
        u.log(Lube(at: day(0), km: 8000))
        XCTAssertEqual(kinds(&u, 8499.9), [])
        XCTAssertEqual(kinds(&u, 8500), [.chainLube])
        XCTAssertEqual(kinds(&u, 8501), [])
        u.remindLubeAgain(from: 8501)
        XCTAssertEqual(kinds(&u, 8550), [])
        XCTAssertEqual(kinds(&u, 8551), [.chainLube])
        XCTAssertEqual(kinds(&u, 8700), [], "once more only, as asked")
        u.log(Lube(at: day(9), km: 8700))
        XCTAssertEqual(kinds(&u, 9199), [])
        XCTAssertEqual(kinds(&u, 9200), [.chainLube])
        // A new distance asks again.
        u.setLubeEvery(600)
        XCTAssertEqual(kinds(&u, 9250), [])
        XCTAssertEqual(kinds(&u, 9300), [.chainLube])
    }

    func testAScooterHasNoChain() {
        var u = Upkeep()
        u.log(Lube(at: day(0), km: 100))
        XCTAssertEqual(kinds(&u, 5000, hasChain: false), [])
        XCTAssertEqual(u.headline(5000, flagged: false, hasChain: false), "Waiting for the bike")
    }

    func testTheServiceReminderComesOnceWhenItIsClose() {
        var u = Upkeep()
        u.logService(at: day(0), km: 6020, everyKm: 5000)
        XCTAssertEqual(kinds(&u, 9519), [])
        let first = u.reminders(at: 9520, nowMs: 1)
        XCTAssertEqual(first.map(\.title), ["Service due in 1,500\u{00A0}km"])
        XCTAssertEqual(kinds(&u, 11_100), [])
        XCTAssertEqual(u.serviceCare(10_700, flagged: false), .good)
        XCTAssertEqual(u.serviceCare(10_720, flagged: false), .soon)
        XCTAssertEqual(u.serviceCare(11_020, flagged: false), .due)
        XCTAssertEqual(u.serviceCare(7000, flagged: true), .due, "the bike's own reminder counts too")
        u.logService(at: day(200), km: 11_100, everyKm: 5000)
        XCTAssertEqual(kinds(&u, 14_600), [.service])
    }

    func testChangingAndRemovingALube() {
        var u = board
        let wrong = u.lubes[0]
        u.log(Lube(at: wrong.at, km: 8110), replacing: wrong)
        XCTAssertEqual(u.lubes.count, 7)
        XCTAssertEqual(u.lastLube?.km, 8110)
        u.log(Lube(at: day(99), km: 8110.4))
        XCTAssertEqual(u.lubes.count, 7, "the same reading is the same lube")
        u.remove(u.lubes[0])
        XCTAssertEqual(u.lastLube?.km, 7618)
    }

    func testItIsKeptAsItWas() throws {
        var u = board
        u.logService(at: day(3), km: 6020, everyKm: 4000)
        _ = u.reminders(at: 8600, nowMs: 1)
        var back = try JSONDecoder().decode(Upkeep.self, from: JSONEncoder().encode(u))
        XCTAssertEqual(back, u)
        XCTAssertEqual(kinds(&back, 8601), [], "what was said before a restart isn't said again")
    }
}
