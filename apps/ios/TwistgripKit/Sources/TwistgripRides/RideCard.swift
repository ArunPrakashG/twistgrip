import Foundation

/// The line on the picture of one ride: its route seen from above, or its speed when there is no route to draw.
public struct RideOutline: Equatable, Sendable {
    public struct Point: Equatable, Sendable {
        public let x, y: Double
    }
    /// From the top left, inside `width` by `height`. A route keeps its shape, so it must be scaled evenly; a speed line may be stretched.
    public let points: [Point]
    public let width, height: Double
    public let isRoute: Bool

    /// Fixes all within about 10 m are a parked phone, not a route. The same as Android's.
    static let minExtentM = 11.0
    /// More of a speed line than this is a scribble at the size it is drawn.
    static let slices = 120

    /// The route, or nil without one worth drawing.
    public static func route(_ fixes: [Fix]) -> RideOutline? {
        guard let first = fixes.first, fixes.count >= 2 else { return nil }
        let perDegree = 111_195.0, narrow = cos(first.lat * .pi / 180)
        let xs = fixes.map { ($0.lon - first.lon) * perDegree * narrow }, ys = fixes.map { (first.lat - $0.lat) * perDegree }
        let left = xs.min()!, top = ys.min()!, w = xs.max()! - left, h = ys.max()! - top
        guard max(w, h) >= minExtentM else { return nil }
        return RideOutline(points: zip(xs, ys).map { Point(x: $0 - left, y: $1 - top) }, width: w, height: h, isRoute: true)
    }

    /// The average speed in each slice of the ride, over a base of zero; nil when the bike never moved.
    public static func speed(_ kmh: [Int]) -> RideOutline? {
        guard kmh.count >= 2, kmh.contains(where: { $0 > 0 }) else { return nil }
        let n = min(slices, kmh.count)
        let v = (0..<n).map { k in
            let part = kmh[(k * kmh.count / n)..<max(k * kmh.count / n + 1, (k + 1) * kmh.count / n)]
            return Double(part.reduce(0, +)) / Double(part.count)
        }
        let top = v.max()!
        return RideOutline(points: v.enumerated().map { Point(x: Double($0), y: top - $1) }, width: Double(n - 1), height: top, isRoute: false)
    }
}

/// What goes on the picture of one ride, by the same rules as Android's card (`RideFiles.renderCard`).
public enum RideCard {
    /// How far from where the ride started and finished the route is left off.
    public static let hiddenM = 500.0
    /// Below this many points of the tank the gauge's rounding is most of the figure.
    static let minGaugePct = 3
    /// No road bike gets near this; a figure above it is the gauge lagging behind the ride.
    static let believableKmpl = 70.0

    /// The route from where it first leaves `hiddenM` around its start to where it last comes within `hiddenM` of its
    /// finish. Measured straight and not along the road, so fixes that wander while the bike is parked at home don't use
    /// the distance up. Nil when too little is left to draw: the ends then stay hidden by drawing no route at all.
    public static func withoutEnds(_ fixes: [Fix]) -> [Fix]? {
        guard let start = fixes.first, let finish = fixes.last,
              let from = fixes.firstIndex(where: { $0.metres(to: start) >= hiddenM }),
              let to = fixes.lastIndex(where: { $0.metres(to: finish) >= hiddenM }), from < to else { return nil }
        let kept = Array(fixes[from...to])
        let along = zip(kept, kept.dropFirst()).reduce(0) { $0 + $1.0.metres(to: $1.1) }
        return along >= hiddenM / 2 ? kept : nil
    }

    /// Four figures, or three without the top speed.
    public static func tiles(km: Double, seconds: Double, topKmh: Int, top: Bool) -> [PictureTile] {
        let average = seconds > 0 ? km / (seconds / 3600) : 0
        var out = [PictureTile(value: String(format: "%.1f", km), label: "KM"), PictureTile(value: "\(Int(seconds / 60))", label: "MIN")]
        if top { out.append(.init(value: "\(topKmh)", label: "TOP KM/H")) }
        out.append(.init(value: String(format: "%.0f", average), label: "AVG KM/H"))
        return out
    }

    /// "31.2 km/l   ·   ≈ ₹ 212 · ₹ 3.4/km", as far as the gauge can tell; nil when it can't. What it cost is known from the first
    /// point the gauge drops, the same as on the ride's page; the mileage and the cost a kilometre need `minGaugePct`.
    public static func fuelLine(km: Double, usedPct: Int?, litresPerPoint: Double, price: Double) -> String? {
        guard let used = usedPct, used > 0 else { return nil }
        let litres = Double(used) * litresPerPoint, kmpl = km / litres
        let cost = "≈ ₹ \(RidePicture.grouped(litres * price))"
        guard used >= minGaugePct, km >= 1, kmpl <= believableKmpl else { return cost }
        return String(format: "%.1f km/l", kmpl) + "   ·   " + cost + String(format: " · ₹ %.1f/km", litres * price / km)
    }
}
