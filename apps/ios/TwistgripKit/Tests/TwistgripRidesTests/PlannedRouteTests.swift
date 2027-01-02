import TwistgripProtocol
import XCTest
@testable import TwistgripRides

/// The same files and rides as Android's `PlannedRouteFlowTest`, on the demo's invented loop.
final class PlannedRouteTests: XCTestCase {
    /// Less its last stretch, so that the ends are apart.
    private let length = DemoRoute.lengthM - 1_500

    private func point(_ tag: String, _ m: Double, _ inside: String = "") -> String {
        let p = DemoRoute.at(m)
        return "<\(tag) lat=\"\(p.lat)\" lon=\"\(p.lon)\">\(inside)</\(tag)>"
    }

    private func gpx(_ turns: String, after: String = "") -> Data {
        let line = stride(from: 0.0, through: length, by: 20).map { point("trkpt", $0) }.joined()
        return Data(("<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:osmand=\"https://osmand.net\">"
            + "\(turns)<trk><name>Ghat  loop</name><trkseg>\(line)</trkseg></trk>\(after)</gpx>").utf8)
    }

    private var withTurns: Data {
        gpx("<rte>" + point("rtept", 0, "<desc>Straight on</desc>") + point("rtept", 1_000, "<extensions><osmand:turn>TL</osmand:turn></extensions>")
            + point("rtept", 2_500, "<desc>Turn slight right onto Lake Road</desc>") + "</rte>")
    }

    private func ride(_ f: inout RouteFollower, _ m: Double, north: Double = 0, accuracy: Double = 8) {
        let p = DemoRoute.at(m)
        f.place(p.lat + north / 111_320, p.lon, accuracyM: accuracy)
    }

    func testAFileWithTurnsIsFollowedToItsEnd() throws {
        let route = try Gpx.read(withTurns, fallbackName: "loop")
        XCTAssertEqual(route.name, "Ghat loop")
        XCTAssertEqual(route.turns.map(\.kind), [.left, .slightRight])
        var f = RouteFollower(route)
        f.lost()
        XCTAssertEqual(f.now, .waiting)
        ride(&f, 700); ride(&f, 760)
        guard case .on(let at, let left, let next?) = f.now else { return XCTFail("\(f.now)") }
        XCTAssertEqual(at.alongM, 760, accuracy: 15)
        XCTAssertEqual(left, length - 760, accuracy: 25)
        XCTAssertEqual(next.toM, 240, accuracy: 15)
        XCTAssertEqual(next.thenM, 1_500, accuracy: 25)
        XCTAssertEqual(next.turn.label, "Left")
        XCTAssertFalse(next.thenEnds)

        // A fix too poor to tell the road is passed over. One stray fix isn't leaving the route; two are.
        ride(&f, 800, north: 340, accuracy: 90)
        ride(&f, 800, north: 340)
        guard case .on = f.now else { return XCTFail("\(f.now)") }
        ride(&f, 820, north: 340)
        guard case .off = f.now else { return XCTFail("\(f.now)") }
        f.lost()
        guard case .noFix(.some) = f.now else { return XCTFail("\(f.now)") }

        // Back on the line past the first turn: the second is next, and the end after it.
        ride(&f, 1_200); ride(&f, 1_220)
        guard case .on(_, _, let second?) = f.now else { return XCTFail("\(f.now)") }
        XCTAssertEqual(second.turn.kind, .slightRight)
        XCTAssertTrue(second.thenEnds)
        for m in stride(from: 1_300, through: length, by: 100) { ride(&f, m) }
        ride(&f, length - 5)
        guard case .arrived = f.now else { return XCTFail("\(f.now)") }
        ride(&f, 100)
        guard case .arrived = f.now else { return XCTFail("\(f.now)") }
    }

    func testFromTheOtherEndLeftIsRight() throws {
        let back = try Gpx.read(withTurns, fallbackName: "loop").reversed()
        XCTAssertEqual(back.turns.map(\.kind), [.slightLeft, .right])
        XCTAssertEqual(back.turns[0].alongM, length - 2_500, accuracy: 25)
    }

    func testTheFormsTurnsComeIn() throws {
        func kinds(_ inside: [String]) throws -> [String] {
            let pts = inside.enumerated().map { point("wpt", 400 + Double($0.offset) * 300, $0.element) }
            return try Gpx.read(gpx("", after: pts.reversed().joined()), fallbackName: "x").turns.map(\.label)
        }
        XCTAssertEqual(try kinds(["<sym>Left</sym>", "<type>Slight-Right</type>", "<desc>Take a sharp left</desc>", "<name>Bear right</name>"]),
                       ["Left", "Slight right", "Sharp left", "Slight right"])
        XCTAssertEqual(try kinds(["<extensions><sign>-7</sign></extensions>", "<turn>RNDB3</turn>", "<cmt>At the roundabout, turn left</cmt>", "<desc>Make a U-turn</desc>"]),
                       ["Keep left", "Roundabout, exit 3", "Roundabout", "U-turn"])
        XCTAssertEqual(try kinds(["<name>Left Bank Cafe</name>", "<turn>C</turn>", "<sign>0</sign>"]), [])
    }

