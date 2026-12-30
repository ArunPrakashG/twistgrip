import XCTest
@testable import TwistgripRides

/// Android's `CrashCheckFlowTest`, against the rule alone.
final class CrashCheckTests: XCTestCase {
    private var check = CrashCheck()
    private var now: Int64 = 1_800_000_000_000
    private var asked: [CrashRecord] = []

    /// The bike at `kmh` for `seconds`, ten readings a second.
    private func bike(_ kmh: Int, _ seconds: Double, gear: Int? = 3) {
        for _ in 0..<Int(seconds * 10) {
            if let r = check.onFrame(speedKmh: kmh, gear: gear, nowMs: now) { asked.append(r) }
            now += 100
        }
    }

    private func knock() { check.onKnock(atMs: now - 50) }

    func testAKnockAndAStopIsAskedAboutOnce() {
        bike(46, 60)
        bike(41, 1)
        knock()
        bike(12, 0.8, gear: 2)
        bike(0, 4.8)
        XCTAssertTrue(asked.isEmpty, "not before it has stayed there")
        bike(0, 20)
        XCTAssertEqual(asked.count, 1)
        XCTAssertEqual(asked[0].speedKmh, 46, "the fastest in the two seconds before")
        XCTAssertEqual(asked[0].gear, 3)
        XCTAssertEqual(asked[0].stopMs, 850)
        XCTAssertEqual(CrashRecord.id(at: asked[0].at), asked[0].id)
    }

    func testRidingOnOrWalkingAsksNothing() {
        bike(46, 20); bike(0, 10)                                 // pulling up hard
        bike(46, 20); knock(); bike(44, 10)                       // a pothole
        knock(); bike(30, 6); bike(0, 10)                         // stopping for a light later
        bike(46, 20); knock(); bike(0, 3); bike(20, 10)           // away again
        bike(6, 10); knock(); bike(0, 10)                         // walked
        XCTAssertTrue(asked.isEmpty)
        XCTAssertFalse(check.waiting)
    }

    func testATumbleIsOneKnockAndALateReadingStillCounts() {
        bike(38, 10)
        knock()
        bike(20, 1)
        knock()
        bike(0, 8)
        XCTAssertEqual(asked.count, 1)
        // Handed over a second late, with the stop already read.
        bike(38, 10, gear: nil)
        let hit = now - 50
        bike(0, 1)
        XCTAssertTrue(check.onKnock(atMs: hit))
        bike(0, 8)
        XCTAssertEqual(asked.count, 2)
        XCTAssertNil(asked[1].gear)
        XCTAssertEqual(asked[1].stopMs, 100)
    }

    func testTheClusterGoingDarkDoesNotStopTheQuestion() {
        bike(50, 10)
        knock()
        bike(0, 0.5)
        XCTAssertTrue(check.stopped)
        XCTAssertNil(check.onQuiet(nowMs: now + 1_000))
        XCTAssertNotNil(check.onQuiet(nowMs: now + 5_000))
        // Dark before it read 0: nothing says the bike stopped, and nothing is left waiting.
        bike(50, 10)
        knock()
        XCTAssertNil(check.onQuiet(nowMs: now + 11_000))
        XCTAssertFalse(check.waiting)
    }

    func testRidingOnForAMinuteIsAFalseAlarm() {
        var on = RodeOn(id: 1, askedMs: now), news: [RodeOn.News] = []
        func ride(_ kmh: Int, _ s: Int) { for _ in 0..<(s * 10) { now += 100; if let n = on.onFrame(speedKmh: kmh, nowMs: now) { news.append(n) } } }
        ride(4, 30)
        XCTAssertTrue(news.isEmpty, "picked up and pushed")
        ride(30, 30)
        XCTAssertEqual(news, [.moved])
        ride(0, 60)
        ride(30, 31)
        XCTAssertEqual(news.last, .falseAlarm)
        XCTAssertFalse(on.old(nowMs: now))
        XCTAssertTrue(on.old(nowMs: now + 3_600_000))
    }

    func testTheRecordIsKeptAsItWas() throws {
        var r = CrashRecord(atMs: 5, speedKmh: 46, gear: 0, stopMs: 20)
        r.note = "  Gravel on a left turn \n"
        r.answer = .cameOff
        XCTAssertEqual(r.note, "Gravel on a left turn")
        XCTAssertEqual(r.stopMs, 100)
        r.note = String(repeating: "a", count: 400)
        XCTAssertEqual(r.note.count, CrashRecord.noteMax)
        XCTAssertEqual(try JSONDecoder().decode(CrashRecord.self, from: JSONEncoder().encode(r)), r)
    }
}
