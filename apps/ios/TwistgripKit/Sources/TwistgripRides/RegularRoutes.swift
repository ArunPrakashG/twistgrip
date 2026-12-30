import Foundation

/// Where a ride set off and where it ended.
public struct RouteEnds: Codable, Sendable, Equatable {
    public let fromLat, fromLon, toLat, toLon: Double

    public init(from: Fix, to: Fix) { fromLat = from.lat; fromLon = from.lon; toLat = to.lat; toLon = to.lon }

    /// Nil for a ride without a route.
    public init?(_ line: [Fix]) {
        guard line.count >= 2 else { return nil }
        self.init(from: line[0], to: line[line.count - 1])
    }

    var from: Fix { Fix(lat: fromLat, lon: fromLon) }
    var to: Fix { Fix(lat: toLat, lon: toLon) }
    /// How far apart two rides are: the further of the distances between their starts and between their ends.
    func metres(to o: RouteEnds) -> Double { max(from.metres(to: o.from), to.metres(to: o.to)) }
    /// Back where it began, so its ends say nothing about the way it went.
    var loop: Bool { from.metres(to: to) < RegularRoute.nearM * 2 }
}

/// What the rider said about a route: its name, or that it should be left out. Kept by its two ends.
public struct SavedRoute: Codable, Sendable, Equatable, Identifiable {
    public let id: UUID
    public let ends: RouteEnds
    /// Nil when the rider gave none.
    public let name: String?
    /// What it was called when it was saved, to know it by in Settings.
    public let label: String
    public let out: Bool
    public let at: Date

    /// The one a ride between `ends` belongs to.
    static func near(_ ends: RouteEnds, in saved: [SavedRoute]) -> SavedRoute? {
        saved.map { ($0, $0.ends.metres(to: ends)) }.filter { $0.1 <= RegularRoute.nearM }.min { $0.1 < $1.1 }?.0
    }

    /// The name a ride between `ends` takes from its route.
    public static func name(_ ends: RouteEnds, in saved: [SavedRoute]) -> String? {
        near(ends, in: saved).flatMap { $0.out ? nil : $0.name }
    }
}

/// Rides between the same two places, in the same direction. Android's `RegularRoute`.
public struct RegularRoute: Sendable, Equatable {
    public struct Ride: Sendable, Equatable {
        public let start: Date
        /// Without its breaks.
        public let seconds, km: Double
        public let ends: RouteEnds
        /// Its name from the places it went.
        public let place: String?
        public init(start: Date, seconds: Double, km: Double, ends: RouteEnds, place: String?) {
            self.start = start; self.seconds = seconds; self.km = km; self.ends = ends; self.place = place
        }
    }

    /// Starts within this of each other are the same start, and so are ends.
    static let nearM = 300.0
    public static let minRides = 3
    public static let maxName = 40

    /// Newest first.
    public let rides: [Ride]
    public let ends: RouteEnds
    public let saved: SavedRoute?
    public let title: String
    /// Seconds.
    public let time: Usual
    public let km: Double

    init(_ rides: [Ride], _ ends: RouteEnds, _ saved: SavedRoute?, _ calendar: Calendar) {
        self.rides = rides
        self.ends = ends
        self.saved = saved
        title = saved?.name ?? Self.placeTitle(rides, calendar)
        time = Usual(rides.map(\.seconds))!
        km = Usual.middle(rides.map(\.km))
    }

    /// Which time on this route the ride that set off then was.
    public func number(_ start: Date) -> Int { rides.filter { $0.start <= start }.count }

    /// The places its rides were named by. One that never leaves a town says when it is ridden, as every such ride has the same name.
    private static func placeTitle(_ rides: [Ride], _ calendar: Calendar) -> String {
        func most(_ v: [String]) -> String? {
            let n = Dictionary(v.map { ($0, 1) }, uniquingKeysWith: +), top = n.values.max()
            return v.first { n[$0] == top }
        }
        let part = most(rides.map { r in
            switch calendar.component(.hour, from: r.start) {
            case 5...11: "Morning"
            case 12...16: "Afternoon"
            case 17...20: "Evening"
            default: "Night"
            }
        })!
        guard let place = most(rides.compactMap(\.place)) else { return "\(part) route" }
        return place.hasPrefix("Around ") ? "\(part)s a\(place.dropFirst())" : place
    }

