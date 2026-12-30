import Foundation
import Observation
import TwistgripRides

/// The active bike's chain, service and odometer, kept on the phone so they can be read and logged with the bike off,
/// as it usually is when the chain gets its lube. The demo bike never touches them.
@MainActor
@Observable
final class UpkeepStore {
    struct Odometer: Equatable { let km: Double, at: Date }

    static let key = "upkeep"
    static let odoKey = "lastOdometer"
    /// Written at most this often while riding; the last one of a ride is written when the bike goes off.
    private static let saveEvery: TimeInterval = 10

    private(set) var care = Upkeep()
    /// The odometer now, or as the bike last gave it.
    private(set) var odo: Odometer?
    private var savedAt = Date.distantPast
    private let defaults = UserDefaults.standard

    init() { reload() }

    /// Reads the active bike's own, after another took over.
    func reload() {
        care = defaults.data(forKey: Self.key).flatMap { try? JSONDecoder().decode(Upkeep.self, from: $0) } ?? Upkeep()
        let kept = defaults.array(forKey: Self.odoKey) as? [Double]
        odo = kept.flatMap { $0.count == 2 ? Odometer(km: $0[0], at: Date(timeIntervalSince1970: $0[1])) : nil }
        savedAt = .distantPast
        #if DEBUG
        preview()
        #endif
    }

    /// Keeps a lube, in place of `old` when the rider changed one. Its reminder no longer holds.
    func log(_ lube: Lube, replacing old: Lube? = nil) {
        edit { $0.log(lube, replacing: old) }
        AlertCenter.clear(.chainLube)
    }

    func remove(_ lube: Lube) {
        edit { $0.remove(lube) }
        AlertCenter.clear(.chainLube)
    }

    func setLubeEvery(_ km: Int) {
        guard km != care.lubeEveryKm else { return }
        edit { $0.setLubeEvery(km) }
        AlertCenter.clear(.chainLube)
    }

    func logService(at date: Date, km: Double, everyKm: Int) {
        edit { $0.logService(at: date, km: km, everyKm: everyKm) }
        AlertCenter.clear(.service)
    }

    private func edit(_ change: (inout Upkeep) -> Void) {
        change(&care)
        if let d = try? JSONEncoder().encode(care) { defaults.set(d, forKey: Self.key) }
    }

    /// The odometer from the rider's own bike.
    func read(_ km: Double, at now: Date) {
        guard km > 0, odo?.km != km || now.timeIntervalSince(odo?.at ?? .distantPast) > 30 else { return }
        odo = Odometer(km: km, at: now)
        if now.timeIntervalSince(savedAt) >= Self.saveEvery { saveOdo() }
    }

    func saveOdo() {
        guard let odo else { return }
        savedAt = odo.at
        defaults.set([odo.km, odo.at.timeIntervalSince1970], forKey: Self.odoKey)
    }

    /// What is due at this reading. Kept as said before it is, so it never comes twice.
    func reminders(at km: Double, now: Date, hasChain: Bool) -> [FiredAlert] {
        var next = care
        let out = next.reminders(at: km, nowMs: Int64(now.timeIntervalSince1970 * 1000), hasChain: hasChain)
        if !out.isEmpty { edit { $0 = next } }
        return out
    }

    /// "Lubed it" on the reminder: now, at the odometer the bike last gave.
    func lubedNow() {
        guard let odo else { return }
        log(Lube(at: .now, km: odo.km))
    }

    /// "Remind me in 50 km" on the reminder.
    func remindLubeAgain() {
        guard let odo else { return }
        edit { $0.remindLubeAgain(from: odo.km) }
    }

    #if DEBUG
    /// The record on the board to look at in the simulator, with this many km since the last lube: `-previewUpkeep 320`.
    private func preview() {
        guard let since = LaunchArgs.value("-previewUpkeep").flatMap(Double.init) else { return }
        let ago: (Int) -> Date = { Calendar.current.date(byAdding: .day, value: -$0, to: .now)! }
        care = Upkeep()
        for (km, days) in [(5037.0, 130), (5504, 107), (5992, 90), (6682, 65), (7123, 49), (7618, 32), (8092, 16)] { care.log(Lube(at: ago(days), km: km)) }
        care.logService(at: ago(88), km: 6020, everyKm: 5000)
        odo = Odometer(km: 8092 + since, at: .now.addingTimeInterval(-5400))
    }
    #endif
}
