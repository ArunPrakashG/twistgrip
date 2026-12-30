import XCTest
@testable import TwistgripRides

/// The same rides as Android's `RidingAidsFlowTest`.
final class BreakReminderTests: XCTestCase {
    private var breaks = BreakReminder()

    /// A frame every 5 s at `kmh`, from minute `from` until minute `to`; what it said.
    private func ride(_ kmh: Int, _ from: Int64, _ to: Int64, on: Bool = true, after: Int = 60) -> [Int] {
        stride(from: 1_000_000 + from * 60_000, to: 1_000_000 + to * 60_000, by: 5_000).compactMap {
            breaks.onFrame(speed: kmh, nowMs: $0, on: on, afterMin: after)
        }
    }

    func testCountsFromTheLastRealStop() {
        XCTAssertEqual(ride(60, 0, 65, on: false), [])
        // A 12 min stop starts the count again. A 4 min one, for fuel, doesn't.
        XCTAssertEqual(ride(0, 65, 77), [])
        XCTAssertEqual(ride(60, 77, 107), [])
        XCTAssertEqual(ride(0, 107, 111), [])
        XCTAssertEqual(ride(60, 111, 136), [])
        // The hour runs out while crawling in traffic, so it waits for the road to open.
        XCTAssertEqual(ride(12, 136, 145), [])
        XCTAssertEqual(ride(60, 145, 146), [68])
        // Once per stretch, and again after the next stop.
        XCTAssertEqual(ride(60, 146, 200), [])
        XCTAssertEqual(ride(60, 215, 280), [60])
    }

    func testTurnedOnLateStillCountsTheRidingBefore() {
        XCTAssertEqual(ride(60, 0, 100, on: false), [])
        XCTAssertEqual(ride(60, 100, 101, after: 90), [100])
        let a = BreakReminder.alert(minutes: 100, atMs: 5)
        XCTAssertEqual(a.title, "Time for a break?")
        XCTAssertEqual(a.detail, "100 min of riding since your last stop.")
        XCTAssertNil(a.say)
    }
}
