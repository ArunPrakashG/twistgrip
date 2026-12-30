import XCTest
import TwistgripGroups
@testable import TwistgripRides

/// The rider score, held to the same figures as Android and the server: all three read the made-up ride in
/// `services/api/spec/vectors/score-1.tgs`.
final class RiderScoreTests: XCTestCase {
    static let vectors = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../../../services/api/spec/vectors")

    struct Figures: Decodable, Equatable {
        let moving_s, hard_brakes: Int
        let smooth, throttle, anticipation, steady, gear_fit, eco, stop_smooth, grip: Int?
    }

    func sharedRide() throws -> [InsightSample] {
        let blob = try XCTUnwrap(RideBlob.decode(Data(contentsOf: Self.vectors.appendingPathComponent("score-1.tgs"))))
        return blob.map {
            InsightSample(t: Double($0.tMs - blob[0].tMs) / 1000, speedKmh: $0.speedKmh, rpm: $0.rpm, gear: $0.gear, throttlePct: $0.throttlePct, brake: $0.brake)
        }
    }

    func testTheSharedRideScoresTheSameAsOnAndroid() throws {
        let list = try sharedRide()
        let m = RiderMetrics.of(list, km: 30)
        let want = try JSONDecoder().decode(Figures.self, from: Data(contentsOf: Self.vectors.appendingPathComponent("score-1.json")))
        XCTAssertEqual(want, Figures(moving_s: m.movingS, hard_brakes: m.hardBrakes, smooth: m.smooth, throttle: m.throttle, anticipation: m.anticipation,
                                     steady: m.steady, gear_fit: m.gearFit, eco: m.eco, stop_smooth: m.stopSmooth, grip: m.grip))
        // (69·25 + 64·10 + 100·15 + 65·15 + 92·15 + 66·20 + 89·10) / 110 = 76.6, less 2 hard stops in 30 km, 10 points.
        XCTAssertEqual(m.overall, 67)
        XCTAssertEqual(RiderMetrics.combine([m, m])?.overall, 67, "twice the same riding is the same score")
    }

    struct Efficiency: Decodable { let moving_s, hard_brakes, five_rides_350_km: Int; let parts: [String: Int] }

    func testTheEfficiencyScoreIsTheSameAsOnAndroidAndTheServer() throws {
        let want = try JSONDecoder().decode(Efficiency.self, from: Data(contentsOf: Self.vectors.appendingPathComponent("score-1.efficiency.json")))
        let list = try sharedRide()
        let ride = EfficiencyScore.parts(list, EfficiencyScore.limits("rtr310"))
        XCTAssertEqual(ride, .init(parts: want.parts, movingS: want.moving_s, hardBrakes: want.hard_brakes))
        let five = Array(repeating: ride, count: 5)
        XCTAssertEqual(EfficiencyScore.overall(five, km: 350)?.score, want.five_rides_350_km)
        XCTAssertEqual(EfficiencyScore.Part.allCases.reduce(0) { $0 + $1.weight }, 100)

        // A scooter sends no gear, throttle or brake: what is left is judged, and nothing is made up for the rest.
        let scooter = EfficiencyScore.parts(list.map { InsightSample(t: $0.t, speedKmh: $0.speedKmh, rpm: $0.rpm, gear: nil, throttlePct: nil, brake: nil) }, EfficiencyScore.limits("ntorq"))
        XCTAssertEqual(Set(scooter.parts.keys), ["eco", "smooth", "steady"])
        XCTAssertNotNil(EfficiencyScore.overall([scooter], km: 350))
        XCTAssertFalse(EfficiencyScore.limits("ntorq").tested)

        // Under a minute of riding has no parts, and no score.
        let short = EfficiencyScore.parts(Array(list.prefix(40)), EfficiencyScore.limits(nil))
        XCTAssertTrue(short.parts.isEmpty)
        XCTAssertNil(EfficiencyScore.overall([short], km: 350))
        XCTAssertFalse(EfficiencyScore.enoughRiding(km: 299, rides: 9))
        XCTAssertFalse(EfficiencyScore.enoughRiding(km: 900, rides: 4))
        XCTAssertTrue(EfficiencyScore.enoughRiding(km: 300, rides: 5))
    }

