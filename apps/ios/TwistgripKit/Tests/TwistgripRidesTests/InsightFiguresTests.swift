import XCTest
@testable import TwistgripRides

/// The eight newer insight figures, from the made-up riding in the open sea that Android's `InsightsFiguresFlowTest` has,
/// held to the same answers.
final class InsightFiguresTests: XCTestCase {
    enum Way { case north, east }
    typealias One = (start: Date, km: Double, points: Int?, samples: [InsightSample])

    /// One degree north on the Greenwich meridian, where the clock's noon is about the sun's.
    static let utc: Calendar = { var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!; return c }()
    func at(_ month: Int, _ day: Int, _ hour: Int) -> Date {
        Self.utc.date(from: DateComponents(year: 2026, month: month, day: day, hour: hour))!
    }

    /// Made-up noise that is the same every run.
    struct Noise {
        var state: UInt64 = 7
        mutating func uniform() -> Double {
            state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return (Double(state >> 11) + 0.5) / Double(1 << 53)
        }
        mutating func gaussian() -> Double { (-2 * log(uniform())).squareRoot() * cos(2 * .pi * uniform()) }
    }
    var noise = Noise()

    /// A reading every 1.2 seconds. In town, 150 seconds at 32 km/h and then 50 at a red light; on the open road, 64 km/h
    /// held steady in the first hour and less so later. The GPS is a few metres off, both ways and in height.
    func ride(_ start: Date, _ minutes: Double, town: Bool, points: Int?, way: Way? = .north, turnAtKm: Double = 1e9, startRaw: Int = 55, shiftRpm: Int = 5_000,
              height: ((Double) -> Double)? = { _ in 50 }, silent: Bool = false, speed: (Int, Int) -> Int = { _, v in v },
              raw: (Int, Int) -> Int = { _, r in r }, alt: (Int, Double) -> Double = { _, h in h }) -> One {
        let n = Int(minutes * 50)
        var km = 0.0, drift = 0.0, out: [InsightSample] = []
        for i in 0...n {
            let s = Double(i) * 1.2, k = Int(s.truncatingRemainder(dividingBy: 200))
            var v = 64
            if town { v = k < 10 ? 3 * k + 2 : k < 145 ? 32 : k < 150 ? 6 * (150 - k) : 0 }
            else if s < 3_600, (150...180).contains(s.truncatingRemainder(dividingBy: 300)) { v = 60 }
            else if s >= 3_600, i % 4 == 0 { v = 66 }
            let gear = v == 0 ? 0 : town ? (k < 4 ? 1 : k < 8 ? 2 : 3) : v == 60 ? 5 : 6
            let rpm = v == 0 ? 1_500 : town ? ((2...3).contains(k) || (6...7).contains(k) ? shiftRpm : 3_500) : v == 60 ? shiftRpm : 4_500
            let along = km <= turnAtKm ? km : 2 * turnAtKm - km
            drift = drift * 0.97 + noise.gaussian()
            let off = noise.gaussian() * 5 / 111_320
            let throttle = v == 0 || (town && (145...150).contains(k)) ? 0 : town ? 10 : 15
            out.append(InsightSample(
                t: s, speedKmh: speed(i, v), rpm: silent ? nil : rpm, gear: silent ? nil : gear, throttlePct: silent ? nil : throttle,
                brake: silent ? nil : town && (146...149).contains(k), fuelPct: points.map { 90 - $0 * i / n }, odoKm: silent ? nil : 20_000 + km,
                lat: way.map { 1 + off + ($0 == .north ? along / 111.32 : 0) },
                lon: way.map { 1e-9 + off + ($0 == .east ? along / 111.32 / cos(.pi / 180) : 0) },
                altM: height.map { alt(i, $0(km) + drift) }, engineTempRaw: silent ? nil : raw(i, min(115, startRaw + Int(s / 12)))))
            km += Double(v) * 1.2 / 3_600
        }
        return (start, km, points, out)
    }

    func earlierMonths() -> [One] {
        [1, 2, 4, 5].flatMap { m in (0..<2).map { ride(at(m, 5 + $0 * 9, 9), 104, town: false, points: 25) } }
    }

