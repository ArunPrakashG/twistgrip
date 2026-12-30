import Foundation

/// What a launch is timed over, in km/h. The names match Android's.
public enum LaunchTarget: String, CaseIterable, Codable, Sendable {
    case zeroTo60 = "0-60", zeroTo100 = "0-100", sixtyTo100 = "60-100"

    public var from: Int { self == .sixtyTo100 ? 60 : 0 }
    public var to: Int { self == .zeroTo60 ? 60 : 100 }
    public var label: String { "\(from)–\(to)" }

    /// The speeds a run's splits are read at: thirds of the way, to the nearest ten.
    public var marks: [Int] {
        let span = to - from
        return [from + span / 3, from + span * 2 / 3].map { ($0 + 5) / 10 * 10 } + [to]
    }
}

/// A run's speed at a moment, in ms since its clock started.
public struct LaunchPoint: Codable, Equatable, Sendable {
    public let ms: Int
    public let kmh: Int
    public init(ms: Int, kmh: Int) { self.ms = ms; self.kmh = kmh }
}

/// A bike's best over one target, with the run that set it.
public struct LaunchBest: Codable, Equatable, Sendable {
    public let ms: Int
    public let trace: [LaunchPoint]
    public init(ms: Int, trace: [LaunchPoint]) { self.ms = ms; self.trace = trace }
}

/// Times a launch from the bike's own speed frames, about ten a second, with the moment the target was crossed read
/// between two of them, which is good to about a tenth of a second. The same rules as Android's `Launch`, and one more:
/// a second without speed ends a run, because the crossing could be anywhere in it.
public struct LaunchTimer: Equatable, Sendable {
    public struct Result: Equatable, Sendable {
        public let ms: Int
        /// The best there is now, this run's own when it set one. Nil when there is none.
        public let bestMs: Int?
        public let newBest: Bool
        /// What the bike's own 0–60 timer says, in ms.
        public let clusterMs: Int?
        /// Timed on the demo bike, so it was shown and not kept.
        public let demo: Bool
    }

    public enum Stop: Equatable, Sendable { case braked, slowed, tooLong, quiet }

    public enum State: Equatable, Sendable {
        case idle
        /// Waiting to stand still or, rolling, to drop under the start speed.
        case armed
        /// The next move starts the clock.
        case ready
        case running(startMs: Int64)
        case done(Result)
        case cancelled(Stop)
    }

    public static let maxRunMs: Int64 = 30_000
    static let quietMs: Int64 = 1_000

    public private(set) var target: LaunchTarget
    public private(set) var state: State = .idle
    public private(set) var trace: [LaunchPoint] = []
    private var last: (ms: Int64, kmh: Int)?

    public init(target: LaunchTarget = .zeroTo60) { self.target = target }

    public static func == (a: LaunchTimer, b: LaunchTimer) -> Bool { a.target == b.target && a.state == b.state && a.trace == b.trace }

    /// Whether a frame can change anything.
    public var busy: Bool {
        switch state {
        case .armed, .ready, .running: return true
        case .idle, .done, .cancelled: return false
        }
    }

    public mutating func arm(_ t: LaunchTarget) {
        target = t
        trace = []
        last = nil
        state = .armed
    }

    public mutating func reset(to t: LaunchTarget? = nil) {
        if let t { target = t }
        trace = []
        last = nil
        state = .idle
    }

    /// The bike has gone quiet. A run ends; one still waiting to start waits for the bike to come back.
    public mutating func lost() {
        last = nil
        if case .running = state { state = .cancelled(.quiet) } else if state == .ready { state = .armed }
    }

    /// Any frame, with `kmh` only when it carried the speed: the others would put an old speed at a later time. Returns
    /// the run when it is a new best to keep, which only the rider's own bike sets.
    public mutating func push(kmh: Int?, braking: Bool, nowMs: Int64, best: LaunchBest?, clusterDeciS: Int?, demo: Bool) -> LaunchBest? {
        guard busy else { return nil }
        if case .running = state, braking { state = .cancelled(.braked); return nil }
        guard let kmh else { return nil }
        if let l = last, nowMs - l.ms > Self.quietMs { lost() }
        let before = last
        last = (nowMs, kmh)

        switch state {
        case .armed:
            if below(kmh) { state = .ready }
        case .ready:
            guard !below(kmh), let before else { return nil }
            // A standing start counts from the last frame at rest, a rolling one from the crossing.
            let start = target.from == 0 ? before.ms : Self.cross(before, (nowMs, kmh), at: target.from)
            trace = [LaunchPoint(ms: 0, kmh: target.from), LaunchPoint(ms: Int(nowMs - start), kmh: kmh)]
            state = .running(startMs: start)
            if kmh >= target.to { return finish(start, Self.cross(before, (nowMs, kmh), at: target.to), best, clusterDeciS, demo) }
        case .running(let start):
            guard let before else { return nil }
            if nowMs - start > Self.maxRunMs { state = .cancelled(.tooLong); return nil }
            if kmh < before.kmh - 5 { state = .cancelled(.slowed); return nil }
            trace.append(LaunchPoint(ms: Int(nowMs - start), kmh: kmh))
            if kmh >= target.to { return finish(start, Self.cross(before, (nowMs, kmh), at: target.to), best, clusterDeciS, demo) }
        case .idle, .done, .cancelled:
            break
        }
        return nil
    }

    private func below(_ kmh: Int) -> Bool { target.from == 0 ? kmh == 0 : kmh < target.from }

    /// When the speed passed `at` between two frames, on a straight line.
    private static func cross(_ a: (ms: Int64, kmh: Int), _ b: (ms: Int64, kmh: Int), at: Int) -> Int64 {
        guard b.kmh > a.kmh else { return b.ms }
        let share = Double(at - a.kmh) / Double(b.kmh - a.kmh)
        return a.ms + Int64(Double(b.ms - a.ms) * min(max(share, 0), 1))
    }

    private mutating func finish(_ start: Int64, _ end: Int64, _ best: LaunchBest?, _ clusterDeciS: Int?, _ demo: Bool) -> LaunchBest? {
        let ms = Int(max(end - start, 1))
        let new = !demo && (best.map { ms < $0.ms } ?? true)
        let cluster = target == .zeroTo60 ? clusterDeciS.flatMap { $0 > 0 ? $0 * 100 : nil } : nil
        state = .done(Result(ms: ms, bestMs: new ? ms : best?.ms, newBest: new, clusterMs: cluster, demo: demo))
        return new ? LaunchBest(ms: ms, trace: trace) : nil
    }

    /// When a run passed `kmh`, read between the two points around it. Nil before it has.
    public static func reached(_ kmh: Int, in trace: [LaunchPoint]) -> Int? {
        guard let i = trace.firstIndex(where: { $0.kmh >= kmh }) else { return nil }
        guard i > 0 else { return trace[i].ms }
        let a = trace[i - 1], b = trace[i]
        return a.ms + (b.ms - a.ms) * (kmh - a.kmh) / (b.kmh - a.kmh)
    }

    /// "4.8". Ten readings a second don't tell a hundredth apart.
    public static func seconds(_ ms: Int) -> String {
        let tenths = (ms + 50) / 100
        return "\(tenths / 10).\(tenths % 10)"
    }
}
