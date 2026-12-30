import XCTest
@testable import TwistgripRides

final class PumpMileageTests: XCTestCase {
    private func fill(_ day: Int, _ litres: Double, _ odo: Double?, full: Bool = true) -> PumpMileage.Fill {
        .init(date: Date(timeIntervalSince1970: Double(day) * 86_400), litres: litres, odoKm: odo, full: full)
    }

    func testMileageRunsFromOneFullTankToTheNext() throws {
        XCTAssertNil(PumpMileage.kmPerLitre([]))
        XCTAssertNil(PumpMileage.kmPerLitre([fill(1, 5, 1000)]), "one full tank starts a stretch, it doesn't end one")
        XCTAssertNil(PumpMileage.kmPerLitre([fill(1, 5, 1000), fill(2, 5, 1000)]), "no distance between them")
        // Given out of order. The part fill's litres and the full tank with no odometer count towards the next full one.
        let fills = [fill(9, 3, 1240), fill(1, 5, 1000), fill(4, 1, nil, full: false), fill(6, 1, nil)]
        XCTAssertEqual(try XCTUnwrap(PumpMileage.kmPerLitre(fills)), 48, accuracy: 0.001)
    }

    func testEachFuelIsJudgedOnItsOwnTanks() throws {
        // Android's `FuelTypesFlowTest`: three tanks of E20 at 30 km/l, then three of XP95 at 33.
        let went = ["E20", "E20", "E20", "XP95", "XP95", "XP95", "XP95"]
        var odo = 10_000.0
        var fills: [PumpMileage.Fill] = []
        for (i, fuel) in went.enumerated() {
            if i > 0 { odo += went[i - 1] == "E20" ? 300 : 330 }
            fills.append(.init(date: Date(timeIntervalSince1970: Double(i) * 86_400), litres: 10, odoKm: odo, full: true, fuel: fuel))
        }
        let by = PumpMileage.byFuel(PumpMileage.legs(fills))
        XCTAssertEqual(by.map(\.fuel), ["E20", "XP95"])
        XCTAssertEqual(by.map(\.tanks), [3, 3])
        XCTAssertEqual(by.map(\.km), [900, 990])
        XCTAssertEqual(by[0].kmPerLitre, 30, accuracy: 0.001)
        XCTAssertEqual(by[1].kmPerLitre, 33, accuracy: 0.001)

        // A splash of another fuel in between, and nobody can say which one those kilometres were on.
        let mixed = PumpMileage.legs([fills[0], .init(date: fills[0].date.addingTimeInterval(60), litres: 2, odoKm: nil, full: false, fuel: "XP95"), fills[1]])
        XCTAssertEqual(mixed.map(\.fuel), [nil])
        XCTAssertEqual(mixed.map(\.fills), [2])
    }

    func testLitresReadOffTheGaugeAreNoMileage() {
        let spotted = PumpMileage.Fill(date: Date(timeIntervalSince1970: 2 * 86_400), litres: 6.5, odoKm: 1_200, full: true, auto: true)
        XCTAssertEqual(PumpMileage.legs([fill(1, 5, 1_000), spotted]).map(\.measured), [false])
        XCTAssertNil(PumpMileage.kmPerLitre([fill(1, 5, 1_000), spotted]))
    }
}
