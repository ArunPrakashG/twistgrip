import Foundation

/// A month or a year of one bike's riding, as it goes on the picture a rider shares. Nil where there is nothing to say.
public struct PictureFigures: Equatable, Sendable {
    public let year: Int
    /// 1 to 12, or nil for the whole year.
    public let month: Int?
    public let km: Double
    public let rides: Int
    /// The days a ride started on, as month × 100 + day.
    public let days: Set<Int>
    /// The longest ride of a month, the longest day of a year.
    public let longestKm: Double
    public let seconds: Double
    public let kmpl: Double?
    /// A year's month with the most distance, once there are two to choose from.
    public let best: Int?
    public let topKmh: Int?
    public let fuelRs: Double?
    /// The first ride there is, as month × 100 + day, when it came after January: the empty months before it are not
    /// months off the bike.
    public let since: Int?
    /// The year isn't over yet.
    public let soFar: Bool

    /// What the corner of a year's picture says about the part of the year it covers; nil for a whole one.
    public var covers: String? {
        let parts = [since.map { "Since \($0 % 100) \(RidePicture.shortMonth($0 / 100))" }, soFar ? "So far" : nil].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    public var name: String { month.map(RidePicture.monthName) ?? String(year) }
}

/// What the rider picked to go on the picture. Speed and money are theirs to add.
public struct PictureOptions: Equatable, Sendable {
    public var mileage = true
    public var best = true
    public var top = false
    public var fuel = false
    public init() {}
}

public struct PictureTile: Equatable, Sendable {
    public let value: String
    public let label: String
}

/// The figures on the picture of a month or a year, by the same rules as Android's `MonthCard` and `YearCard`.
public enum RidePicture {
    public struct Ride: Sendable {
        public let start: Date
        public let km: Double
        public let seconds: Double
        public let topKmh: Int
        /// Points of the tank used, by `RideMath.fuelUsedPct`; nil when the gauge was never read, or not worked out yet.
        public let fuelPct: Int?
        public init(start: Date, km: Double, seconds: Double, topKmh: Int, fuelPct: Int?) {
            self.start = start; self.km = km; self.seconds = seconds; self.topKmh = topKmh; self.fuelPct = fuelPct
        }
    }

    /// What Insights offers when a month or a year is worth sharing.
    public struct Offer: Equatable, Sendable {
        public let year: Int
        public let month: Int?
        public let km: Double
        public let rides: Int
        public let soFar: Bool

        public var title: String {
            if let month { return "\(monthName(month)) is ready to share" }
            return soFar ? "Your \(year) so far" : "Your \(year) is ready to share"
        }
        public var detail: String { "\(distance(km)) km over \(rides == 1 ? "1 ride" : "\(grouped(Double(rides))) rides")" }
    }

    /// How long last month is offered at the start of a new one.
    private static let offerDays = 7
    /// The day of December the year so far is offered from.
    private static let earlyFrom = 25
    /// Below this many points the gauge's drop is mostly rounding, as in Android's `FuelCost`.
    private static let minGaugePct = 3
    /// No road bike gets near this; a figure above it is the gauge lagging behind the ride.
    private static let maxKmpl = 70.0

    /// Months and days as everybody reads them here, whatever calendar the phone shows.
    public static func calendar(_ zone: TimeZone = .current) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    // MARK: Figures

