import Foundation

/// A place on a ride's route.
public struct Fix: Sendable, Equatable {
    public let lat, lon: Double
    public init(lat: Double, lon: Double) { self.lat = lat; self.lon = lon }

    /// Near enough over a ride's length.
    func metres(to b: Fix) -> Double {
        let x = (b.lon - lon) * .pi / 180 * cos((lat + b.lat) / 2 * .pi / 180), y = (b.lat - lat) * .pi / 180
        return 6_371_000 * (x * x + y * y).squareRoot()
    }
}

/// Which 50 m squares have been ridden through, as one bit each: no times, no directions, no order. It stays on the phone
/// and out of its backup, and is built again from the rides that are left when one is deleted. Android's `RoadStore`.
public struct RoadMap: Codable, Sendable, Equatable {
    /// Raise when a ride's distance on new roads is worked out another way.
    public static let version = 1

    /// A ride's distance on roads no earlier ride was on. `newAt` is where each new stretch starts and ends, in turn, in
    /// metres of route from the start.
    public struct Found: Codable, Sendable, Equatable {
        public var newM = 0.0, routedM = 0.0
        public var newAt: [Double] = []
        public init() {}
    }

    /// Eight squares by eight to a tile.
    private var tiles: [Int64: UInt64] = [:]

    private static let cellM = 50.0
    /// The line is measured in steps this long. In shorter ones each fix's error of a few metres would add to the distance.
    private static let stepM = 40.0
    /// Further than this between two fixes, nobody knows the road in between.
    private static let lostM = 300.0
    /// Back on a stretch of this ride's own from this long ago is the way home, not a new road.
    private static let againM = 1_000.0

    public init() {}

    private struct Cell: Hashable { let x, y: Int
        var tile: Int64 { Int64(y >> 3) << 32 | Int64(UInt32(truncatingIfNeeded: x >> 3)) }
        var bit: UInt64 { 1 << UInt64((y & 7) * 8 + (x & 7)) }

        /// The square a point is in, on a map (the sinusoidal one) where every square covers the same ground and the next
        /// one along is always next to it.
        init(_ f: Fix) {
            x = Int((f.lon * 111_320 * cos(f.lat * .pi / 180) / cellM).rounded(.down))
            y = Int((f.lat * 111_320 / cellM).rounded(.down))
        }
        init(x: Int, y: Int) { self.x = x; self.y = y }

        /// This one and the eight around it, since a GPS fix can be a lane or two off.
        func near(_ test: (Cell) -> Bool) -> Bool {
            for dy in -1...1 { for dx in -1...1 where test(Cell(x: x + dx, y: y + dy)) { return true } }
            return false
        }
    }

    private func has(_ c: Cell) -> Bool { (tiles[c.tile] ?? 0) & c.bit != 0 }

    /// One ride against the roads so far, which then have its roads too. Rides go in oldest first.
    public mutating func add(_ line: [Fix]) -> Found {
        var found = Found()
        guard line.count >= 2 else { return found }
        /// When this ride was first in each square, in metres from its start.
        var mine: [Cell: Double] = [:]
        func visit(_ f: Fix, _ m: Double) { let c = Cell(f); if mine[c] == nil { mine[c] = m } }
        visit(line[0], 0)
        Self.steps(line) { at, next, m, known in
            if known {
                let c = Cell(Fix(lat: (at.lat + next.lat) / 2, lon: (at.lon + next.lon) / 2)), routed = found.routedM
                if !c.near({ has($0) }), !c.near({ c in mine[c].map { routed - $0 >= Self.againM } ?? false }) {
                    found.newM += m
                    if found.newAt.last == routed { found.newAt.removeLast() } else { found.newAt.append(routed) }
                    found.newAt.append(routed + m)
                }
                found.routedM += m
                let parts = Int(m / (Self.cellM / 2))
                for k in 1...max(1, parts) {
                    let f = Double(k) / Double(max(1, parts) + 1)
                    visit(Fix(lat: at.lat + (next.lat - at.lat) * f, lon: at.lon + (next.lon - at.lon) * f), found.routedM)
                }
            }
            visit(next, found.routedM)
        }
        for c in mine.keys { tiles[c.tile, default: 0] |= c.bit }
        return found
    }

