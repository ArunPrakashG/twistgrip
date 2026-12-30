import Foundation

/// A turn written in a route file, `alongM` metres from the start. `label` is what the phone says for it.
public struct RouteTurn: Equatable, Sendable {
    public enum Kind: String, Sendable {
        case left, right, sharpLeft, sharpRight, slightLeft, slightRight, keepLeft, keepRight, uTurnLeft, uTurnRight, roundabout

        public var label: String {
            switch self {
            case .left: "Left"
            case .right: "Right"
            case .sharpLeft: "Sharp left"
            case .sharpRight: "Sharp right"
            case .slightLeft: "Slight left"
            case .slightRight: "Slight right"
            case .keepLeft: "Keep left"
            case .keepRight: "Keep right"
            case .uTurnLeft, .uTurnRight: "U-turn"
            case .roundabout: "Roundabout"
            }
        }

        /// The same turn ridden the other way. Which side to keep at a fork means nothing from its far end.
        var mirrored: Kind? {
            switch self {
            case .left: .right
            case .right: .left
            case .sharpLeft: .sharpRight
            case .sharpRight: .sharpLeft
            case .slightLeft: .slightRight
            case .slightRight: .slightLeft
            case .keepLeft, .keepRight: nil
            case .uTurnLeft, .uTurnRight, .roundabout: self
            }
        }
    }

    public let alongM: Double
    public let kind: Kind
    public let label: String
    public init(alongM: Double, kind: Kind, label: String? = nil) { self.alongM = alongM; self.kind = kind; self.label = label ?? kind.label }
}

/// The points of a route and how far along it each one is. Mirrors Android's `PlannedRoute`.
public struct RouteLine: Sendable {
    /// Where a point sits against a stretch of the line.
    public struct Nearest: Equatable, Sendable { public let alongM, offM, lat, lon: Double }

    static let mPerDeg = 111_320.0
    public let lats, lons: [Double]
    /// Metres from the start to each point.
    public let along: [Double]
    public var lengthM: Double { along.last ?? 0 }

    public init(lats: [Double], lons: [Double]) {
        self.lats = lats
        self.lons = lons
        var a = [Double](repeating: 0, count: lats.count)
        for i in a.indices.dropFirst() { a[i] = a[i - 1] + Self.metres(lats[i - 1], lons[i - 1], lats[i], lons[i]) }
        along = a
    }

    public static func metres(_ aLat: Double, _ aLon: Double, _ bLat: Double, _ bLon: Double) -> Double {
        hypot((bLon - aLon) * mPerDeg * cos((aLat + bLat) / 2 * .pi / 180), (bLat - aLat) * mPerDeg)
    }

    /// How far a point is from the piece of line that ends at point `i`, and how far into that piece (0 to 1).
    private func piece(_ i: Int, _ lat: Double, _ lon: Double, _ kx: Double) -> (off: Double, t: Double) {
        let ax = (lons[i - 1] - lon) * kx, ay = (lats[i - 1] - lat) * Self.mPerDeg
        let dx = (lons[i] - lons[i - 1]) * kx, dy = (lats[i] - lats[i - 1]) * Self.mPerDeg
        let len2 = dx * dx + dy * dy
        let t = len2 == 0 ? 0 : min(1, max(0, -(ax * dx + ay * dy) / len2))
        return (hypot(ax + t * dx, ay + t * dy), t)
    }

    /// A stretch that runs against the way the bike is heading counts as this much further away.
    static let againstM = 40.0

