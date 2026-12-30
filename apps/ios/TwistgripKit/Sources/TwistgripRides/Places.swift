import Foundation

/// Somewhere a ride started, stopped or turned. `name` is the town it's at. Too far from one for that, `off` says how far
/// and which way: "25 km north of Thrissur", where Thrissur is `offTown`.
public struct Place: Sendable, Equatable {
    public let name: String?
    public let at: Fix
    public let off, offTown: String?

    public init(_ name: String?, at: Fix, off: String? = nil, offTown: String? = nil) {
        self.name = name
        self.at = at
        self.off = off
        self.offTown = offTown
    }

    public var label: String? { name ?? off }

    /// "Thrissur → Palakkad", "Thrissur to Palakkad and back", "25 km north of Thrissur and back", "Around Thrissur".
    /// `turn` is the furthest it got from `from`. Nil when there's nothing to name it by.
    static func between(_ from: Place, _ to: Place, turn: Place) -> String? {
        let a = from.label, b = to.label
        let back = from.name != nil ? from.name == to.name : a != nil && to.name == nil && from.at.metres(to: to.at) < Places.nearM
        guard back, let a else {
            if let a, let b { return "\(a) → \(b)" }
            return a.map { "From \($0)" } ?? b.map { "To \($0)" }
        }
        let away = turn.name != nil ? turn.name != from.name : turn.off != nil && from.at.metres(to: turn.at) >= Places.nearM
        guard away, let far = turn.label else { return from.name != nil ? "Around \(a)" : a }
        return turn.name == nil && turn.offTown == from.name ? "\(far) and back" : "\(a) to \(far) and back"
    }
}

/// Town names on the phone, from GeoNames: every place of 1,000 people or more in India and of 15,000 or more elsewhere.
/// Looked up here, so where a ride went never leaves the phone to get a name. The same list and words as Android's.
public struct Places: Sendable {
    /// Further than this from any town, a point isn't called by its name.
    static let nearM = 10_000.0
    /// Up to here it's still told by its distance from one.
    private static let farM = 60_000.0
    private static let ways = ["north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"]

    /// Where the town's name is in `text`, and its position in hundred-thousandths of a degree.
    private struct Town { let name: Range<Int>, lat, lon: Int }
    private let text: Data
    private let towns: [Town]

    /// `file` has a line for each town, sorted by latitude, which the search relies on: name, latitude and longitude with
    /// tabs between.
    public init(_ file: Data) {
        text = Data(file)
        towns = text.withUnsafeBytes { bytes in
            var out: [Town] = [], at = 0
            out.reserveCapacity(40_000)
            func number() -> Int {
                var n = 0
                let minus = at < bytes.count && bytes[at] == UInt8(ascii: "-")
                if minus { at += 1 }
                while at < bytes.count, case let d = bytes[at], d >= 48, d <= 57 { n = n * 10 + Int(d - 48); at += 1 }
                return minus ? -n : n
            }
            while at < bytes.count {
                let from = at
                while at < bytes.count, bytes[at] != 9, bytes[at] != 10 { at += 1 }
                let name = from..<at
                if at < bytes.count, bytes[at] == 9, !name.isEmpty {
                    at += 1
                    let lat = number()
                    if at < bytes.count, bytes[at] == 9 { at += 1; out.append(Town(name: name, lat: lat, lon: number())) }
                }
                while at < bytes.count, bytes[at] != 10 { at += 1 }
                at += 1
            }
            return out
        }
    }

    /// What a point can be called: the town it's at, or how far it is from the nearest one.
    func at(_ p: Fix) -> Place {
        if let near = nearest(p, within: Self.nearM) { return Place(near.name, at: p) }
        guard let town = nearest(p, within: Self.farM) else { return Place(nil, at: p) }
        let angle = atan2((p.lon - town.at.lon) * cos(p.lat * .pi / 180), p.lat - town.at.lat) * 180 / .pi
        let way = Self.ways[Int((angle + 360 + 22.5) / 45) % 8]
        return Place(nil, at: p, off: "\(Int((town.m / 1000).rounded())) km \(way) of \(town.name)", offTown: town.name)
    }

    private func nearest(_ p: Fix, within: Double) -> (name: String, at: Fix, m: Double)? {
        let band = Int(within / 111_000 * 1e5) + 1, target = Int(p.lat * 1e5)
        var lo = 0, hi = towns.count
        while lo < hi { let mid = (lo + hi) / 2; if towns[mid].lat < target - band { lo = mid + 1 } else { hi = mid } }
        var best: (town: Town, at: Fix, m: Double)?
        for t in towns[lo...].prefix(while: { $0.lat <= target + band }) {
            let at = Fix(lat: Double(t.lat) / 1e5, lon: Double(t.lon) / 1e5), m = p.metres(to: at)
            if m <= best?.m ?? within { best = (t, at, m) }
        }
        return best.map { (String(decoding: text[$0.town.name], as: UTF8.self), $0.at, $0.m) }
    }

    /// What to call a ride by its route; nil when there's nowhere to name it by.
    public func title(_ route: [Fix]) -> String? {
        guard let first = route.first, let last = route.last, let turn = route.max(by: { first.metres(to: $0) < first.metres(to: $1) }) else { return nil }
        return Place.between(at(first), at(last), turn: at(turn))
    }
}
