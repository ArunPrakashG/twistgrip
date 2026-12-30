import XCTest
@testable import TwistgripRides

/// Runs as the bike would send them: ten speed readings a second.
final class LaunchTimerTests: XCTestCase {
    private var timer = LaunchTimer()
    private var now: Int64 = 1_000_000
    private var best: LaunchBest?

    override func setUp() {
        timer = LaunchTimer()
        now = 1_000_000
        best = nil
    }

    private func ride(_ speeds: [Int], braking: Bool = false, every: Int64 = 100, demo: Bool = false, cluster: Int? = nil) {
        for v in speeds {
            now += every
            if let b = timer.push(kmh: v, braking: braking, nowMs: now, best: best, clusterDeciS: cluster, demo: demo) { best = b }
        }
    }

    private var result: LaunchTimer.Result? {
        if case .done(let r) = timer.state { return r }
        return nil
    }

    func testStandingStartCountsFromTheLastReadingAtRest() throws {
        timer.arm(.zeroTo60)
        ride([20, 8])
        XCTAssertEqual(timer.state, .armed)
        ride([0, 0, 0])
        XCTAssertEqual(timer.state, .ready)
        ride([4, 8, 12, 16, 20, 24, 28, 32, 36, 40, 44, 48, 52, 56])
        XCTAssertEqual(result, nil)
        ride([64], cluster: 17)                       // 60 is halfway between 56 and 64
        let r = try XCTUnwrap(result)
        XCTAssertEqual(r.ms, 1_450)
        XCTAssertTrue(r.newBest)
        XCTAssertEqual(r.clusterMs, 1_700)
        XCTAssertEqual(best?.ms, 1_450)
        XCTAssertEqual(LaunchTimer.reached(20, in: timer.trace), 500)
        XCTAssertEqual(LaunchTimer.reached(42, in: timer.trace), 1_050)
        ride([70, 80])                                // later frames change nothing
        XCTAssertEqual(result, r)
    }

    func testRollingStartCountsFromTheCrossing() {
        timer.arm(.sixtyTo100)
        ride([70, 58])
        XCTAssertEqual(timer.state, .ready)
        ride([62, 72, 82, 92, 102], cluster: 48)
        XCTAssertEqual(result?.ms, 430)               // from halfway 58-62 to four fifths of 92-102
        XCTAssertNil(result?.clusterMs)               // the bike times 0 to 60 only
    }

    func testOnlyAFasterRunIsANewBest() {
        best = LaunchBest(ms: 300, trace: [])
        timer.arm(.zeroTo60)
        ride([0, 15, 30, 45, 60])
        XCTAssertEqual(result?.ms, 400)
        XCTAssertEqual(result?.newBest, false)
        XCTAssertEqual(result?.bestMs, 300)
        XCTAssertEqual(best?.ms, 300)
        timer.arm(.zeroTo60)
        ride([0, 30, 60])
        XCTAssertEqual(result?.newBest, true)
        XCTAssertEqual(best?.ms, 200)
    }

    func testTheDemoBikeNeverSetsABest() {
        timer.arm(.zeroTo60)
        ride([0, 30, 60], demo: true)
        XCTAssertEqual(result?.demo, true)
        XCTAssertEqual(result?.newBest, false)
        XCTAssertNil(result?.bestMs)
        XCTAssertNil(best)
    }

    func testWhatCancelsARun() {
        timer.arm(.zeroTo60)
        ride([0, 20, 30])
        _ = timer.push(kmh: nil, braking: true, nowMs: now + 20, best: nil, clusterDeciS: nil, demo: false)
        XCTAssertEqual(timer.state, .cancelled(.braked))

        timer.arm(.zeroTo60)
        ride([0, 20, 30, 25])
        XCTAssertEqual(timer.trace.count, 4)
        ride([19])
        XCTAssertEqual(timer.state, .cancelled(.slowed))

        timer.arm(.zeroTo60)
        ride([0] + Array(repeating: 40, count: 301))
        XCTAssertEqual(timer.state, .cancelled(.tooLong))

        timer.arm(.zeroTo60)
        ride([0, 20, 30])
        ride([70], every: 1_500)
        XCTAssertEqual(timer.state, .cancelled(.quiet))
        XCTAssertNil(best)
    }

    /// Without a reading at rest just before, there is no telling when the bike set off.
    func testASilenceBeforeTheStartArmsAgain() {
        timer.arm(.zeroTo60)
        ride([0, 0])
        ride([30], every: 4_000)
        XCTAssertEqual(timer.state, .armed)
        ride([40, 0, 0])
        XCTAssertEqual(timer.state, .ready)
        timer.lost()
        XCTAssertEqual(timer.state, .armed)
        ride([10])
        XCTAssertEqual(timer.state, .armed)
    }

    func testSplitsAndText() {
        XCTAssertEqual(LaunchTarget.zeroTo60.marks, [20, 40, 60])
        XCTAssertEqual(LaunchTarget.zeroTo100.marks, [30, 70, 100])
        XCTAssertEqual(LaunchTarget.sixtyTo100.marks, [70, 90, 100])
        XCTAssertEqual(LaunchTimer.seconds(4_849), "4.8")
        XCTAssertEqual(LaunchTimer.seconds(4_850), "4.9")
        XCTAssertNil(LaunchTimer.reached(60, in: [LaunchPoint(ms: 0, kmh: 0), LaunchPoint(ms: 100, kmh: 9)]))
    }
}
