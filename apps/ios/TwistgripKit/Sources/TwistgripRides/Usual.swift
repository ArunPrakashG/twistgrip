import Foundation

/// What most of a list comes to: the middle one, and the band the ones around it fall in. Android's `Usual`.
public struct Usual: Sendable, Equatable {
    public let middle, low, high: Double

    /// The share dropped at each end, so one odd month doesn't stretch the band. At least one goes.
    private static let drop = 0.15
    /// The band is never narrower than this each side of the middle: three alike don't make the fourth unusual.
    private static let slack = 0.10
    static let minimum = 3

    public init?(_ values: [Double]) {
        guard values.count >= Self.minimum else { return nil }
        let v = values.sorted()
        let out = max(1, Int((Double(v.count) * Self.drop).rounded()))
        middle = Self.middle(v)
        low = min(v[out], middle * (1 - Self.slack))
        high = max(v[v.count - 1 - out], middle * (1 + Self.slack))
    }

    static func middle(_ values: [Double]) -> Double {
        let v = values.sorted()
        return v.count % 2 == 1 ? v[v.count / 2] : (v[v.count / 2 - 1] + v[v.count / 2]) / 2
    }
}
