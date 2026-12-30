import XCTest
@testable import TwistgripRides

/// The same riding and the same rupees as Android's `RunningCostsFlowTest`.
final class RunningCostTests: XCTestCase {
    private let utc = TimeZone(secondsFromGMT: 0)!
    private let today = CalendarDay(year: 2026, month: 12, day: 26)

    private func fill(_ daysAgo: Int, _ odo: Double?, full: Bool = true, litres: Double = 10) -> RunningCost.Fill {
        .init(date: today.adding(-daysAgo).at(hour: 12, in: utc), litres: litres, pricePerLitre: 100, odoKm: odo, full: full)
    }
    private func cost(_ fills: [RunningCost.Fill], _ spends: [Spend] = [], odo: Double?, kmpl: Double? = 30) -> RunningCost? {
        RunningCost(fills: fills, spends: spends, odoKm: odo, kmPerLitre: kmpl, perLitre: 100, today: today, in: utc)
    }

    func testServicesAndInsuranceJoinTheFuelInOneFigure() throws {
        // Three full tanks 300 km apart and 40 km since the last: 20 L burned from the pump, 1.33 L since.
        let fills = [fill(80, 10_000), fill(50, 10_300), fill(20, 10_600)]
        let tyres = Spend(kind: .tyres, rupees: 9_000, paid: today.adding(-200))
        var c = try XCTUnwrap(cost(fills, [tyres], odo: 10_640))
        XCTAssertTrue(c.ready)
        XCTAssertFalse(c.estimated)
        XCTAssertEqual(c.riddenKm, 640)
        XCTAssertEqual(c.since, today.adding(-80))
        XCTAssertEqual(c.perKm(try XCTUnwrap(c.spent)), 3.33, accuracy: 0.005, "the tyres were paid for before the count starts")

        let service = Spend(kind: .service, rupees: 1_200, paid: today)
        c = try XCTUnwrap(cost(fills, [tyres, service], odo: 10_640))
        XCTAssertEqual(c.perKm(try XCTUnwrap(c.spent)), 5.21, accuracy: 0.005)

        // A year's insurance from today is one day used so far, not the whole year.
        let policy = Spend(kind: .insurance, rupees: 365 * 64, paid: today, starts: today, months: 12)
        XCTAssertEqual(policy.counted(since: c.since, today: today), .init(rupees: 64, days: 1, ofDays: 365))
        c = try XCTUnwrap(cost(fills, [tyres, service, policy], odo: 10_640))
        XCTAssertEqual(try XCTUnwrap(c.spent), 3_397, accuracy: 0.5)
    }

    func testTheFigureWaitsForEnoughDistanceAndAPrice() throws {
        XCTAssertNil(cost([], odo: 12_000))
        XCTAssertNil(cost([fill(6, nil)], odo: 12_000), "nothing says where the count starts")
        let early = try XCTUnwrap(cost([fill(6, 12_000)], odo: 12_120))
        XCTAssertFalse(early.ready)
        XCTAssertTrue(early.fromFirstFill)
        XCTAssertEqual(early.riddenKm, 120)
        let far = try XCTUnwrap(cost([fill(6, 12_000)], odo: 12_900, kmpl: nil))
        XCTAssertNil(far.fuel, "no economy known, so nothing says what 900 km burned")
        XCTAssertFalse(far.ready)
        XCTAssertTrue(try XCTUnwrap(cost([fill(6, 12_000)], odo: 12_900)).estimated)
    }

    func testTheCountStartsAtTheFirstFullTank() throws {
        let c = try XCTUnwrap(cost([fill(90, 9_800, full: false), fill(80, 10_000), fill(60, nil, full: false, litres: 4), fill(20, 10_600)], odo: nil))
        XCTAssertFalse(c.fromFirstFill)
        XCTAssertEqual(c.riddenKm, 600, "with the bike never read, the last fill-up's odometer is the latest known")
        XCTAssertEqual(c.fuel, 1_400, "both fill-ups since, but not the tank the count started with")
    }

    func testAFillUpOffTheGaugeMakesTheFigureAnEstimate() throws {
        let spotted = RunningCost.Fill(date: today.adding(-50).at(hour: 12, in: utc), litres: 4, pricePerLitre: nil, odoKm: nil, full: false, auto: true)
        let c = try XCTUnwrap(cost([fill(80, 10_000), spotted, fill(20, 10_600)], odo: 10_600))
        XCTAssertEqual(c.fuel, 1_400, "with no price of its own it counts at today's")
        XCTAssertTrue(c.estimated)
        XCTAssertFalse(try XCTUnwrap(cost([fill(80, 10_000), fill(20, 10_600)], odo: 10_600)).estimated)
    }

    func testInsuranceCountsOnlyTheDaysItCovered() {
        let old = Spend(kind: .insurance, rupees: 3_650, paid: today.adding(-500), starts: today.adding(-400), months: 12)
        XCTAssertEqual(old.counted(since: nil, today: today).days, 365, "it ended, so no more than all of it")
        XCTAssertEqual(old.counted(since: today.adding(-10), today: today).days, 0, "it ended before the count starts")
        let next = Spend(kind: .insurance, rupees: 3_650, paid: today, starts: today.adding(5), months: 12)
        XCTAssertEqual(next.counted(since: nil, today: today).rupees, 0, "paid already, but not used yet")
        XCTAssertEqual(CalendarDay(year: 2027, month: 1, day: 31).adding(months: 1), CalendarDay(year: 2027, month: 2, day: 28))
    }

    func testTheFileHasAndroidsColumns() {
        let csv = SpendingFile.csv(
            fills: [(bike: "My RTR 310", fill: fill(1, 10_300)),
                    (bike: "My RTR 310", fill: .init(date: today.adding(-2).at(hour: 12, in: utc), litres: 6.5, pricePerLitre: nil, odoKm: nil, full: false,
                                                     fuel: "XP95", auto: true))],
            spends: [(bike: "My RTR 310", spend: Spend(kind: .service, rupees: 1_840, paid: today, note: "Second service, \"free\"")),
                     (bike: "", spend: Spend(kind: .insurance, rupees: 3_650, paid: today.adding(-3), starts: today, months: 12))], in: utc)
        XCTAssertEqual(csv.split(separator: "\n").map(String.init), [
            SpendingFile.header,
            "2026-12-23,,Insurance,3650.00,,,,,,2026-12-26,12",
            "2026-12-24,My RTR 310,Fuel,,XP95,6.50,,,from the gauge,,",
            "2026-12-25,My RTR 310,Fuel,1000.00,E20,10.00,100.00,10300.0,,,",
            "2026-12-26,My RTR 310,Service,1840.00,,,,,\"Second service, \"\"free\"\"\",,",
        ])
    }
}