    func testFilesThatCantBeFollowedSayWhy() throws {
        func problem(_ d: Data) -> String? {
            do { _ = try Gpx.read(d, fallbackName: "x"); return nil } catch { return (error as? GpxProblem)?.words }
        }
        XCTAssertNil(problem(gpx("")))
        XCTAssertEqual(try Gpx.read(gpx(""), fallbackName: "x").turns, [])
        XCTAssertTrue(problem(Data("not a route".utf8))?.contains("may be damaged") ?? false)
        XCTAssertEqual(problem(Data("<html></html>".utf8)), "This isn't a GPX file.")
        XCTAssertEqual(problem(Data("<gpx></gpx>".utf8)), "There's no route in this file.")
        let places = [0.0, 1_800, 3_600].map { point("rtept", $0) }.joined()
        XCTAssertTrue(problem(Data("<gpx><rte>\(places)</rte></gpx>".utf8))?.contains("only has places") ?? false)
        let short = [0.0, 50, 100].map { point("trkpt", $0) }.joined()
        XCTAssertTrue(problem(Data("<gpx><trk><trkseg>\(short)</trkseg></trk></gpx>".utf8))?.contains("too short") ?? false)
        XCTAssertTrue(problem(Data(count: Gpx.maxBytes + 1))?.contains("too big") ?? false)
    }

    func testTheWayBackIsNamedFromWhereTheBikeIsHeading() throws {
        // North along a straight road, then off to its right: the road is to the left.
        let lats = (0...200).map { 12 + Double($0) * 0.0002 }
        var f = RouteFollower(PlannedRoute(name: "North", line: RouteLine(lats: lats, lons: lats.map { _ in 77.0 }), turns: []))
        f.place(12.010, 77, accuracyM: 8)
        f.place(12.011, 77, accuracyM: 8)
        f.place(12.0125, 77.003, accuracyM: 8)
        f.place(12.0135, 77.0031, accuracyM: 8)
        guard case .off(_, let off, let toward, _, _) = f.now else { return XCTFail("\(f.now)") }
        XCTAssertEqual(toward, .left)
        XCTAssertEqual(off, 337, accuracy: 5)
    }

    func testARoadRiddenTwiceIsMetInOrder() {
        // Out and back along one road: the same place is first 500 m in, and later 1,500 m in.
        let out = (0...100).map { 12 + Double($0) * 10 / 111_320 }
        let lats = out + out.reversed()
        var f = RouteFollower(PlannedRoute(name: "There and back", line: RouteLine(lats: lats, lons: lats.map { _ in 77.0 }), turns: []))
        for i in stride(from: 0, to: lats.count - 50, by: 5) {
            // A few metres either side, as GPS is.
            f.place(lats[i], 77 + (i % 10 == 0 ? 0.00004 : -0.00004), accuracyM: 5)
            XCTAssertEqual(f.now.at?.alongM ?? 0, Double(i) * 10, accuracy: 60)
        }
        XCTAssertEqual(f.now.at?.alongM ?? 0, 1_500, accuracy: 60)
    }

    /// What the bike's display is sent for a turn must match Android byte for byte.
    func testTurnFramesMatchKotlin() throws {
        let kinds: [String: RouteTurn.Kind] = ["left": .left, "right": .right, "sharpLeft": .sharpLeft, "sharpRight": .sharpRight, "slightLeft": .slightLeft,
                                               "slightRight": .slightRight, "keepLeft": .keepLeft, "keepRight": .keepRight, "uTurnLeft": .uTurnLeft,
                                               "uTurnRight": .uTurnRight, "roundabout": .roundabout]
        let repo = (0..<6).reduce(URL(fileURLWithPath: #filePath)) { u, _ in u.deletingLastPathComponent() }
        let text = try String(contentsOf: repo.appendingPathComponent("shared/protocol-fixtures/turns.txt"), encoding: .utf8)
        var seen = Set<String>()
        for line in text.split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: " ", maxSplits: 3)
            let want = p[3].split(separator: " ").compactMap { UInt8($0, radix: 16) }
            let name = String(p[0])
            seen.insert(name)
            if name == "off" { XCTAssertEqual(ClusterFrames.navOff, want); continue }
            XCTAssertTrue(name == "end" || kinds[name] != nil, name)
            XCTAssertEqual(TurnStep(distanceM: Int(p[1])!, turn: kinds[name], remainingM: Int(p[2])!).frame, want, String(line))
        }
        XCTAssertEqual(seen, Set(kinds.keys).union(["end", "off"]))
    }

    /// The bike shows a turn only while the phone does.
    func testTheBikeIsShownNothingOffTheRoute() throws {
        let route = try Gpx.read(withTurns, fallbackName: "x")
        var f = RouteFollower(route)
        XCTAssertNil(TurnStep(f.now, on: route))
        ride(&f, 100)
        let step = try XCTUnwrap(TurnStep(f.now, on: route))
        XCTAssertEqual(step.turn, .left)
        XCTAssertEqual(Double(step.distanceM), 900, accuracy: 15)
        ride(&f, 3_000)
        XCTAssertNil(try XCTUnwrap(TurnStep(f.now, on: route)).turn)
        f.lost()
        XCTAssertNil(TurnStep(f.now, on: route))
        ride(&f, 3_020)
        XCTAssertNotNil(TurnStep(f.now, on: route))
        for _ in 0..<2 { ride(&f, 3_040, north: 400) }
        XCTAssertNil(TurnStep(f.now, on: route))
    }
}