    func june() -> [One] {
        var out = (1...6).map { ride(at(6, $0, 8), 12, town: true, points: 2, shiftRpm: 7_000) }
        // Home before the engine was warm, and once with a temperature byte that can't be right.
        out += (7...10).map { d in ride(at(6, d, 8), 5.5, town: true, points: 1, shiftRpm: 7_000, raw: { i, r in d == 8 && i == 100 ? 250 : r }) }
        out.append(ride(at(6, 12, 14), 150, town: false, points: 34, height: { km in
            50 + 300 * min(max((km - 20) / 30, 0), 1) - 300 * min(max((km - 100) / 30, 0), 1)
        }))
        out.append(ride(at(6, 13, 14), 150, town: false, points: 34, alt: { i, h in (2_000...2_030).contains(i) ? 480 : h }))
        out.append(ride(at(6, 14, 14), 150, town: false, points: 34, way: .east))
        // After dark: out along the same road and back, with twelve minutes at a stall, key on, and no heights or fuel.
        out.append(ride(at(6, 15, 20), 90, town: false, points: nil, way: .east, turnAtKm: 50, startRaw: 100, height: nil, speed: { i, v in (1_000...1_600).contains(i) ? 0 : v }))
        return out
    }

    func figures(_ rides: [One], earlier: [Int] = []) -> InsightFigures<Date> {
        InsightFigures(rides.map { FigureRide(id: $0.start, start: $0.start, km: $0.km, fuelUsedPct: $0.points, figures: RideFigures(start: $0.start, samples: $0.samples, calendar: Self.utc)) },
                       earlier: earlier, litresPerPoint: 0.11)
    }

    func waits<T>(_ f: Figure<T>, _ need: Need, _ have: Int, line: UInt = #line) {
        guard case .notYet(let n, let h, _) = f else { return XCTFail("known", line: line) }
        XCTAssertEqual(n, need, line: line)
        XCTAssertEqual(h, have, line: line)
    }

    func testEachFigureSaysWhatTheRidingWas() throws {
        let rides = june(), f = figures(rides)

        // 22 red lights of 50 seconds. The stall isn't traffic, and neither is anything before setting off.
        let standing = try XCTUnwrap(f.standing.value)
        XCTAssertEqual(standing.stops, 22)
        XCTAssertEqual(standing.standingS, 1_100, accuracy: 45)
        XCTAssertEqual(standing.worst?.hour, 8)
        XCTAssertEqual(Double(standing.worst?.pct ?? 0), 20, accuracy: 2)
        XCTAssertNil(standing.byHour[12].pct, "nobody rode at noon")

        // 55 at the start and 115 once settled, five a minute: warm, at 105, after ten minutes.
        let cold = try XCTUnwrap(f.cold.value)
        XCTAssertEqual(cold.starts, 13, "the six, the four and the three")
        XCTAssertEqual(cold.endedCold, 4)
        XCTAssertEqual(try XCTUnwrap(cold.minutesToWarm), 10, accuracy: 0.2)
        XCTAssertEqual(cold.topRpm, 7_000)
        XCTAssertTrue(cold.highRevS > 0 && cold.highRevS < cold.coldS / 4)
        XCTAssertEqual(cold.warmed.last?.share, 1)
        XCTAssertLessThan(try XCTUnwrap(cold.gaveUp.last).share, 1)

        // One hill. The GPS wandering by its few metres climbs nothing, nor does the height it got wrong.
        let hills = try XCTUnwrap(f.hills.value)
        XCTAssertEqual(Double(hills.climbM), 300, accuracy: 25)
        XCTAssertEqual(Double(hills.descentM), 300, accuracy: 25)
        XCTAssertEqual(hills.highest?.rideID, at(6, 12, 14))
        // The climb may count one small dip twice, never more.
        XCTAssertEqual(Double(hills.highest?.aboveLowestM ?? 0), Double(hills.climbM), accuracy: RideFigures.hillM)
        XCTAssertEqual(hills.km, rides.dropLast().reduce(0) { $0 + $1.km }, accuracy: 13)

        // The later hours are rougher than the first at the same speed; the evening went half an hour into its second.
        let held = try XCTUnwrap(f.holding.value)
        XCTAssertEqual(held.map(\.hour), [2, 3])
        XCTAssertEqual(held.map(\.rides), [4, 3])
        for h in held { XCTAssertLessThan(h.smooth, h.firstHour - 5) }

        let fuel = try XCTUnwrap(f.fuel.value)
        XCTAssertEqual(fuel.litres, 118 * 0.11, accuracy: 0.01)
        XCTAssertEqual(fuel.town.litres + fuel.open.litres, fuel.litres, accuracy: 0.01)
        XCTAssertLessThan(try XCTUnwrap(fuel.town.kmPerLitre), try XCTUnwrap(fuel.open.kmPerLitre))
        XCTAssertGreaterThanOrEqual(fuel.highRevFuelPct, fuel.highRevTimePct)
        XCTAssertEqual(fuel.short?.rides, 10)

        let night = try XCTUnwrap(f.night.value)
        XCTAssertEqual(night.darkS, 90 * 60, accuracy: 5)
        XCTAssertEqual(Double(night.pct), night.darkS * 100 / night.placedS, accuracy: 0.5)
    }

