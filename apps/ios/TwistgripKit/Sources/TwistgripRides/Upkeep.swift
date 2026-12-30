import Foundation

/// One time the chain was lubed, by the odometer.
public struct Lube: Codable, Equatable, Hashable, Sendable, Identifiable {
    public let at: Date
    public let km: Double
    public var id: Lube { self }
    public init(at: Date, km: Double) { self.at = at; self.km = km }
}

/// One bike's chain and service as the rider logs them, and the reminders already given. The bike knows nothing about
/// its chain and sends only a flag for its service, so both are counted on the odometer. The same rules as Android's
/// `ChainCare`, `ServicePlan` and `Watch`.
public struct Upkeep: Codable, Equatable, Sendable {
    /// Every lube logged, the latest on the odometer first.
    public private(set) var lubes: [Lube] = []
    public private(set) var lubeEveryKm = 500
    /// The odometer at the last service, and when it was.
    public private(set) var serviceKm: Double?
    public private(set) var serviceAt: Date?
    public private(set) var serviceEveryKm = 5_000

    /// The lube the reminder was last given for, so it comes once for each.
    private var lubeSaidFor: Double?
    /// The odometer to say it again at, after "Remind me in 50 km".
    private var lubeAgainAtKm: Double?
    private var serviceSaidFor: Double?

    public init() {}

    // MARK: Chain

    /// The reminder comes when the distance is up, so a lube within a tenth of it more is still on time.
    private static let late = 1.1
    /// Lubes the bars and the count look back on.
    public static let shown = 6
    public static let lubeSoonKm = 100.0
    public static let againKm = 50.0
    public static let lubeSteps = [300, 400, 500, 600, 800]
    public static let lubeRange = 100...5_000

    public var lastLube: Lube? { lubes.first }
    /// How far each lube came after the one before it, oldest first.
    public var gaps: [Double] { zip(lubes, lubes.dropFirst()).map { $0.km - $1.km }.reversed() }
    public func isLate(_ gapKm: Double) -> Bool { gapKm > Double(lubeEveryKm) * Self.late }

    public func sinceLubeKm(_ odoKm: Double) -> Double? { lastLube.map { max(0, odoKm - $0.km) } }
    public func lubeToGoKm(_ odoKm: Double) -> Double? { sinceLubeKm(odoKm).map { Double(lubeEveryKm) - $0 } }

    /// "5 of the last 6 on time"; nil until there are two lubes to measure between.
    public var onTime: String? {
        let recent = gaps.suffix(Self.shown), good = recent.filter { !isLate($0) }.count
        if recent.isEmpty { return nil }
        return recent.count == 1 ? "The last one was \(good == 1 ? "on time" : "late")" : "\(good) of the last \(recent.count) on time"
    }

    /// Keeps `new`, in place of `old` when the rider changed one. Two at the same reading are the same lube.
    public mutating func log(_ new: Lube, replacing old: Lube? = nil) {
        lubes = (lubes.filter { $0 != old && abs($0.km - new.km) >= 1 } + [new]).sorted { $0.km > $1.km }
    }

    public mutating func remove(_ lube: Lube) { lubes.removeAll { $0 == lube } }

    public mutating func setLubeEvery(_ km: Int) {
        guard km != lubeEveryKm, Self.lubeRange.contains(km) else { return }
        lubeEveryKm = km
        // The reminder was for the old distance.
        lubeSaidFor = nil
        lubeAgainAtKm = nil
    }

    public mutating func remindLubeAgain(from odoKm: Double) { lubeAgainAtKm = odoKm + Self.againKm }

    // MARK: Service

    public static let serviceSoonKm = 300.0
    /// How long before the service its reminder comes.
    public static let serviceWarnKm = 1_500
    public static let serviceRange = 500...20_000

    public var nextServiceKm: Double? { serviceKm.map { $0 + Double(serviceEveryKm) } }
    public func serviceToGoKm(_ odoKm: Double) -> Double? { nextServiceKm.map { $0 - odoKm } }

    public mutating func logService(at date: Date, km: Double, everyKm: Int) {
        serviceKm = km
        serviceAt = date
        serviceEveryKm = min(max(everyKm, Self.serviceRange.lowerBound), Self.serviceRange.upperBound)
        serviceSaidFor = nil
    }

    // MARK: Reminders

