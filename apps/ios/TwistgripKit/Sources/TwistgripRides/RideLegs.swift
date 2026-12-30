import Foundation

/// One stretch of a ride that was carried on after a break. Times are seconds from the ride's start.
public struct RideLeg: Codable, Equatable, Sendable {
    public var fromS: Double
    public var toS: Double
    public var km: Double
    public var topKmh: Int
    public var upshifts: Int
    /// Set when the bike rode on unheard from here to the next leg: the kilometres it did meanwhile, which the next leg
    /// counts. Nil when it stood still.
    public var unheardKm: Double?

    public init(fromS: Double, toS: Double, km: Double, topKmh: Int, upshifts: Int, unheardKm: Double? = nil) {
        self.fromS = fromS; self.toS = toS; self.km = km; self.topKmh = topKmh; self.upshifts = upshifts; self.unheardKm = unheardKm
    }

    public var seconds: Double { max(0, toS - fromS) }
}

/// A break between two legs.
public struct RideStop: Equatable, Sendable {
    public let fromS, toS: Double
    public var seconds: Double { toS - fromS }
}

/// When a ride carries on from the one before, and what its legs and stops are. Mirrors the parts of Android's `RideMath`
/// and `RideJoin` that do it; there the stops are read off the samples, here the recorder notes them as they happen.
public enum RideLegs {
    /// The longest break that stays one ride, in minutes, as the rider can set it. 0 is never.
    public static let windowSteps = [0, 10, 20, 30, 45, 60, 90]
    public static let usualWindow = 30

    /// The odometer moves on this much at most while the bike is pushed around at a stop.
    static let samePlaceKm = 0.2
    static let topKmh = 200.0
    static let rodeOnKmh = 10.0
    /// Shorter than this on both counts isn't worth calling a leg: the same floor a whole ride has.
    static let minSeconds = 60.0, minKm = 0.2
    /// The gauge can need this long after a stop to show the fuel that went in there.
    public static let fuelGraceS = 180.0

    /// Whether a ride that starts `gapS` after the last one ended carries it on. Either the bike is where it was left, or
    /// the link dropped while it was moving and the odometer has gone on no further than it could have since. No odometer,
    /// no join.
    public static func continues(gapS: Double, windowS: Double, lastKmh: Int, lastOdoKm: Double?, odoKm: Double?) -> Bool {
        guard windowS > 0, gapS >= 0, gapS <= windowS, let a = lastOdoKm, let b = odoKm else { return false }
        if abs(b - a) <= samePlaceKm + 1e-6 { return true }
        return lastKmh > 0 && b > a && b - a <= gapS / 3_600 * topKmh
    }

    /// The kilometres the bike rode on for through a silence, or nil when it stood: it was moving when the link dropped, and
    /// the odometer has moved on by as much as riding would have.
    public static func unheardKm(gapS: Double, lastKmh: Int, lastOdoKm: Double?, odoKm: Double?) -> Double? {
        guard let a = lastOdoKm, let b = odoKm, lastKmh > 0 else { return nil }
        let km = b - a, hours = gapS / 3_600
        return km > samePlaceKm + 1e-6 && km >= hours * rodeOnKmh && km <= hours * topKmh ? km : nil
    }

    /// All the time between legs that the bike stood still.
    public static func stoppedS(_ legs: [RideLeg]) -> Double {
        zip(legs, legs.dropFirst()).reduce(0) { $0 + ($1.0.unheardKm == nil ? max(0, $1.1.fromS - $1.0.toS) : 0) }
    }

    /// The legs with nothing but stops between them: where the bike rode on unheard, the two sides are one.
    public static func stretches(_ legs: [RideLeg]) -> [RideLeg] {
        var out: [RideLeg] = []
        for leg in legs {
            if var last = out.last, last.unheardKm != nil {
                last.toS = leg.toS
                last.km += leg.km
                last.topKmh = max(last.topKmh, leg.topKmh)
                last.upshifts += leg.upshifts
                last.unheardKm = leg.unheardKm
                out[out.count - 1] = last
            } else {
                out.append(leg)
            }
        }
        return out
    }

    /// The legs worth showing, two or more; empty for a ride without a break. Moving the bike to the air pump isn't a leg.
    public static func shown(_ legs: [RideLeg]) -> [RideLeg] {
        let kept = stretches(legs).filter { $0.km >= minKm && $0.seconds >= minSeconds }
        return kept.count > 1 ? kept : []
    }

    public static func stops(_ shown: [RideLeg]) -> [RideStop] {
        zip(shown, shown.dropFirst()).map { RideStop(fromS: $0.toS, toS: $1.fromS) }
    }

    /// Which fill-up was made at each stop, both by index: the first one noticed during the stop or just after it.
    public static func fuelStops(_ stops: [RideStop], fillsAtS: [Double]) -> [Int: Int] {
        var out: [Int: Int] = [:]
        for (f, at) in fillsAtS.enumerated().sorted(by: { $0.element < $1.element }) {
            if let i = stops.indices.first(where: { out[$0] == nil && at >= stops[$0].fromS && at <= stops[$0].toS + fuelGraceS }) { out[i] = f }
        }
        return out
    }

    /// The legs before and from `atS`, the second ones counted from there. Nil when that leaves nothing on one side. The
    /// kilometres, shifts and top speeds go with their legs, so the two rides come to exactly what the one had.
    public static func split(_ legs: [RideLeg], atS: Double) -> (first: [RideLeg], second: [RideLeg])? {
        var first = legs.filter { $0.fromS < atS }
        let second = legs.filter { $0.fromS >= atS }.map { l -> RideLeg in
            var l = l
            l.fromS -= atS
            l.toS -= atS
            return l
        }
        guard !first.isEmpty, !second.isEmpty else { return nil }
        first[first.count - 1].unheardKm = nil
        return (first, second)
    }
}
