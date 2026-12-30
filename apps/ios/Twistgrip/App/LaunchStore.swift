import Foundation
import Observation
import TwistgripRides

/// The launch timer and the active bike's best times. A run on the demo bike is shown and not kept.
@MainActor
@Observable
final class LaunchStore {
    static let key = "launchBests"

    private(set) var timer = LaunchTimer()
    /// By `LaunchTarget`'s name, which is what they are kept under.
    private(set) var bests: [String: LaunchBest] = [:]
    private let defaults = UserDefaults.standard

    init() { reload() }

    func best(_ t: LaunchTarget) -> LaunchBest? { bests[t.rawValue] }

    /// Reads the active bike's own, after another took over.
    func reload() {
        bests = defaults.data(forKey: Self.key).flatMap { try? JSONDecoder().decode([String: LaunchBest].self, from: $0) } ?? [:]
        if timer.busy { timer.reset() }
        #if DEBUG
        preview()
        #endif
    }

    func arm(_ t: LaunchTarget) { timer.arm(t) }
    func pick(_ t: LaunchTarget) { timer.reset(to: t) }
    func cancel() { timer.reset() }
    /// No frames for a moment.
    func lost() { if timer.busy { timer.lost() } }

    /// Every frame comes through here, so nothing is touched, and no screen drawn again, unless the timer is on.
    func push(kmh: Int?, braking: Bool, at now: Date, clusterDeciS: Int?, demo: Bool) {
        guard timer.busy, kmh != nil || braking else { return }
        let ms = Int64(now.timeIntervalSince1970 * 1000)
        guard let new = timer.push(kmh: kmh, braking: braking, nowMs: ms, best: best(timer.target), clusterDeciS: clusterDeciS, demo: demo) else { return }
        bests[timer.target.rawValue] = new
        if let d = try? JSONEncoder().encode(bests) { defaults.set(d, forKey: Self.key) }
    }

    #if DEBUG
    /// The timer to look at in the simulator, kept nowhere: `-previewLaunch armed` is a real run on the demo bike,
    /// `best` a new best, `slower` a run behind it and `braked` a cancelled one.
    private func preview() {
        guard LaunchArgs.has("-uiPreview"), let what = LaunchArgs.value("-previewLaunch") else { return }
        bests = [:]
        func run(_ t: LaunchTarget, _ perTick: Double, _ demo: Bool = false) {
            timer.arm(t)
            var v = 0.0, ms: Int64 = 0
            while timer.busy, ms < 20_000 {
                if let b = timer.push(kmh: Int(v), braking: what == "braked" && t == .zeroTo60 && v > 40, nowMs: ms, best: best(t), clusterDeciS: 48, demo: demo) { bests[t.rawValue] = b }
                ms += 100
                v += perTick * (1.6 - v / 100)
            }
        }
        if what == "armed" { return timer.arm(.zeroTo60) }
        run(.zeroTo100, 0.95)
        if what == "slower" { run(.zeroTo60, 1.0) }
        run(.zeroTo60, what == "slower" ? 0.85 : 0.95)
    }
    #endif
}
