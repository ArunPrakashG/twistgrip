import XCTest
@testable import TwistgripRides

/// The same bike as Android's `HistoryReportFlowTest`.
final class BikeHistoryTests: XCTestCase {
    private let utc = TimeZone(secondsFromGMT: 0)!
    private let today = CalendarDay(year: 2026, month: 12, day: 26)

    private func read(_ daysAgo: Int, _ km: Double, hour: Int = 9) -> BikeHistory.Reading {
        .init(at: today.adding(-daysAgo).at(hour: hour, in: utc), km: km)
    }
    private func fill(_ daysAgo: Int, _ km: Double?, auto: Bool = false) -> PumpMileage.Fill {
        .init(date: today.adding(-daysAgo).at(hour: 12, in: utc), litres: 10, odoKm: km, full: true, auto: auto)
    }
    private func history(_ readings: [BikeHistory.Reading], _ fills: [PumpMileage.Fill] = [], _ spends: [Spend] = [],
                         last: BikeHistory.Reading? = nil) -> BikeHistory {
        BikeHistory(bike: "TVS Apache RTR 310", owner: " Rider ", readings: readings, fills: fills, spends: spends, lastService: last, in: utc)
    }

    func testItSaysWhatTheBikeSaidAndWhatTheOwnerTyped() throws {
        // Rides at 7,794 to 7,820 km and at 8,400 km, a 31 day gap, and three full tanks.
        let h = history([read(49, 8_380), read(49, 8_400, hour: 10), read(80, 7_794), read(80, 7_820, hour: 10)],
                        [fill(48, 8_400), fill(30, 8_700), fill(10, 9_000)],
                        [Spend(kind: .service, rupees: 2_350, paid: today.adding(-10), note: "Second service"),
                         Spend(kind: .tyres, rupees: 9_100, paid: today.adding(-20)),
                         Spend(kind: .insurance, rupees: 3_650, paid: today.adding(-20), months: 12),
                         Spend(kind: .other, rupees: 640, paid: today.adding(-20))])
        XCTAssertEqual(h.readings.map(\.km), [7_794, 7_820, 8_380, 8_400, 8_400, 8_700, 9_000])
        XCTAssertEqual(h.longestGapDays, 31)
        XCTAssertTrue(h.drops.isEmpty)
        XCTAssertEqual(h.services, [.init(day: today.adding(-10), km: 9_000, what: "Second service")])
        XCTAssertEqual(try XCTUnwrap(h.kmPerLitre), 30, accuracy: 0.01)
        XCTAssertEqual(h.economyKm, 600)
        XCTAssertEqual(h.fillUps, 2)
        XCTAssertEqual(h.spending.map(\.kind), [.tyres], "never insurance")
        XCTAssertEqual(h.owner, "Rider")
    }

    func testAnOdometerThatWentDownIsSaid() {
        let h = history([read(30, 9_000), read(20, 8_999.9), read(10, 1_200), read(1, 1_300)])
        XCTAssertEqual(h.drops, [read(10, 1_200)], "a tenth is the bike's own rounding")
    }

    func testTheServiceReminderAndTheExpenseAreOneService() {
        let paid = Spend(kind: .service, rupees: 2_350, paid: today.adding(-10))
        XCTAssertEqual(history([], [], [paid], last: read(10, 8_950)).services, [.init(day: today.adding(-10), km: 8_950, what: "Service")])
        XCTAssertEqual(history([], [], [paid], last: read(3, 9_100)).services.map(\.km), [9_100, nil], "the newest first")
    }

    func testLitresOffTheGaugeAreNotTheOwners() {
        XCTAssertNil(history([], [fill(48, 8_400), fill(30, 8_700, auto: true)]).kmPerLitre)
    }

    func testANameAloneIsNoReport() {
        var pick = ReportChoice()
        pick.name = true
        XCTAssertFalse(pick.says(history([])))
        XCTAssertTrue(pick.says(history([read(1, 100)])))
        XCTAssertFalse(pick.says(history([], [], [Spend(kind: .tyres, rupees: 9_100, paid: today)])), "the amounts start off")
        pick.spending = true
        XCTAssertTrue(pick.says(history([], [], [Spend(kind: .tyres, rupees: 9_100, paid: today)])))
    }
}