    /// The figures of `year`, or of one `month` of it; nil when nothing was ridden then. `every` holds all the bike's
    /// real rides: the ones outside give its first day and its usual mileage. `pumpKmpl` is the mileage from full tank
    /// to full tank, `price` what a litre costs, nil when the rider hasn't said.
    public static func figures(year: Int, month: Int?, every: [Ride], today: Date, pumpKmpl: Double?, price: Double?,
                               litresPerPoint: Double, calendar cal: Calendar = calendar()) -> PictureFigures? {
        let dated = every.map { ($0, cal.dateComponents([.year, .month, .day], from: $0.start)) }
        let inside = dated.filter { $0.1.year == year && (month == nil || $0.1.month == month) }
        guard !inside.isEmpty else { return nil }
        let rides = inside.map(\.0)
        var byDay: [Int: Double] = [:], byMonth: [Int: Double] = [:]
        for (r, d) in inside {
            byDay[d.month! * 100 + d.day!, default: 0] += r.km
            byMonth[d.month!, default: 0] += r.km
        }
        let top = rides.map(\.topKmh).max() ?? 0
        let first = every.map(\.start).min().map { cal.dateComponents([.year, .month, .day], from: $0) }
        let since = first.flatMap { $0.year == year && $0.month! > 1 ? $0.month! * 100 + $0.day! : nil }
        let usual = pumpKmpl ?? kmPerLitre(every, litresPerPoint: litresPerPoint)
        let cost = price.flatMap { p in litres(rides, usual: usual, litresPerPoint: litresPerPoint).map { $0 * p } }
        return PictureFigures(
            year: year, month: month,
            km: rides.reduce(0) { $0 + $1.km }, rides: rides.count, days: Set(byDay.keys),
            longestKm: (month == nil ? byDay.values.max() : rides.map(\.km).max()) ?? 0,
            seconds: rides.reduce(0) { $0 + $1.seconds },
            kmpl: kmPerLitre(rides, litresPerPoint: litresPerPoint),
            // The earlier month wins a tie, so the picture is the same each time.
            best: month == nil && byMonth.count > 1 ? byMonth.max { ($0.value, $1.key) < ($1.value, $0.key) }?.key : nil,
            topKmh: top > 0 ? top : nil,
            fuelRs: cost.flatMap { $0 >= 1 ? $0 : nil },
            since: month == nil ? since : nil,
            soFar: month == nil && cal.component(.year, from: today) == year)
    }

    /// Distance over fuel for every ride with a gauge reading, or nil when the gauge hardly moved over all of them. A
    /// short ride counts even when it shows no drop: the next one shows a step too many.
    static func kmPerLitre(_ rides: [Ride], litresPerPoint: Double) -> Double? {
        let read = rides.filter { $0.fuelPct != nil }
        let used = read.reduce(0) { $0 + $1.fuelPct! }
        guard used >= minGaugePct else { return nil }
        let kmpl = read.reduce(0) { $0 + $1.km } / (Double(used) * litresPerPoint)
        return kmpl <= maxKmpl ? kmpl : nil
    }

    /// Litres `rides` burned: by the gauge where it says enough over all of them, else from the distance at the bike's
    /// `usual` mileage. Nil when neither can tell.
    static func litres(_ rides: [Ride], usual: Double?, litresPerPoint: Double) -> Double? {
        let read = rides.filter { $0.fuelPct != nil }
        let used = read.reduce(0) { $0 + $1.fuelPct! }
        let byGauge = used >= minGaugePct
        let rest = (byGauge ? rides.filter { $0.fuelPct == nil } : rides).reduce(0) { $0 + $1.km }
        let far = usual.flatMap { $0 > 0 && rest > 0 ? rest / $0 : nil }
        guard byGauge || far != nil else { return nil }
        return (byGauge ? Double(used) * litresPerPoint : 0) + (far ?? 0)
    }

    // MARK: When

    /// The year a picture is about: all through January the one that just ended, if it was ridden.
    public static func currentYear(_ rides: [Ride], today: Date, calendar cal: Calendar = calendar()) -> Int {
        let now = cal.dateComponents([.year, .month], from: today)
        return now.month == 1 && rides.contains { cal.component(.year, from: $0.start) == now.year! - 1 } ? now.year! - 1 : now.year!
    }

