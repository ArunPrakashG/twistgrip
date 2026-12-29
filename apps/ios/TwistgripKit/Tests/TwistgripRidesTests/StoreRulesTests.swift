import XCTest
@testable import TwistgripRides

final class StoreRulesTests: XCTestCase {
    private func newer(_ a: String, than b: String) -> Bool { AppVersion(a)! > AppVersion(b)! }

    func testAVersionIsNewerByItsNumbersNotItsText() {
        XCTAssertTrue(newer("1.2.0", than: "1.1.0"))
        XCTAssertTrue(newer("1.10", than: "1.9.3"))
        XCTAssertTrue(newer("2", than: "1.99.99"))
        XCTAssertTrue(newer("1.1.1", than: "1.1"))
        XCTAssertFalse(newer("1.1", than: "1.1.0"))
        XCTAssertFalse(newer("1.1.0", than: "1.2"))
        XCTAssertEqual(AppVersion("1.2.0")?.text, "1.2")
        XCTAssertEqual(AppVersion("1.2.1")?.text, "1.2.1")
        XCTAssertNil(AppVersion("1.2 beta"))
        XCTAssertNil(AppVersion(""))
    }

    func testARatingIsAskedForRarelyAndOnlyAfterARide() {
        let now = Date(timeIntervalSince1970: 1_800_000_000), day = RatingRules.day
        let five = (1...5).map { now.addingTimeInterval(-Double($0) * 2 * day) }
        func due(saved: Date? = now.addingTimeInterval(-60), rides: [Date]? = nil, askedVersion: String? = nil, askedAt: Date? = nil) -> Bool {
            RatingRules.due(now: now, rideSaved: saved, rideStarts: rides ?? five, version: "1.2.0", askedVersion: askedVersion, askedAt: askedAt)
        }
        XCTAssertTrue(due())
        XCTAssertFalse(due(saved: nil), "no ride just now")
        XCTAssertFalse(due(saved: now.addingTimeInterval(-day)), "the ride was yesterday")
        XCTAssertFalse(due(rides: Array(five.dropLast())), "four rides are too few")
        XCTAssertFalse(due(rides: (1...9).map { now.addingTimeInterval(-Double($0) * day / 4) }), "used for two days")
        XCTAssertFalse(due(askedVersion: "1.2.0", askedAt: now.addingTimeInterval(-200 * day)), "asked on this version")
        XCTAssertFalse(due(askedVersion: "1.1.0", askedAt: now.addingTimeInterval(-89 * day)), "asked too recently")
        XCTAssertTrue(due(askedVersion: "1.1.0", askedAt: now.addingTimeInterval(-91 * day)))
    }
}