    /// Along a line in steps of `stepM` or more. `known` is false where the fixes are too far apart to say.
    private static func steps(_ line: [Fix], _ each: (_ at: Fix, _ next: Fix, _ m: Double, _ known: Bool) -> Void) {
        var at = line[0]
        for next in line {
            let m = at.metres(to: next)
            if m < stepM { continue }
            each(at, next, m, m <= lostM)
            at = next
        }
    }

    /// A ride's route to draw, in metres from its top left corner, cut where it goes on to a new road or off it.
    public struct Sketch: Sendable {
        public struct Part: Sendable { public let new: Bool; public let points: [(x: Double, y: Double)] }
        public let parts: [Part]
        public let widthM, heightM: Double
    }

    public static func sketch(_ line: [Fix], newAt: [Double]) -> Sketch? {
        guard let origin = line.first, line.count >= 2 else { return nil }
        let across = 111_320 * cos(origin.lat * .pi / 180)
        var raw: [(new: Bool, points: [(x: Double, y: Double)])] = []
        var open = false, routed = 0.0, k = 0
        func point(_ f: Fix) -> (x: Double, y: Double) { ((f.lon - origin.lon) * across, (origin.lat - f.lat) * 111_320) }
        steps(line) { at, next, m, known in
            guard known else { open = false; return }
            let middle = routed + m / 2
            while k + 1 < newAt.count, newAt[k + 1] < middle { k += 2 }
            let new = k + 1 < newAt.count && newAt[k] <= middle
            if !open || raw[raw.count - 1].new != new { raw.append((new, [point(at)])); open = true }
            raw[raw.count - 1].points.append(point(next))
            routed += m
        }
        let all = raw.flatMap(\.points)
        guard let left = all.map(\.x).min(), let right = all.map(\.x).max(), let top = all.map(\.y).min(), let bottom = all.map(\.y).max() else { return nil }
        return Sketch(parts: raw.map { r in Sketch.Part(new: r.new, points: r.points.map { ($0.x - left, $0.y - top) }) }, widthM: right - left, heightM: bottom - top)
    }
}

/// How much of a month's riding was on roads the phone had no earlier ride on.
public struct NewRoads<ID: Hashable & Sendable>: Sendable {
    public let newKm: Double
    /// What `newKm` is a share of: the distance with a route.
    public let routedKm: Double
    /// Each of the month's rides that had any, the most first.
    public let byRide: [(id: ID, km: Double)]
    public var pct: Int { routedKm > 0 ? Int((newKm * 100 / routedKm).rounded()) : 0 }

    /// Before the app has seen the rider's everyday roads, all of them are new to it.
    private static var minEarlierKm: Double { 100 }

    /// `earlier` are the rides of every bike before the month, since a road isn't new for being ridden on another.
    public static func of(_ month: [(id: ID, found: RoadMap.Found)], earlier: [RoadMap.Found]) -> Figure<NewRoads> {
        guard !month.isEmpty else { return .notYet(.thisMonth, have: 0, of: 1) }
        let before = earlier.reduce(0) { $0 + $1.routedM } / 1000
        guard before >= minEarlierKm else { return .notYet(.earlierKm, have: Int(before), of: Int(minEarlierKm)) }
        let routed = month.reduce(0) { $0 + $1.found.routedM } / 1000
        guard routed > 0 else { return .notYet(.thisMonth, have: 0, of: 1) }
        return .known(NewRoads(newKm: month.reduce(0) { $0 + $1.found.newM } / 1000, routedKm: routed,
                               byRide: month.filter { $0.found.newM > 0 }.map { ($0.id, $0.found.newM / 1000) }.sorted { $0.km > $1.km }))
    }
}
