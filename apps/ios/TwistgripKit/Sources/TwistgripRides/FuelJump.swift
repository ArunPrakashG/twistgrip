import Foundation

/// Spots a fill-up in the fuel gauge. The same rules as Android's `FuelJump`.
///
/// The sender reads several points higher on the side stand than upright, and swings while the bike moves or the key has
/// just been turned. So only a level that has held still counts, and it is compared with the last one that held in the
/// same position, kept across key-offs in `FuelBaseline`.
public struct FuelJump: Sendable {
    /// A level that has held long enough to be believed.
    public struct Settled: Equatable, Sendable {
        let pct: Int, onStand: Bool, sinceMs: Int64
    }

    static let holdMs: Int64 = 20_000
    static let wobble = 1

    private var level: Int?
    private var onStand = false
    private var moving = false
    private var sinceMs: Int64 = 0
    private var counted = false

    public init() {}

    /// The link dropped, or the key went off: what comes next is read afresh.
    public mutating func reset() {
        level = nil
        counted = false
    }

    /// Returns each level once, when it has held.
    public mutating func onFrame(fuelPct: Int?, sideStandDown: Bool?, speedKmh: Int, nowMs: Int64) -> Settled? {
        guard let fuelPct, let stand = sideStandDown else { return nil }
        guard let level, stand == onStand, (speedKmh > 0) == moving, abs(fuelPct - level) <= Self.wobble, nowMs >= sinceMs else {
            self.level = fuelPct
            onStand = stand
            moving = speedKmh > 0
            sinceMs = nowMs
            counted = false
            return nil
        }
        guard !counted, nowMs - sinceMs >= Self.holdMs else { return nil }
        counted = true
        return Settled(pct: fuelPct, onStand: stand, sinceMs: sinceMs)
    }
}

/// The last level that held upright, and on the side stand. Kept for each bike.
public struct FuelBaseline: Equatable, Codable, Sendable {
    /// The gauge went from `fromPct` to `toPct`, and has read that since `atMs`.
    public struct Jump: Equatable, Sendable {
        public let fromPct: Int, toPct: Int, atMs: Int64
        public init(fromPct: Int, toPct: Int, atMs: Int64) { self.fromPct = fromPct; self.toPct = toPct; self.atMs = atMs }

        /// To the half litre: the gauge is no finer than that.
        public func litres(perPoint: Double) -> Double { (Double(toPct - fromPct) * perPoint * 2).rounded() / 2 }
        public var full: Bool { toPct >= FuelBaseline.fullPct }
    }

    static let minPoints = 15
    static let fullPct = 95

    var upright: Int?
    var stand: Int?

    public init() {}

    /// Takes a level that held, and says so when it is a fill-up.
    public mutating func take(_ s: FuelJump.Settled) -> Jump? {
        let before = s.onStand ? stand : upright
        if s.onStand { stand = s.pct } else { upright = s.pct }
        guard let before, s.pct - before >= Self.minPoints else { return nil }
        // The other position's level is from before the fill-up, and would count it again.
        if s.onStand { upright = nil } else { stand = nil }
        return Jump(fromPct: before, toPct: s.pct, atMs: s.sinceMs)
    }
}