    /// What to tell the rider at this odometer reading, each once: a lube when its distance is up, and a service when
    /// it's close. Only ever asked with the rider's own bike's odometer.
    public mutating func reminders(at odoKm: Double, nowMs: Int64, hasChain: Bool = true) -> [FiredAlert] {
        var out: [FiredAlert] = []
        if hasChain, let last = lastLube, let since = sinceLubeKm(odoKm) {
            let at = lubeSaidFor == last.km ? lubeAgainAtKm : last.km + Double(lubeEveryKm)
            if let at, odoKm >= at {
                lubeSaidFor = last.km
                lubeAgainAtKm = nil
                out.append(FiredAlert(kind: .chainLube, source: .twistgrip, title: "Chain lube due",
                                      detail: "\(Self.km(since)) since the last one on \(Self.day(last.at)).", atMs: nowMs))
            }
        }
        if let serviceKm, serviceSaidFor != serviceKm, let toGo = serviceToGoKm(odoKm), Int(toGo) <= Self.serviceWarnKm {
            serviceSaidFor = serviceKm
            out.append(FiredAlert(kind: .service, source: .twistgrip, title: toGo >= 1 ? "Service due in \(Self.km(toGo))" : "Service due",
                                  detail: "At \(Self.km(odoKm)) on the odometer", atMs: nowMs))
        }
        return out
    }

    // MARK: How well it is looked after

    public enum Care: Sendable { case good, soon, due, unknown }

    public func chainCare(_ odoKm: Double?) -> Care { Self.care(odoKm.flatMap(lubeToGoKm), soon: Self.lubeSoonKm) }

    /// `flagged` when the bike's own service reminder is on.
    public func serviceCare(_ odoKm: Double?, flagged: Bool) -> Care {
        flagged ? .due : Self.care(odoKm.flatMap(serviceToGoKm), soon: Self.serviceSoonKm)
    }

    private static func care(_ toGo: Double?, soon: Double) -> Care {
        guard let toGo else { return .unknown }
        return toGo <= 0 ? .due : toGo <= soon ? .soon : .good
    }

    /// The one thing to say about it all. What is due now outranks a good record.
    public func headline(_ odoKm: Double?, flagged: Bool, hasChain: Bool = true) -> String {
        let chain = hasChain ? chainCare(odoKm) : .unknown, service = serviceCare(odoKm, flagged: flagged)
        if chain == .due || service == .due { return "Needs a look" }
        let recent = hasChain ? Array(gaps.suffix(Self.shown)) : [], good = recent.filter { !isLate($0) }.count
        if recent.isEmpty { return chain == .unknown && service == .unknown ? "Waiting for the bike" : "On track" }
        if Double(good) >= Double(recent.count) * 0.8 { return "Well looked after" }
        return good * 2 >= recent.count ? "Mostly on time" : "Chain often late"
    }

    public func summary(_ odoKm: Double?, flagged: Bool, hasChain: Bool = true) -> String {
        let recent = hasChain ? Array(gaps.suffix(Self.shown)) : [], good = recent.filter { !isLate($0) }.count
        let chainToGo = hasChain ? odoKm.flatMap(lubeToGoKm) : nil, serviceToGo = odoKm.flatMap(serviceToGoKm)
        var parts: [String] = []
        if recent.count == 1 {
            parts.append("Chain lubed \(good == 1 ? "on time" : "late") the last time.")
        } else if !recent.isEmpty {
            parts.append("Chain lubed on time \(good) of the last \(recent.count) times.")
        }
        var due: [String] = []
        if let c = chainToGo, c <= 0 { due.append("The chain lube is \(Self.km(-c)) past.") }
        if serviceCare(odoKm, flagged: flagged) == .due { due.append("The service is due.") }
        if due.isEmpty {
            // Only what the odometer can count to.
            let next = [chainToGo.map { ("chain", $0) }, serviceToGo.map { ("service", $0) }].compactMap { $0 }.min { $0.1 < $1.1 }
            if let next { parts.append("Next up: \(next.0) in \(Self.km(next.1)).") }
        }
        parts += due
        return parts.isEmpty ? "The bike hasn't sent its odometer yet, so there is nothing to count from." : parts.joined(separator: " ")
    }

    /// "1,500 km", which never breaks across lines.
    public static func km(_ v: Double) -> String { "\(Int(v.rounded()).formatted(.number.grouping(.automatic)))\u{00A0}km" }
    static func day(_ d: Date) -> String { d.formatted(.dateTime.day().month(.abbreviated)) }
}
