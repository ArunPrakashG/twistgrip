import Foundation

/// Mileage and litres over several rides from the bike's fuel gauge, by the same rules as Android's `EconomyText` and
/// `FuelCost`. The gauge reads in whole points, so it is judged on what it dropped over all the rides together.
public enum GaugeFuel {
    public struct Ride: Sendable {
        public let km: Double
        /// Points of the tank used, by `RideMath.fuelUsedPct`; nil when the gauge was never read.
        public let pct: Int?
        public init(km: Double, pct: Int?) { self.km = km; self.pct = pct }
    }

    /// Below this many points the drop is mostly rounding.
    private static let minPct = 3
    /// No road bike gets near this; a figure above it is the gauge lagging behind the ride.
    private static let maxKmpl = 70.0

    private static func points(_ rides: [Ride]) -> Int { rides.reduce(0) { $0 + ($1.pct ?? 0) } }
    /// Whether the gauge dropped enough over all the rides for `litres` to go by it.
    public static func reads(_ rides: [Ride]) -> Bool { points(rides) >= minPct }

    /// Distance over fuel for every ride with a reading, or nil when the gauge hardly moved over all of them. A short
    /// ride counts even when it shows no drop: the next one shows a step too many.
    public static func kmPerLitre(_ rides: [Ride], litresPerPoint: Double) -> Double? {
        let read = rides.filter { $0.pct != nil }
        let used = read.reduce(0) { $0 + $1.pct! }
        guard used >= minPct else { return nil }
        let kmpl = read.reduce(0) { $0 + $1.km } / (Double(used) * litresPerPoint)
        return kmpl <= maxKmpl ? kmpl : nil
    }

    /// What most of the rides return: a band when nearly all of them moved the gauge enough to have a figure of their own,
    /// else nil. Picking only the thirsty ones out of many short rides would read low.
    public static func usual(_ rides: [Ride], litresPerPoint: Double) -> Usual? {
        let own = rides.compactMap { kmPerLitre([$0], litresPerPoint: litresPerPoint) }
        return Double(own.count) >= Double(rides.filter { $0.pct != nil }.count) * 0.8 ? Usual(own) : nil
    }

    /// Litres the rides burned: by the gauge where it says enough, else from the distance at the bike's `usual`
    /// mileage. Nil when neither can tell.
    public static func litres(_ rides: [Ride], usual: Double?, litresPerPoint: Double) -> Double? {
        let used = points(rides), byGauge = reads(rides)
        let rest = (byGauge ? rides.filter { $0.pct == nil } : rides).reduce(0) { $0 + $1.km }
        let far = usual.flatMap { $0 > 0 && rest > 0 ? rest / $0 : nil }
        guard byGauge || far != nil else { return nil }
        return (byGauge ? Double(used) * litresPerPoint : 0) + (far ?? 0)
    }
}
