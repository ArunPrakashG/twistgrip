import XCTest
@testable import TwistgripRides

/// Rides to a made-up place, and what the app may say about where the bike was left.
final class ParkedSpotTests: XCTestCase {
    /// A second each: ten at 36 km/h (10 m a second) going north, then `after`.
    private func ride(_ after: [(kmh: Int, fix: Bool)]) -> [ParkedSpot.Point] {
        let way = Array(repeating: (kmh: 36, fix: true), count: 10) + after
        return way.enumerated().map { i, p in
            .init(t: Double(i), speedKmh: p.kmh, lat: p.fix ? 10 + Double(i) / 10_000 : nil, lon: p.fix ? 20 : nil)
        }
    }

    func testARideThatEndsWithGpsLeavesTheBikeAtItsLastFix() throws {
        let s = try XCTUnwrap(ParkedSpot(ride([(10, true), (0, true), (0, true)])))
        XCTAssertEqual(s.t, 12)
        XCTAssertEqual(s.lat, 10.0012, accuracy: 1e-9)
        XCTAssertEqual(s.riddenAfterM, 0)
        XCTAssertTrue(s.exact)
        XCTAssertEqual(ParkedSpot([.init(t: 0, speedKmh: 0, lat: 10.5, lon: 20.25)])?.shareText,
                       "My bike is here: https://www.openstreetmap.org/?mlat=10.5&mlon=20.25#map=18/10.5/20.25")
    }

    func testStandingWithoutAFixIsStillTheSameSpot() throws {
        // The last few metres under a roof, then two minutes standing there.
        let s = try XCTUnwrap(ParkedSpot(ride([(18, false), (0, false)] + Array(repeating: (0, false), count: 120))))
        XCTAssertEqual(s.t, 9)
        XCTAssertEqual(s.riddenAfterM, 15, accuracy: 0.01)
        XCTAssertTrue(s.exact)
    }

    func testABikeThatRodeOnWithoutGpsIsNotAtItsLastFix() throws {
        let s = try XCTUnwrap(ParkedSpot(ride(Array(repeating: (36, false), count: 30) + [(0, false)])))
        XCTAssertEqual(s.riddenAfterM, 310, accuracy: 0.01)
        XCTAssertFalse(s.exact)
        // The readings stopped for a minute on the way: those metres count too.
        let gap = try XCTUnwrap(ParkedSpot([.init(t: 0, speedKmh: 36, lat: 10, lon: 20), .init(t: 60, speedKmh: 0, lat: nil, lon: nil)]))
        XCTAssertEqual(gap.riddenAfterM, 600, accuracy: 0.01)
    }

    func testARideWithNoFixSaysNothing() {
        XCTAssertNil(ParkedSpot([]))
        XCTAssertNil(ParkedSpot([.init(t: 0, speedKmh: 30, lat: nil, lon: nil), .init(t: 1, speedKmh: 0, lat: nil, lon: nil)]))
    }
}