    /// The closest place on the line between `from` and `to`, in metres along it. With a `heading`, the way out and the way
    /// back along one road are told apart by which way each runs.
    public func nearest(_ lat: Double, _ lon: Double, from: Double = 0, to: Double = .infinity, heading: Double? = nil) -> Nearest {
        let kx = Self.mPerDeg * cos(lat * .pi / 180)
        var best = Nearest(alongM: from, offM: .infinity, lat: lats[0], lon: lons[0]), least = Double.infinity
        for i in lats.indices.dropFirst() where along[i] >= from && along[i - 1] <= to {
            let (off, t) = piece(i, lat, lon, kx)
            guard off < least else { continue }
            let weighed = off + (heading.map { runsAgainst(i, $0) } == true ? Self.againstM : 0)
            if weighed < least {
                least = weighed
                best = Nearest(alongM: along[i - 1] + t * (along[i] - along[i - 1]), offM: off,
                               lat: lats[i - 1] + t * (lats[i] - lats[i - 1]), lon: lons[i - 1] + t * (lons[i] - lons[i - 1]))
            }
        }
        return best
    }

    private func runsAgainst(_ i: Int, _ heading: Double) -> Bool {
        guard along[i] > along[i - 1] else { return false }
        return abs(RouteFollower.turned(from: heading, to: RouteFollower.bearing(lats[i - 1], lons[i - 1], lats[i], lons[i]))) > 120
    }

    /// The first place after `from` where the line passes within `within` metres of a point, so that a road the route uses
    /// twice is met in the order it is ridden. Nil when it never comes that close.
    public func first(within: Double, of lat: Double, _ lon: Double, from: Double = 0) -> Nearest? {
        let kx = Self.mPerDeg * cos(lat * .pi / 180)
        var start: Int?
        for i in lats.indices.dropFirst() where along[i] >= from {
            let close = piece(i, lat, lon, kx).off <= within
            if close, start == nil { start = i }
            if !close, let start { return nearest(lat, lon, from: max(from, along[start - 1]), to: along[i - 1]) }
        }
        return start.map { nearest(lat, lon, from: max(from, along[$0 - 1])) }
    }
}

/// A line to follow, with the turns its file has in it. Twistgrip never works a turn out from the shape of the line.
public struct PlannedRoute: Sendable {
    public let name: String
    public let line: RouteLine
    public let turns: [RouteTurn]
    public var lengthM: Double { line.lengthM }

    public init(name: String, line: RouteLine, turns: [RouteTurn]) { self.name = name; self.line = line; self.turns = turns }

    /// The same road the other way, where every left is a right.
    public func reversed() -> PlannedRoute {
        let back = RouteLine(lats: line.lats.reversed(), lons: line.lons.reversed())
        return PlannedRoute(name: name, line: back, turns: turns.reversed().compactMap { t in
            t.kind.mirrored.map { RouteTurn(alongM: back.lengthM - t.alongM, kind: $0) }
        })
    }
}

/// Which way the route lies from where the bike is heading.
public enum Toward: String, Sendable {
    case left = "to your left", right = "to your right", ahead = "ahead of you", behind = "behind you"
}

/// Where the ride is against the route it follows.
public enum RouteNow: Equatable, Sendable {
    /// `alongM` is how much of the line is behind.
    public struct At: Equatable, Sendable { public let lat, lon, alongM: Double }

    /// The next turn in the file and how far, and from there to the one after it or to the end.
    public struct Next: Equatable, Sendable {
        public let turn: RouteTurn
        public let toM, thenM: Double
        public let thenEnds: Bool
    }

    /// No position yet: none is read until a ride records.
    case waiting
    /// Positions stopped coming. Where the ride was, not where it is.
    case noFix(At?)
    /// `next` is nil when no turn is left, or the file has none.
    case on(At, leftM: Double, next: Next?)
    case off(At, offM: Double, toward: Toward?, backLat: Double, backLon: Double)
    case arrived(At)

    public var at: At? {
        switch self {
        case .waiting: nil
        case .noFix(let a): a
        case .on(let a, _, _), .off(let a, _, _, _, _), .arrived(let a): a
        }
    }
}

