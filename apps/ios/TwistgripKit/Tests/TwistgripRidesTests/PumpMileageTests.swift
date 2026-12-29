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
}
