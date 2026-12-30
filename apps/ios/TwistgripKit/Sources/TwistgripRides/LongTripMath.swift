import Foundation

/// Several days' rides put together, by the same rules as Android's `LongTrips`.
public enum LongTripMath {
    /// A trip can't be longer than this: past it, it is a season and not a trip.
    public static let mostDays = 60
    /// Slower than this is standing still, and this long without moving is a break.
    public static let movingKmh = 5
    public static let restS = 600.0

    /// "18 to 20 Dec 2026", "30 Dec 2026 to 2 Jan 2027", "18 Dec 2026"; without the year at the end when `year` is false.
    public static func span(_ from: CalendarDay, _ to: CalendarDay, year: Bool = true) -> String {
        let a = from.parts, b = to.parts
        // A day read against itself is in "this" year, so it comes without one.
        let end = year ? to.text : to.short(today: to)
        if from == to { return end }
        if a.year != b.year { return "\(from.text) to \(to.text)" }
        return a.month != b.month ? "\(from.short(today: from)) to \(end)" : "\(a.day) to \(end)"
    }

    /// The other end moves along rather than leave a trip that ends before it starts, or never ends.
    public static func days(first: CalendarDay, keeping last: CalendarDay) -> ClosedRange<CalendarDay> {
        first...min(max(last, first), first.adding(mostDays - 1))
    }

    public static func days(last: CalendarDay, keeping first: CalendarDay) -> ClosedRange<CalendarDay> {
        max(min(first, last), last.adding(1 - mostDays))...last
    }

    /// The longest stretch without a break, in seconds, from the moments the bike was moving. They are in order and may
    /// span several rides. Nil with none.
    public static func longestS(moving: [Double]) -> Double? {
        guard var since = moving.first else { return nil }
        var last = since, best = 0.0
        for t in moving {
            if t - last >= restS { since = t }
            last = t
            best = max(best, t - since)
        }
        return best
    }
}

/// The fuel a trip used, what it cost, and what that is based on.
public struct TripFuel: Equatable, Sendable {
    public let litres: Double
    public let rupees: Double
    public let basis: String

    /// `fills` are the ones on the trip's days, and they set the price; without a priced one it is `perLitre`. `usual` is
    /// the bike's mileage. Nil when nothing gives a litre figure.
    public init?(rides: [GaugeFuel.Ride], usual: Double?, litresPerPoint: Double, fills: [RunningCost.Fill], perLitre: Double) {
        guard let litres = GaugeFuel.litres(rides, usual: usual, litresPerPoint: litresPerPoint) else { return nil }
        let priced = fills.filter { ($0.pricePerLitre ?? 0) > 0 && $0.litres > 0 }
        let each = priced.isEmpty ? perLitre : priced.reduce(0) { $0 + $1.litres * $1.pricePerLitre! } / priced.reduce(0) { $0 + $1.litres }
        let from = GaugeFuel.reads(rides) ? "the gauge" : "the distance"
        self.litres = litres
        rupees = litres * each
        switch priced.count {
        case 0: basis = "From \(from), at your usual price"
        case 1: basis = "From 1 fill-up on the way and \(from)"
        default: basis = "From \(priced.count) fill-ups on the way and \(from)"
        }
    }
}
