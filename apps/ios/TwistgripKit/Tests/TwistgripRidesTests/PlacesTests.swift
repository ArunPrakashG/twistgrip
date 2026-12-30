import XCTest
@testable import TwistgripRides

/// Rides named by where they went, with the town list both apps ship and the routes of Android's `RidePlacesFlowTest`.
final class PlacesTests: XCTestCase {
    private static let places: Places = {
        var root = URL(fileURLWithPath: #filePath)
        for _ in 0..<6 { root.deleteLastPathComponent() }
        return Places(try! Data(contentsOf: root.appendingPathComponent("apps/android/app/src/main/assets/places/places.tsv")))
    }()

    private let thrissur = Fix(lat: 10.51667, lon: 76.21667)
    private let palakkad = Fix(lat: 10.77319, lon: 76.65366)
    private let munnar = Fix(lat: 10.08818, lon: 77.06239)
    private let hills = Fix(lat: 10.2, lon: 77.05)
    private let sea = Fix(lat: 10.0, lon: 70.0)

    private func title(_ stops: Fix...) -> String? {
        var route: [Fix] = []
        for (a, b) in zip(stops, stops.dropFirst()) {
            let lat = (b.lat - a.lat) / 20, lon = (b.lon - a.lon) / 20
            for i in 0..<20 { route.append(Fix(lat: a.lat + lat * Double(i), lon: a.lon + lon * Double(i))) }
        }
        return Self.places.title(route + [stops.last!])
    }

    func testARideIsNamedByItsTowns() {
        XCTAssertEqual(title(thrissur, palakkad), "Thrissur → Palakkad")
        XCTAssertEqual(title(thrissur, palakkad, thrissur), "Thrissur to Palakkad and back")
        XCTAssertEqual(title(thrissur, Fix(lat: thrissur.lat - 0.01, lon: thrissur.lon)), "Around Thrissur")
    }

    func testFarFromATownItSaysHowFar() {
        XCTAssertEqual(title(thrissur, hills), "Thrissur → 13 km north of Munnar")
        XCTAssertEqual(title(thrissur, hills, thrissur), "Thrissur to 13 km north of Munnar and back")
        XCTAssertEqual(title(munnar, hills, munnar), "13 km north of Munnar and back")
        XCTAssertEqual(title(hills, Fix(lat: hills.lat + 0.01, lon: hills.lon)), "13 km north of Munnar")
        // The nearest town is well over 60 km away: no name is better than a wrong one.
        XCTAssertNil(title(sea, Fix(lat: 10.1, lon: 70.0)))
        XCTAssertEqual(title(sea, thrissur), "To Thrissur")
        XCTAssertEqual(title(thrissur, sea), "From Thrissur")
        XCTAssertNil(Self.places.title([]))
    }

    /// South of the equator and west of Greenwich the numbers in the file have a minus.
    func testTheListIsReadOnBothSidesOfTheEquator() {
        XCTAssertEqual(Self.places.at(Fix(lat: -53.78773, lon: -67.70971)).name, "Rio Grande")
        XCTAssertEqual(Self.places.at(Fix(lat: 12.29791, lon: 76.63925)).name, "Mysuru")
    }

    func testABrokenLineIsLeftOut() {
        let p = Places(Data("\nNowhere\n\t1\t2\nHere\t1000000\t7600000\nHalf\t1000001\n".utf8))
        XCTAssertEqual(p.at(Fix(lat: 10, lon: 76)).name, "Here")
        XCTAssertNil(Places(Data()).at(Fix(lat: 10, lon: 76)).label)
    }
}