/// Works out where a ride is on its route from one position after the other. Android's `PlannedRide`, which also
/// has to learn the way back along the same road.
public struct RouteFollower: Sendable {
    /// Off the route this far from it, and back on once nearer than `onM`.
    static let offM = 80.0, onM = 50.0
    /// Two in a row, so that one bad fix between tall buildings doesn't raise it.
    static let offFixes = 2
    static let badFixM = 60.0
    static let arrivedM = 30.0
    /// Along the line, how far a fix may move on from the last one before the rest of the line is searched.
    static let aheadM = 1_500.0, backM = 150.0
    static let headingM = 12.0

    public let route: PlannedRoute
    public private(set) var now = RouteNow.waiting
    private var along: Double?
    private var strays = 0
    private var headingFrom: (lat: Double, lon: Double)?
    private var heading: Double?

    public init(_ route: PlannedRoute) { self.route = route }

    /// Positions stopped coming, or the ride did.
    public mutating func lost() {
        if case .arrived = now { return }
        if case .waiting = now { return }
        now = .noFix(now.at)
    }

    /// Returns false for a position not good enough to say which road it's on.
    @discardableResult
    public mutating func place(_ lat: Double, _ lon: Double, accuracyM: Double?) -> Bool {
        if case .arrived = now { return true }
        if let accuracyM, accuracyM > Self.badFixM { return false }
        turnTo(lat, lon)

        let line = route.line, was = along
        var wasOff = false
        if case .off = now { wasOff = true }
        let limit = wasOff ? Self.onM : Self.offM
        // Near where it was, first: a route that crosses or doubles back passes close to itself.
        var here = was.map { line.nearest(lat, lon, from: max(0, $0 - Self.backM), to: $0 + Self.aheadM, heading: heading) }
        if let h = here, h.offM > limit { here = nil }
        guard let here = here ?? line.first(within: Self.onM, of: lat, lon, from: was ?? 0) ?? line.first(within: Self.onM, of: lat, lon) else {
            strays += 1
            if strays < Self.offFixes, !wasOff { return true }
            let back = line.nearest(lat, lon)
            now = .off(.init(lat: lat, lon: lon, alongM: was ?? 0), offM: back.offM, toward: toward(lat, lon, back), backLat: back.lat, backLon: back.lon)
            return true
        }
        strays = 0
        along = here.alongM
        let at = RouteNow.At(lat: lat, lon: lon, alongM: here.alongM), left = route.lengthM - here.alongM
        guard left > Self.arrivedM else {
            now = .arrived(at)
            return true
        }
        let ahead = route.turns.drop { $0.alongM <= here.alongM }
        now = .on(at, leftM: left, next: ahead.first.map { t in
            let after = ahead.dropFirst().first
            return .init(turn: t, toM: t.alongM - here.alongM, thenM: (after?.alongM ?? route.lengthM) - t.alongM, thenEnds: after == nil)
        })
        return true
    }

    /// The way the bike is heading, from how it moved; a standing bike keeps the last one.
    private mutating func turnTo(_ lat: Double, _ lon: Double) {
        guard let from = headingFrom else { return headingFrom = (lat, lon) }
        guard RouteLine.metres(from.lat, from.lon, lat, lon) >= Self.headingM else { return }
        heading = Self.bearing(from.lat, from.lon, lat, lon)
        headingFrom = (lat, lon)
    }

    private func toward(_ lat: Double, _ lon: Double, _ to: RouteLine.Nearest) -> Toward? {
        guard let heading else { return nil }
        let d = Self.turned(from: heading, to: Self.bearing(lat, lon, to.lat, to.lon))
        if abs(d) <= 35 { return .ahead }
        if abs(d) > 145 { return .behind }
        return d < 0 ? .left : .right
    }

    /// How far one bearing is round from another: -180 to 180, to the left below nothing.
    static func turned(from a: Double, to b: Double) -> Double {
        ((b - a).truncatingRemainder(dividingBy: 360) + 540).truncatingRemainder(dividingBy: 360) - 180
    }

    static func bearing(_ aLat: Double, _ aLon: Double, _ bLat: Double, _ bLon: Double) -> Double {
        atan2((bLon - aLon) * cos(aLat * .pi / 180), bLat - aLat) * 180 / .pi
    }
}
