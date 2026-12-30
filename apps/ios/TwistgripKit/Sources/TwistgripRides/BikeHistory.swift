import Foundation

/// What the phone holds on one bike that a buyer or a workshop may want to see. The same rules as Android's
/// `report/BikeHistory.kt`. Routes, places, speeds and crash checks have no way in, so no switch can let them out.
public struct BikeHistory: Equatable, Sendable {
    /// What the bike's odometer said, and when.
    public struct Reading: Equatable, Sendable {
        public let at: Date
        public let km: Double
        public init(at: Date, km: Double) { self.at = at; self.km = km }
    }

    /// A service the owner logged. `km` is known when the odometer was read that day, or typed with it.
    public struct Service: Equatable, Sendable {
        public let day: CalendarDay
        public var km: Double?
        public let what: String
    }

    public let bike: String
    public let owner: String
    /// The oldest first.
    public let readings: [Reading]
    /// The newest first, like `spending`.
    public let services: [Service]
    /// Between full tanks the owner logged litres for; nil without two of them.
    public let kmPerLitre: Double?
    public let economyKm: Double
    public let fillUps: Int
    /// Tyres, repairs and parts. Never insurance.
    public let spending: [Spend]
    private let zone: TimeZone

    /// `lastService` is the one the service reminder counts from.
    public init(bike: String, owner: String, readings: [Reading], fills: [PumpMileage.Fill], spends: [Spend],
                lastService: Reading? = nil, in zone: TimeZone = .current) {
        self.bike = bike
        self.owner = owner.trimmingCharacters(in: .whitespacesAndNewlines)
        self.zone = zone
        let all = (readings + fills.compactMap { f in f.odoKm.map { Reading(at: f.date, km: $0) } }).sorted { $0.at < $1.at }
        self.readings = all

        // The odometer that day, from whatever read it last.
        let byDay = Dictionary(all.map { (CalendarDay($0.at, in: zone), $0.km) }, uniquingKeysWith: { $1 })
        var done = spends.filter { $0.kind == .service }.map { Service(day: $0.paid, km: byDay[$0.paid], what: $0.note ?? "Service") }
        if let s = lastService {
            let on = CalendarDay(s.at, in: zone)
            if let same = done.firstIndex(where: { $0.day == on }) { done[same].km = s.km } else { done.append(Service(day: on, km: s.km, what: "Service")) }
        }
        services = done.sorted { $0.day > $1.day }

        let legs = PumpMileage.legs(fills).filter(\.measured)
        kmPerLitre = PumpMileage.average(legs)
        economyKm = legs.reduce(0) { $0 + $1.km }
        fillUps = legs.reduce(0) { $0 + $1.fills }
        spending = spends.filter { [.tyres, .repairs, .parts].contains($0.kind) }.sorted { $0.paid > $1.paid }
    }

    public func day(_ r: Reading) -> CalendarDay { CalendarDay(r.at, in: zone) }

    /// The most whole days that went by with no reading.
    public var longestGapDays: Int { zip(readings, readings.dropFirst()).map { day($1).number - day($0).number }.max() ?? 0 }

    /// The odometer reads in tenths, and a ride's first and last readings can cross over by one.
    static let dropKm = 1.0

    /// Where the odometer read less than it had before: another cluster, or something a buyer should ask about.
    public var drops: [Reading] { zip(readings, readings.dropFirst()).filter { $1.km < $0.km - Self.dropKm }.map(\.1) }
}

/// What the owner chose to put in. The amounts and the name start off.
public struct ReportChoice: Equatable, Sendable {
    public var odometer = true
    public var services = true
    public var economy = true
    public var spending = false
    public var name = false
    public init() {}

    /// Whether anything but the name would be in the report.
    public func says(_ h: BikeHistory) -> Bool {
        odometer && !h.readings.isEmpty || services && !h.services.isEmpty || economy && h.kmPerLitre != nil || spending && !h.spending.isEmpty
    }
}