    /// Last month in the first week of a new one, the year so far in the last week of December, and the whole year
    /// through January, which December gives way to. Nil once it has been opened (`opened` holds `key`s).
    public static func offer(_ rides: [Ride], today: Date, bike: String, opened: Set<String>, calendar cal: Calendar = calendar()) -> Offer? {
        let now = cal.dateComponents([.year, .month, .day], from: today)
        guard let y = now.year, let m = now.month, let d = now.day else { return nil }
        let year: Int, month: Int?
        if m == 1 { (year, month) = (y - 1, nil) }
        else if m == 12, d >= earlyFrom { (year, month) = (y, nil) }
        else if d <= offerDays { (year, month) = (y, m - 1) }
        else { return nil }
        let soFar = month == nil && year == y
        guard !opened.contains(key(year: year, month: month, soFar: soFar, bike: bike)) else { return nil }
        let inside = rides.filter {
            let c = cal.dateComponents([.year, .month], from: $0.start)
            return c.year == year && (month == nil || c.month == month)
        }
        return inside.isEmpty ? nil : Offer(year: year, month: month, km: inside.reduce(0) { $0 + $1.km }, rides: inside.count, soFar: soFar)
    }

    /// Names one bike's picture. Seeing the year so far doesn't count as seeing the finished one.
    public static func key(year: Int, month: Int?, soFar: Bool, bike: String) -> String {
        "\(year)\(month.map { "-\($0)" } ?? (soFar ? " so far" : ""))/\(bike)"
    }

    // MARK: Text

    /// The figures under the calendar, each with its label, in the order they are drawn.
    public static func tiles(_ f: PictureFigures, _ o: PictureOptions) -> [PictureTile] {
        let whole = f.month == nil
        var out = [
            PictureTile(value: grouped(Double(f.rides)), label: f.rides == 1 ? "RIDE" : "RIDES"),
            PictureTile(value: "\(f.days.count)", label: f.days.count == 1 ? "DAY RIDDEN" : "DAYS RIDDEN"),
            PictureTile(value: "\(distance(f.longestKm)) km", label: whole ? "LONGEST DAY" : "LONGEST"),
            PictureTile(value: riding(f.seconds, wholeHours: whole), label: "RIDING"),
        ]
        if o.mileage, let k = f.kmpl { out.append(.init(value: fixed(k, 1), label: "KM/L")) }
        if o.best, let b = f.best { out.append(.init(value: shortMonth(b), label: "BEST MONTH")) }
        if o.top, let t = f.topKmh { out.append(.init(value: "\(t)", label: "TOP KM/H")) }
        if o.fuel, let r = f.fuelRs { out.append(.init(value: "≈ ₹ \(grouped(r))", label: "FUEL")) }
        return out
    }

    /// Whole kilometres, or with one decimal while it is under ten.
    public static func distance(_ km: Double) -> String { km < 9.95 ? fixed(km, 1) : grouped(km) }

    /// "48 min", "31 h 05"; for a year whole hours, once there are enough for the minutes not to matter.
    static func riding(_ s: Double, wholeHours: Bool) -> String {
        if wholeHours, s >= 10 * 3600 { return "\(grouped((s / 3600).rounded())) h" }
        let m = Int((s / 60).rounded())
        return m < 60 ? "\(m) min" : "\(m / 60) h \(m % 60 < 10 ? "0" : "")\(m % 60)"
    }

    public static func monthName(_ m: Int) -> String {
        ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"][m - 1]
    }
    public static func shortMonth(_ m: Int) -> String { String(monthName(m).prefix(3)) }

    private static func fixed(_ v: Double, _ digits: Int) -> String { String(format: "%.\(digits)f", v) }

    /// A whole number with commas between the thousands.
    static func grouped(_ v: Double) -> String {
        var out = ""
        for (i, c) in fixed(v, 0).reversed().enumerated() {
            if i > 0, i % 3 == 0, c != "-" { out.append(",") }
            out.append(c)
        }
        return String(out.reversed())
    }

    // MARK: Calendar

    /// Where each day of a month goes in a calendar that starts on Monday: index 0 is the first row's Monday.
    public static func cells(year: Int, month: Int, calendar cal: Calendar = calendar()) -> [Int] {
        guard let first = cal.date(from: DateComponents(year: year, month: month, day: 1)),
              let days = cal.range(of: .day, in: .month, for: first) else { return [] }
        let lead = (cal.component(.weekday, from: first) + 5) % 7
        return days.map { lead + $0 - 1 }
    }
}
