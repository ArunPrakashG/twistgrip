import Foundation

public enum ExpenseKind: String, CaseIterable, Codable, Sendable {
    case service, tyres, insurance, repairs, parts, other

    public var label: String { rawValue.prefix(1).uppercased() + rawValue.dropFirst() }
}

/// Something other than fuel that the rider paid for, as the sums need it.
public struct Spend: Equatable, Sendable {
    public static let usualMonths = 12

    public let kind: ExpenseKind
    public let rupees: Double
    public let paid: CalendarDay
    /// Insurance only: the first day it covers, and for how many months.
    public let starts: CalendarDay?
    public let months: Int?
    public let note: String?

    public init(kind: ExpenseKind, rupees: Double, paid: CalendarDay, starts: CalendarDay? = nil, months: Int? = nil, note: String? = nil) {
        self.kind = kind; self.rupees = rupees; self.paid = paid; self.starts = starts; self.months = months; self.note = note
    }

    /// How much of it counts so far: `days` of the `ofDays` an insurance covers, or all of it.
    public struct Counted: Equatable, Sendable {
        public let rupees: Double
        public var days: Int?
        public var ofDays: Int?
    }

    /// What it adds to a figure that runs from `since` to `today`. Insurance is spread over the days it covers; anything
    /// else counts in full on its date. With no `since` yet, everything up to today does.
    public func counted(since: CalendarDay?, today: CalendarDay) -> Counted {
        guard kind == .insurance else {
            return Counted(rupees: paid <= today && since.map { paid >= $0 } ?? true ? rupees : 0)
        }
        let start = starts ?? paid, end = start.adding(months: max(1, months ?? Self.usualMonths))   // the first day it no longer covers
        let whole = end.number - start.number
        let days = max(0, min(today.adding(1), end).number - max(since ?? start, start).number)
        return Counted(rupees: rupees * Double(days) / Double(whole), days: days, ofDays: whole)
    }
}

/// What a bike costs a kilometre, from the first full tank logged with an odometer reading until now. The same sums as
/// Android's `RunningCost`.
///
/// A fill-up is money for riding still to come, so adding them all up would count a tank too many. Up to the last full
/// tank the pump says exactly what was burned; since then it is the distance at the bike's own economy.
public struct RunningCost: Equatable, Sendable {
    public struct Fill: Sendable {
        public let date: Date
        public let litres: Double
        /// Nil when nobody said what it cost.
        public let pricePerLitre: Double?
        public let odoKm: Double?
        public let full: Bool
        public let fuel: String
        /// The litres were read off the gauge, not the pump.
        public let auto: Bool
        public init(date: Date, litres: Double, pricePerLitre: Double?, odoKm: Double?, full: Bool, fuel: String = Fuels.e20, auto: Bool = false) {
            self.date = date; self.litres = litres; self.pricePerLitre = pricePerLitre; self.odoKm = odoKm; self.full = full
            self.fuel = fuel; self.auto = auto
        }
    }

    /// One tank over a few kilometres gives a wild figure, so it waits for this many.
    public static let minKm = 500.0
    /// With more than this part of the distance worked out from the economy, the figure is marked as an estimate.
    private static let guessedPart = 0.25

    public let since: CalendarDay
    /// It starts at the very first fill-up logged, and not at a later one that was the first to fill the tank.
    public let fromFirstFill: Bool
    public let riddenKm: Double
    /// Nil when no fill-up or ride says what the fuel cost.
    public let fuel: Double?
    public let other: Double
    /// Much of `fuel` is from the gauge or the average economy, and not from the pump.
    public let estimated: Bool

    public var spent: Double? { fuel.map { $0 + other } }
    public var ready: Bool { riddenKm >= Self.minKm && fuel != nil }
    public func perKm(_ rupees: Double) -> Double { rupees / riddenKm }

    /// All of them one bike's. `odoKm` is its odometer now, `kmPerLitre` what it returns, `perLitre` what a litre costs now.
    public init?(fills: [Fill], spends: [Spend], odoKm: Double?, kmPerLitre: Double?, perLitre: Double, today: CalendarDay, in zone: TimeZone = .current) {
        let byTime = fills.sorted { $0.date < $1.date }
        let read = byTime.compactMap { f in f.odoKm.map { (fill: f, km: $0) } }
        guard let first = read.first(where: { $0.fill.full }) ?? read.first else { return nil }
        let now = max(odoKm ?? 0, read.map(\.km).max()!)
        // Only a tank that was full at both ends says what went in between was burned.
        let lastFull = first.fill.full ? read.last { $0.fill.date > first.fill.date && $0.fill.full && $0.km >= first.km } : nil
        let pumped = lastFull.map { last in byTime.filter { $0.date > first.fill.date && $0.date <= last.fill.date } } ?? []
        let rest = max(0, now - (lastFull ?? first).km)
        let burnedSince: Double? = rest <= 0 ? 0 : kmPerLitre.flatMap { $0 > 0 ? rest / $0 * perLitre : nil }
        let since = CalendarDay(first.fill.date, in: zone)
        self.since = since
        fromFirstFill = byTime[0].date == first.fill.date
        riddenKm = max(0, now - first.km)
        fuel = burnedSince.map { $0 + pumped.reduce(0) { $0 + $1.litres * ($1.pricePerLitre ?? perLitre) } }
        other = spends.reduce(0) { $0 + $1.counted(since: since, today: today).rupees }
        estimated = pumped.contains { $0.auto || $0.pricePerLitre == nil } || rest > riddenKm * Self.guessedPart
    }
}

/// Fill-ups and expenses as one file, with the same columns as Android's.
public enum SpendingFile {
    public static let name = "twistgrip-fill-ups-and-expenses.csv"
    public static let header = "date,bike,type,amount_rs,fuel,litres,rs_per_litre,odometer_km,note,covers_from,covers_months"

    /// One line each, oldest first, whichever bike it was for.
    public static func csv(fills: [(bike: String, fill: RunningCost.Fill)], spends: [(bike: String, spend: Spend)], in zone: TimeZone = .current) -> String {
        func n(_ v: Double) -> String { String(format: "%.2f", v) }
        var rows: [(day: CalendarDay, cells: [String])] = fills.sorted { $0.fill.date < $1.fill.date }.map { bike, f in
            let day = CalendarDay(f.date, in: zone)
            return (day, [day.iso, bike, "Fuel", f.pricePerLitre.map { n(f.litres * $0) } ?? "", f.fuel, n(f.litres), f.pricePerLitre.map(n) ?? "",
                          f.odoKm.map { String(format: "%.1f", $0) } ?? "", f.auto ? "from the gauge" : "", "", ""])
        }
        rows += spends.map { bike, s in
            (s.paid, [s.paid.iso, bike, s.kind.label, n(s.rupees), "", "", "", "", s.note ?? "", s.starts?.iso ?? "", s.months.map(String.init) ?? ""])
        }
        // The sort keeps no order of its own for the same day, so the place in the list settles it.
        let sorted = rows.enumerated().sorted { ($0.element.day, $0.offset) < ($1.element.day, $1.offset) }
        return ([header] + sorted.map { $0.element.cells.map(quoted).joined(separator: ",") }).joined(separator: "\n") + "\n"
    }

    private static func quoted(_ cell: String) -> String {
        cell.contains { $0 == "," || $0 == "\"" || $0.isNewline } ? "\"" + cell.replacingOccurrences(of: "\"", with: "\"\"") + "\"" : cell
    }
}
