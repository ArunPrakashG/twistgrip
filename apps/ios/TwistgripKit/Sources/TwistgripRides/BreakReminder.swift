import Foundation

/// How long the rider has gone without a real stop, for the break reminder. A port of Android's `BreakReminder`. Lights
/// and traffic don't count as a stop, and neither does a quick fill-up: only `restMs` without moving does. Frames missing
/// for that long count as one too, since nobody knows what happened in between.
public struct BreakReminder: Sendable {
    /// The same break a long trip counts.
    public static let restMs = Int64(LongTripMath.restS * 1000)
    /// Crawling along, there is nowhere to stop: the road is open again after this long at this speed.
    static let steadyKmh = 30
    static let steadyMs: Int64 = 15_000

    private var since: Int64 = 0, lastMoving: Int64 = 0, steadySince: Int64 = 0
    private var reminded = false

    public init() {}

    /// Minutes ridden without a stop when it is time to say so, once per stretch; nil otherwise.
    public mutating func onFrame(speed: Int, nowMs now: Int64, on: Bool, afterMin: Int) -> Int? {
        if speed >= LongTripMath.movingKmh {
            if lastMoving == 0 || now - lastMoving >= Self.restMs { since = now; reminded = false }
            lastMoving = now
        }
        if speed < Self.steadyKmh { steadySince = 0 } else if steadySince == 0 { steadySince = now }
        guard on, !reminded, since != 0, now - since >= Int64(afterMin) * 60_000 else { return nil }
        guard steadySince != 0, now - steadySince >= Self.steadyMs else { return nil }
        reminded = true
        return Int((now - since) / 60_000)
    }

    public static func alert(minutes: Int, atMs: Int64) -> FiredAlert {
        FiredAlert(kind: .breakReminder, source: .twistgrip, title: "Time for a break?",
                   detail: "\(minutes) min of riding since your last stop.", atMs: atMs)
    }
}