    /// The routes ridden at least `minRides` times, the most ridden first.
    public static func all(_ every: [Ride], _ saved: [SavedRoute], calendar: Calendar = .current) -> [RegularRoute] {
        var left: [Ride] = [], known: [UUID: [Ride]] = [:]
        for r in every.sorted(by: { $0.start > $1.start }) where !r.ends.loop {
            if let s = SavedRoute.near(r.ends, in: saved) { known[s.id, default: []].append(r) } else { left.append(r) }
        }
        var out = saved.compactMap { s in
            known[s.id].flatMap { !s.out && $0.count >= minRides ? RegularRoute($0, s.ends, s, calendar) : nil }
        }

        // First roughly, around whichever ride came first. Then around the middle of each gathering, so one ride that
        // ended at the far side of the car park doesn't decide who belongs.
        var around: [[Ride]] = []
        for r in left {
            if let i = around.firstIndex(where: { $0[0].ends.metres(to: r.ends) <= nearM }) { around[i].append(r) } else { around.append([r]) }
        }
        let bySize = around.enumerated().filter { $0.element.count > 1 }.sorted { ($1.element.count, $0.offset) < ($0.element.count, $1.offset) }
        for (_, g) in bySize {
            let free = Set(left.map(\.start)), still = g.filter { free.contains($0.start) }
            guard still.count >= 2 else { continue }
            func mid(_ v: (RouteEnds) -> Double) -> Double { Usual.middle(still.map { v($0.ends) }) }
            let middle = RouteEnds(from: Fix(lat: mid(\.fromLat), lon: mid(\.fromLon)), to: Fix(lat: mid(\.toLat), lon: mid(\.toLon)))
            let near = left.filter { $0.ends.metres(to: middle) <= nearM }
            guard near.count >= minRides else { continue }
            left.removeAll { $0.ends.metres(to: middle) <= nearM }
            out.append(RegularRoute(near, middle, nil, calendar))
        }
        return out.sorted { ($0.rides.count, $0.rides[0].start) > ($1.rides.count, $1.rides[0].start) }
    }

    /// The routes left out and named, with this one called `name`, or by its places when that is blank.
    public func renamed(_ name: String, in all: [SavedRoute], now: Date = .now) -> [SavedRoute] {
        let n = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(Self.maxName))
        return put(n.isEmpty ? nil : n, out: false, all, now)
    }

    public func leftOut(in all: [SavedRoute], now: Date = .now) -> [SavedRoute] { put(saved?.name, out: true, all, now) }

    private func put(_ name: String?, out: Bool, _ all: [SavedRoute], _ now: Date) -> [SavedRoute] {
        let rest = all.filter { $0.id != saved?.id }
        // Nothing left to remember about it.
        if name == nil, !out { return rest }
        return rest + [SavedRoute(id: saved?.id ?? UUID(), ends: ends, name: name, label: name ?? title, out: out, at: now)]
    }

    /// Lists a route again that was left out.
    public static func broughtBack(_ id: UUID, in all: [SavedRoute], now: Date = .now) -> [SavedRoute] {
        all.compactMap { s in
            guard s.id == id else { return s }
            return s.name.map { SavedRoute(id: s.id, ends: s.ends, name: $0, label: s.label, out: false, at: now) }
        }
    }

    // MARK: By when you leave

    /// The rides that left in one part of the day.
    public struct Leaving: Sendable, Equatable {
        /// The hours it runs from and to; nil at the open ends of the day.
        public let from, to: Int?
        public let middle, low, high: Double
        /// Too few rides to say much: `low` and `high` are the shortest and the longest of them.
        public let few: Bool

        init(_ from: Int?, _ to: Int?, _ seconds: [Double]) {
            self.from = from
            self.to = to
            let u = Usual(seconds)
            middle = u?.middle ?? Usual.middle(seconds)
            low = u?.low ?? seconds.min()!
            high = u?.high ?? seconds.max()!
            few = u == nil
        }
    }

    /// The day cut around the two hours in a row the rider leaves in most: before, each of the two, and after.
    public func leaving(calendar: Calendar = .current) -> [Leaving] {
        let byHour = Dictionary(grouping: rides) { calendar.component(.hour, from: $0.start) }
        func n(_ h: Int) -> Int { byHour[h]?.count ?? 0 }
        let h = (0...22).max { (n($0) + n($0 + 1), n($0)) < (n($1) + n($1 + 1), n($1)) }!
        func row(_ from: Int?, _ to: Int?, _ hours: Range<Int>) -> Leaving? {
            let times = hours.flatMap { byHour[$0] ?? [] }.map(\.seconds)
            return times.isEmpty ? nil : Leaving(from, to, times)
        }
        return [row(nil, h, 0..<h), row(h, h + 1, h..<h + 1), row(h + 1, h + 2, h + 1..<h + 2), row(h + 2, nil, min(h + 2, 24)..<24)].compactMap { $0 }
    }

    // MARK: Standing still

    /// How long a ride stood with the engine running between first and last moving, in seconds. Nil when it never moved, or
    /// the revs were never read and there's no telling.
    public static func standingS(_ s: [InsightSample]) -> Double? {
        guard let first = s.firstIndex(where: { ($0.speedKmh ?? 0) > 0 }), let last = s.lastIndex(where: { ($0.speedKmh ?? 0) > 0 }),
              s.contains(where: { $0.rpm != nil }) else { return nil }
        return zip(s[first...last], s[first...last].dropFirst()).reduce(0) { sum, p in
            p.0.speedKmh == 0 && (p.0.rpm ?? 0) > 0 ? sum + RideMath.heldS(p.0.t, p.1.t) : sum
        }
    }

    /// The middle of several rides' standing time.
    public static func middle(_ v: [Double]) -> Double? { v.isEmpty ? nil : Usual.middle(v) }
}