    func sample(_ i: Int, _ kmh: Int, _ rpm: Int = 5_000, throttle: Int = 25, gear: Int = 6, brake: Bool = false) -> InsightSample {
        InsightSample(t: Double(i), speedKmh: kmh, rpm: rpm, gear: gear, throttlePct: throttle, brake: brake)
    }

    /// The figures Android's `ScoreVectorFlowTest` has for the same riding.
    func testANewCruisingSpeedIsStillASteadyCruise() {
        func steady(_ kmh: (Int) -> Int) -> Int? { RiderMetrics.of((0..<600).map { sample($0, kmh($0)) }, km: 10).steady }
        XCTAssertEqual(steady { _ in 60 }, 100)
        XCTAssertEqual(steady { $0 < 300 ? 60 : 70 }, 96)
        XCTAssertEqual(steady { $0 < 300 ? 60 : 90 }, 90)
        XCTAssertEqual(steady { 60 + 20 * abs($0 % 60 - 30) / 30 }, 43)
        XCTAssertEqual(steady { 60 + 20 * abs($0 % 120 - 60) / 60 }, 57)
    }

    func testHardStopsAndTheirDistance() {
        // A minute at 50 km/h, then a stop losing `step` km/h a second.
        func stop(_ step: Int, brake: Bool = true) -> [InsightSample] {
            (0..<60).map { sample($0, 50) } + (1...5).map { sample(59 + $0, max(0, 50 - $0 * step), 2_000, throttle: 0, gear: 2, brake: brake) }
        }
        XCTAssertEqual(Braking.detect(stop(12)).map(\.level), [.firm])
        XCTAssertEqual(Braking.detect(stop(18)).map(\.level), [.hard])
        XCTAssertEqual(Braking.detect(stop(26)).map(\.level), [.panic])
        XCTAssertTrue(Braking.detect(stop(12, brake: false)).isEmpty, "0.34 g without the brake switch isn't a stop")
        let hard = Braking.stops(stop(18))
        XCTAssertEqual(hard.count, 1)
        XCTAssertEqual(hard[0].idealM, Braking.idealM(hard[0].fromKmh))
        XCTAssertEqual(Braking.idealM(50), 12.3, accuracy: 0.1)
        XCTAssertTrue(Braking.stops(stop(6)).isEmpty, "slowed to 20, never stopped")
        // One bad reading is not a stop.
        XCTAssertTrue(Braking.detect((0..<60).map { sample($0, $0 == 30 ? 10 : 50, brake: true) }).isEmpty)
    }

    func testRollOffAndEconomyBySpeed() {
        // Shut three seconds before the brake; straight from throttle to brake; the sensor's shut reading is 6, not 0.
        let throttle = [30, 30, 6, 6, 6, 6, 30, 30, 6]
        let brake = [false, false, false, false, false, true, false, false, true]
        XCTAssertEqual(InsightMath.rollOffs(zip(throttle, brake).enumerated().map { sample($0.offset, 60, throttle: $0.element.0, brake: $0.element.1) }), [3, 0])

        // An hour at 55 km/h, a gauge point every 5 minutes. The first step only starts the count, then five pairs of points.
        let ride = (0...3_600).map { InsightSample(t: Double($0), speedKmh: 55, rpm: 5_000, gear: 6, throttlePct: 20, brake: false, fuelPct: 80 - $0 / 300, odoKm: 1_000 + Double($0) * 55 / 3_600) }
        let bands = InsightMath.economy([ride], litresPerPoint: 0.11)
        XCTAssertEqual(bands.map(\.fromKmh), [50])
        XCTAssertEqual(bands[0].stretches, 5)
        XCTAssertEqual(bands[0].kmPerLitre, 55.0 / 12 / 0.11, accuracy: 0.1)
        XCTAssertTrue(InsightMath.economy([ride.map { InsightSample(t: $0.t, speedKmh: 55, rpm: nil, gear: nil, throttlePct: nil, brake: nil) }], litresPerPoint: 0.11).isEmpty)
    }
}
