import Foundation
import TwistgripProtocol

/// What has to be read off every frame of a ride, because its samples show only one moment in each second: the highest
/// speed and revs, and the upshifts with the revs they were made at. Mirrors Android's `rides/RideCounts.kt`, without its
/// count of brake presses, which the iPhone app takes from the samples.
public struct RideCounts: Sendable {
    /// An upshift out of `gear`, and the highest revs in the moment before it with the speed they were at.
    public struct Shift: Codable, Equatable, Sendable {
        public let gear: Int
        public let kmh: Int
        public let rpm: Int
        /// The throttle was held open up to the shift, as without the clutch: with it, the throttle is rolled off before
        /// the lever moves. The bike never says whether the clutch was pulled. Nil with too few throttle
        /// readings to tell, and on shifts kept before the app looked.
        public let open: Bool?
        public init(gear: Int, kmh: Int, rpm: Int, open: Bool? = nil) { self.gear = gear; self.kmh = kmh; self.rpm = rpm; self.open = open }
    }

    private static let shiftWindowMs: Int64 = 700
    private static let minShiftKmh = 10
    private static let openThrottlePct = 20

    public private(set) var topKmh = 0
    public private(set) var maxRpm = 0
    public private(set) var shifts: [Shift] = []

    private var speed = Steady(), revs = Steady()
    /// Speed and revs now, with a reading no other frame bears out left out; nil before the first.
    public var kmh: Int? { speed.value }
    public var rpm: Int? { revs.value }

    private var braking = false, brakedSince = false
    /// The geared position last seen, 1...6; nil in neutral and before the first status frame.
    private var gear: Int?
    /// Speed and revs over the last `shiftWindowMs`, for the revs a shift was made at.
    private var run: [(ms: Int64, kmh: Int, rpm: Int)] = []
    /// And the throttle, for whether it closed before the shift.
    private var throttle: [(ms: Int64, pct: Int)] = []

    /// A ride that carries on after a break starts from what it had.
    public init(topKmh: Int = 0, maxRpm: Int = 0, shifts: [Shift] = []) { self.topKmh = topKmh; self.maxRpm = maxRpm; self.shifts = shifts }

    /// One decoded frame. Speed and revs count only when `live` says this frame carries them.
    public mutating func push(_ t: Telemetry, live: Bool, atMs: Int64) {
        if live, let v = t.value(Field.speedKmh), let r = t.value(Field.rpm) {
            if speed.push(atMs, v) { topKmh = max(topKmh, speed.value ?? 0) }
            if revs.push(atMs, r) { maxRpm = max(maxRpm, revs.value ?? 0) }
            run.append((atMs, speed.value ?? v, revs.value ?? r))
        }
        run.removeAll { atMs - $0.ms > Self.shiftWindowMs }
        if let pct = t.value(Field.throttlePct) { throttle.append((atMs, pct)) }
        throttle.removeAll { atMs - $0.ms > Self.shiftWindowMs }
        if let b = t.value(Field.brake) {
            braking = b != 0
            if braking { brakedSince = true }
        }
        if let g = t.gear { shift(to: (1...6).contains(g) ? g : nil, t) }
    }

    private mutating func shift(to now: Int?, _ t: Telemetry) {
        guard now != gear else { return }
        if let from = gear, now == from + 1, (t.value(Field.speedKmh) ?? 0) >= Self.minShiftKmh {
            let top = run.max { $0.rpm < $1.rpm }
            shifts.append(Shift(gear: from, kmh: top?.kmh ?? t.value(Field.speedKmh) ?? 0, rpm: top?.rpm ?? t.value(Field.rpm) ?? 0,
                                open: throttle.count < 2 ? nil : throttle.allSatisfy { $0.pct >= Self.openThrottlePct }))
        }
        gear = now
    }

    /// Whether the brake was on at any time since this was last asked, so a tap between two samples shows in the second.
    public mutating func braked() -> Bool {
        defer { brakedSince = braking }
        return brakedSince
    }

    /// A reading that one odd frame can't move: the middle one of the last three, while they come quickly. A frame can
    /// be wrong and still pass its checksum. Readings too far apart to bear each other out are taken as they are.
    private struct Steady: Sendable {
        private static let steadyMs: Int64 = 500
        private var a = 0, b = 0
        private var bMs: Int64?
        private var n = 0
        private(set) var value: Int?

        /// Takes a reading. False for the very first, which nothing bears out yet.
        mutating func push(_ atMs: Int64, _ x: Int) -> Bool {
            let first = bMs == nil
            if let bMs, atMs - bMs >= Self.steadyMs { n = 0 }
            switch n {
            case 0: value = x
            case 1: value = min(b, x)
            default: value = max(min(a, b), min(max(a, b), x))
            }
            a = b; b = x; bMs = atMs
            if n < 2 { n += 1 }
            return !first
        }
    }
}
