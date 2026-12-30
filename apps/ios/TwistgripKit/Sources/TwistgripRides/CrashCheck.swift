import Foundation

/// What the rider said about a hard knock. Until they say so it is never a crash.
public enum CrashAnswer: String, Codable, Sendable {
    case asked = "Asked", falseAlarm = "FalseAlarm", cameOff = "CameOff"

    public var title: String {
        switch self {
        case .asked: return "Hard knock, not answered"
        case .falseAlarm: return "Hard knock, false alarm"
        case .cameOff: return "You came off"
        }
    }
}

/// One hard knock followed by a sudden stop. The figures are the bike's own, from just before it.
public struct CrashRecord: Codable, Equatable, Identifiable, Sendable {
    public static let noteMax = 280

    /// When it was. No two are closer than a tumble, so it also names the record and finds its alert.
    public let atMs: Int64
    public let speedKmh: Int
    /// Nil when the bike hadn't given one; 0 is neutral.
    public let gear: Int?
    /// From the knock to the bike reading 0.
    public let stopMs: Int64
    /// The bike has moved since.
    public var moved = false
    public var answer = CrashAnswer.asked
    public var note = "" { didSet { note = Self.trimmed(note) } }

    public init(atMs: Int64, speedKmh: Int, gear: Int?, stopMs: Int64) {
        self.atMs = atMs
        self.speedKmh = speedKmh
        self.gear = gear
        // The cluster updates ten times a second, so a stop can't be timed closer than that.
        self.stopMs = max(100, stopMs)
    }

    public var id: Int64 { atMs }
    public var at: Date { Date(timeIntervalSince1970: Double(atMs) / 1000) }
    /// The name of the record whose alert was logged at `d`.
    public static func id(at d: Date) -> Int64 { Int64((d.timeIntervalSince1970 * 1000).rounded()) }

    private static func trimmed(_ s: String) -> String { String(s.trimmingCharacters(in: .whitespacesAndNewlines).prefix(noteMax)) }
}

/// Tells a hard knock and a sudden stop from the rest of a ride. Android's `alerts/CrashCheck.kt`, without the sensor.
///
/// None of these limits has been tried in a real crash. They lean towards asking: a wrong question costs one tap.
public struct CrashCheck: Sendable {
    /// Hard braking stays under 1 g and most potholes, felt through a pocket, under 3.
    public static let knockG = 4.0
    /// Slower than this the bike was being walked or parked.
    static let minKmh = 15
    /// The speed "before it" is the fastest the bike read in this long up to the knock.
    static let beforeMs: Int64 = 2_000
    /// From the knock to a standstill. Braking for a light after a pothole takes longer from most speeds.
    static let stopWithinMs: Int64 = 5_000
    /// And it stays there this long before anything is asked.
    static let stillMs: Int64 = 5_000
    /// Knocks this close together are one tumble.
    static let tumbleMs: Int64 = 2_000
    /// Faster than being picked up and pushed.
    static let movingKmh = 5
    private static let kept = 256

    private struct Reading { let atMs: Int64, speedKmh: Int, gear: Int? }
    private struct Knock { let atMs: Int64, speedKmh: Int, gear: Int?; var stopAt: Int64? }

    /// The last seconds of the bike's own speed and gear.
    private var readings: [Reading] = []
    private var knock: Knock?

    public init() {}

    /// A knock is waiting to see whether the bike stops, and stays there.
    public var waiting: Bool { knock != nil }
    /// The bike has stopped after it.
    public var stopped: Bool { knock?.stopAt != nil }

    /// Every frame from the bike. A record comes back when it is time to ask.
    public mutating func onFrame(speedKmh: Int?, gear: Int?, nowMs: Int64) -> CrashRecord? {
        guard let speed = speedKmh else { return onQuiet(nowMs: nowMs) }
        if readings.count == Self.kept { readings.removeFirst(Self.kept / 2) }
        readings.append(Reading(atMs: nowMs, speedKmh: speed, gear: gear))
        guard let k = knock else { return nil }
        if k.stopAt != nil {
            if speed > Self.movingKmh { knock = nil }
        } else if nowMs - k.atMs > Self.stopWithinMs {
            knock = nil
        } else if speed == 0, nowMs >= k.atMs {
            knock?.stopAt = nowMs
        }
        return onQuiet(nowMs: nowMs)
    }

    /// The phone felt a knock over the limit. False when the bike wasn't riding, or it is part of the last one.
    @discardableResult
    public mutating func onKnock(atMs: Int64) -> Bool {
        if let k = knock, atMs - k.atMs < Self.tumbleMs { return false }
        let before = readings.filter { $0.atMs >= atMs - Self.beforeMs && $0.atMs <= atMs }
        guard let last = before.last, let top = before.map(\.speedKmh).max(), top >= Self.minKmh else { return false }
        // A reading of the sensor can be handed over late, with the stop already seen.
        knock = Knock(atMs: atMs, speedKmh: top, gear: last.gear, stopAt: readings.first { $0.atMs >= atMs && $0.speedKmh == 0 }?.atMs)
        return true
    }

    /// Time passing. The cluster can go dark in a crash, so the wait can't depend on its frames.
    public mutating func onQuiet(nowMs: Int64) -> CrashRecord? {
        guard let k = knock else { return nil }
        guard let stop = k.stopAt else {
            // Not a word from the bike since: nothing says it stopped.
            if nowMs - k.atMs > Self.stopWithinMs + Self.stillMs { knock = nil }
            return nil
        }
        guard nowMs - stop >= Self.stillMs else { return nil }
        knock = nil
        return CrashRecord(atMs: k.atMs, speedKmh: k.speedKmh, gear: k.gear, stopMs: stop - k.atMs)
    }

    public mutating func reset() { self = CrashCheck() }
}

/// With a question open, the bike moving again is worth saying, and a minute of riding is the answer: a false alarm.
public struct RodeOn: Sendable {
    public enum News: Equatable, Sendable { case moved, falseAlarm }

    static let answerMs: Int64 = 60_000
    /// A question older than this isn't answered by a later ride.
    static let openMs: Int64 = 60 * 60_000

    public let id: Int64
    private let askedAt: Int64
    private var riddenMs: Int64 = 0
    private var frameAt: Int64

    public init(id: Int64, askedMs: Int64) {
        self.id = id
        askedAt = askedMs
        frameAt = askedMs
    }

    public func old(nowMs: Int64) -> Bool { nowMs - askedAt > Self.openMs }

    public mutating func onFrame(speedKmh: Int, nowMs: Int64) -> News? {
        let since = min(max(nowMs - frameAt, 0), 1_000)
        frameAt = nowMs
        guard speedKmh > CrashCheck.movingKmh else { return nil }
        let first = riddenMs == 0
        riddenMs += max(since, 1)
        if riddenMs >= Self.answerMs { return .falseAlarm }
        return first ? .moved : nil
    }
}
