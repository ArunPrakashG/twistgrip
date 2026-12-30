import Foundation

/// Where a ride left the bike, worked out from the route it recorded.
public struct ParkedSpot: Equatable, Sendable {
    /// One recorded second. `lat` and `lon` are nil while the phone had no good fix.
    public struct Point: Sendable {
        public let t: Double
        public let speedKmh: Int
        public let lat: Double?
        public let lon: Double?

        public init(t: Double, speedKmh: Int, lat: Double?, lon: Double?) {
            (self.t, self.speedKmh, self.lat, self.lon) = (t, speedKmh, lat, lon)
        }
    }

    /// A fix can be this far out by itself, so a bike that rolled no further after it is at the spot.
    public static let closeM = 50.0

    public let lat: Double
    public let lon: Double
    /// Seconds into the ride when the last fix came.
    public let t: Double
    /// About how far the bike went on after that fix, as in a basement car park. It is somewhere within this distance.
    public let riddenAfterM: Double

    /// False when the bike went on without GPS, so the spot is only where it was last seen.
    public var exact: Bool { riddenAfterM <= Self.closeM }

    /// Nil when the ride never had a fix. `points` are in the order they were recorded.
    public init?(_ points: [Point]) {
        guard let i = points.lastIndex(where: { $0.lat != nil && $0.lon != nil }), let lat = points[i].lat, let lon = points[i].lon else { return nil }
        self.lat = lat
        self.lon = lon
        t = points[i].t
        // The faster end of each step, so that a gap in the readings doesn't make the distance too short.
        riddenAfterM = zip(points[i...], points[(i + 1)...]).reduce(0) { sum, step in
            sum + Double(max(step.0.speedKmh, step.1.speedKmh)) / 3.6 * max(0, step.1.t - step.0.t)
        }
    }

    /// What the rider sends to someone else, in Android's words.
    public var shareText: String { "My bike is here: https://www.openstreetmap.org/?mlat=\(lat)&mlon=\(lon)#map=18/\(lat)/\(lon)" }
}
