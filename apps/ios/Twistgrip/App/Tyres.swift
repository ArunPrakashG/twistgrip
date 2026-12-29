import Foundation
import TwistgripProtocol

/// One tyre as the bike last gave it: live now, or kept from `at`, when the bike was on or its sensor awake.
struct Tyre: Equatable {
    let psi: Int
    let tempC: Int?
    let live: Bool
    let at: Date

    /// Under the rider's own alert level, which the low-tyre alert uses too.
    func low(_ alertPsi: Int) -> Bool { psi < alertPsi }

    /// "today 8:12 AM", "yesterday 8:12 AM", "21 Dec 8:12 AM".
    static func when(_ d: Date) -> String {
        let time = d.formatted(date: .omitted, time: .shortened), cal = Calendar.current
        if cal.isDateInToday(d) { return "today \(time)" }
        if cal.isDateInYesterday(d) { return "yesterday \(time)" }
        return "\(d.formatted(.dateTime.day().month(.abbreviated))) \(time)"
    }
}

/// The last pressure and temperature the rider's own bike gave for each tyre, kept on the phone so they can be read
/// with the bike off. The demo's are never kept.
struct TyreMemory {
    private static let key = "lastTyres"
    /// Written at most this often while the figures stand still, so the time shown is right to the minute.
    private static let saveEvery: TimeInterval = 60
    private var kept: [String: [Double]]        // "front"/"rear": psi, °C, seconds since 1970
    private var saved: [String: Date] = [:]
    private let defaults: UserDefaults

    init(_ defaults: UserDefaults = .standard) {
        self.defaults = defaults
        kept = defaults.dictionary(forKey: Self.key) as? [String: [Double]] ?? [:]
        // Last readings to look at in the simulator, front then rear: `-previewTyres 33,21`.
        if let p = LaunchArgs.value("-previewTyres")?.split(separator: ",").compactMap({ Double($0) }), p.count == 2 {
            let at = Date().addingTimeInterval(-7200).timeIntervalSince1970
            kept = ["front": [p[0], 29, at], "rear": [p[1], 31, at]]
        }
    }

    subscript(rear rear: Bool) -> Tyre? {
        guard let v = kept[rear ? "rear" : "front"], v.count == 3 else { return nil }
        return Tyre(psi: Int(v[0]), tempC: Int(v[1]), live: false, at: Date(timeIntervalSince1970: v[2]))
    }

    mutating func take(_ t: Telemetry, at now: Date) {
        for rear in [false, true] {
            guard let new = Self.live(t, rear: rear, at: now) else { continue }
            let name = rear ? "rear" : "front", old = self[rear: rear]
            let same = old?.psi == new.psi && old?.tempC == new.tempC
            if same, let s = saved[name], now.timeIntervalSince(s) < Self.saveEvery { continue }
            kept[name] = [Double(new.psi), Double(new.tempC ?? 0), now.timeIntervalSince1970]
            saved[name] = now
            defaults.set(kept, forKey: Self.key)
        }
    }

    mutating func clear() {
        kept = [:]
        saved = [:]
        defaults.removeObject(forKey: Self.key)
    }

    static func live(_ t: Telemetry, rear: Bool, at now: Date) -> Tyre? {
        guard let psi = t.value(rear ? Field.tpmsRearPsi : Field.tpmsFrontPsi), psi > 0 else { return nil }
        return Tyre(psi: psi, tempC: t.value(rear ? Field.tpmsRearTempC : Field.tpmsFrontTempC), live: true, at: now)
    }
}