    func testRoadsAreNewOnce() throws {
        let before = earlierMonths(), month = june()
        var map = RoadMap()
        func add(_ r: One) -> RoadMap.Found { map.add(r.samples.compactMap { s in s.lat.flatMap { lat in s.lon.map { Fix(lat: lat, lon: $0) } } }) }
        let earlier = before.map(add), now = month.map { (id: $0.start, found: add($0)) }
        // North as far as May went is known, the rest of it is new once, and so is the road east.
        let roads = try XCTUnwrap(NewRoads.of(now, earlier: earlier).value)
        XCTAssertEqual(roads.newKm, 160.0 - 111 + 160, accuracy: 6)
        XCTAssertEqual(roads.routedKm, month.reduce(0) { $0 + $1.km }, accuracy: 15)
        XCTAssertEqual(Set(roads.byRide.map(\.id)), [at(6, 12, 14), at(6, 14, 14)])
        waits(NewRoads.of(now, earlier: []), .earlierKm, 0)

        let east = month[12], found = now[12].found
        let line = east.samples.map { Fix(lat: $0.lat!, lon: $0.lon!) }
        let sketch = try XCTUnwrap(RoadMap.sketch(line, newAt: found.newAt))
        XCTAssertGreaterThan(sketch.widthM, 150_000)
        let longest = try XCTUnwrap(sketch.parts.max { $0.points.count < $1.points.count })
        XCTAssertTrue(longest.new)
        let kept = try JSONDecoder().decode(RoadMap.self, from: JSONEncoder().encode(map))
        XCTAssertEqual(kept, map)
    }

    func testTooLittleRidingSaysWhatIsMissing() {
        let one = figures([ride(at(6, 1, 8), 5.5, town: true, points: 1)])
        waits(one.standing, .minutes, 5)
        waits(one.cold, .longRides, 0)
        waits(one.hills, .kmWithHeight, 2)
        waits(one.holding, .ridesPastAnHour, 0)
        waits(one.fuel, .gaugePoints, 1)
        waits(one.night, .minutesPlaced, 5)

        // Three hours of a bike that sends its speed and nothing else.
        let bare = figures((2...4).map { ride(at(6, $0, 10), 65, town: false, points: nil, way: nil, height: nil, silent: true) })
        XCTAssertEqual(bare.standing.value?.pct, 0)
        waits(bare.cold, .longRides, 0)
        waits(bare.hills, .kmWithHeight, 0)
        waits(bare.fuel, .gaugePoints, 0)
        waits(bare.night, .minutesPlaced, 0)
    }

    func testOlderRidesSayWhatWarmIs() throws {
        let short = (1...5).map { ride(at(6, $0, 8), 5.5, town: true, points: 1) }
        waits(figures(short).cold, .longRides, 0)
        let cold = try XCTUnwrap(figures(short, earlier: [115, 115, 115]).cold.value)
        XCTAssertEqual(cold.endedCold, 5)
        XCTAssertNil(cold.minutesToWarm)
    }

    func testThisMonthAgainstTheUsual() throws {
        let trend = try XCTUnwrap(Trend.of([40, 41, nil, 39, 40, 46]).value)
        XCTAssertEqual(trend.usual.middle, 40)
        XCTAssertEqual(trend.change, .higher)
        XCTAssertEqual(Trend.of([40, 41, 39, 43]).value?.change, .asUsual)
        XCTAssertEqual(Trend.of([40, 41, 39, 35]).value?.change, .lower)
        waits(Trend.of([40, 41, 39, nil]), .thisMonth, 0)
        waits(Trend.of([nil, 41, 39, 40]), .earlierMonths, 2)
    }

    /// Sunrise and sunset in New Delhi on 21 June 2026: about 05:24 and 19:22 local time.
    func testTheSunIsUpByDay() {
        func up(_ hour: Int, _ minute: Int) -> Bool {
            Sun.isUp(Self.utc.date(from: DateComponents(year: 2026, month: 6, day: 21, hour: hour, minute: minute))!.addingTimeInterval(-5.5 * 3_600), lat: 28.61, lon: 77.21)
        }
        XCTAssertFalse(up(5, 15)); XCTAssertTrue(up(5, 33)); XCTAssertTrue(up(19, 13)); XCTAssertFalse(up(19, 31))
    }

    func testARidesFiguresCanBeKept() throws {
        let r = june()[10], f = RideFigures(start: r.start, samples: r.samples, calendar: Self.utc)
        XCTAssertEqual(try JSONDecoder().decode(RideFigures.self, from: JSONEncoder().encode(f)), f)
    }
}
