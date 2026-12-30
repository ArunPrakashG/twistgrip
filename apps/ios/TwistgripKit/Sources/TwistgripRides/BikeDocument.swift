import Foundation

/// What a document is, in Android's order and words. One that `needsDate` is only worth keeping with the day it runs out.
public enum DocKind: String, Codable, CaseIterable, Sendable {
    /// The licence is the rider's own, so it shows under every bike.
    case insurance, puc, rc, licence, other

    public var label: String {
        switch self {
        case .insurance: return "Insurance"
        case .puc: return "PUC"
        case .rc: return "RC"
        case .licence: return "Driving licence"
        case .other: return "Something else"
        }
    }

    public var needsDate: Bool { self == .insurance || self == .puc || self == .licence }
}

/// A day on the calendar. It stays the same day in whichever time zone the phone is.
public struct CalendarDay: Hashable, Comparable, Codable, Sendable {
    /// Days since 1 January 1970.
    public let number: Int

    private static func gregorian(_ zone: TimeZone) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }
    private static let utc = gregorian(TimeZone(secondsFromGMT: 0)!)
    private static let months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]

    public init(number: Int) { self.number = number }

    public init(year: Int, month: Int, day: Int) {
        let at = Self.utc.date(from: DateComponents(year: year, month: month, day: day))!
        number = Int((at.timeIntervalSince1970 / 86_400).rounded(.down))
    }

    /// The day it is at `date` in `zone`.
    public init(_ date: Date, in zone: TimeZone = .current) {
        let c = Self.gregorian(zone).dateComponents([.year, .month, .day], from: date)
        self.init(year: c.year!, month: c.month!, day: c.day!)
    }

    public var parts: (year: Int, month: Int, day: Int) {
        let c = Self.utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(number) * 86_400))
        return (c.year!, c.month!, c.day!)
    }

    /// The moment this day reaches `hour` in `zone`.
    public func at(hour: Int, in zone: TimeZone = .current) -> Date {
        let p = parts
        return Self.gregorian(zone).date(from: DateComponents(year: p.year, month: p.month, day: p.day, hour: hour))!
    }

    public func adding(_ days: Int) -> CalendarDay { CalendarDay(number: number + days) }

    /// The same day of a later month, or that month's last day when it is shorter.
    public func adding(months: Int) -> CalendarDay {
        let to = Self.utc.date(byAdding: .month, value: months, to: Date(timeIntervalSince1970: Double(number) * 86_400))!
        return CalendarDay(number: Int((to.timeIntervalSince1970 / 86_400).rounded(.down)))
    }

    /// "14 Jan 2027".
    public var text: String { let p = parts; return "\(p.day) \(Self.months[p.month - 1]) \(p.year)" }

    /// "2027-01-14", as files write it.
    public var iso: String { let p = parts; return String(format: "%04d-%02d-%02d", p.year, p.month, p.day) }

    /// "18 Dec", with the year only when it isn't this one.
    public func short(today: CalendarDay) -> String {
        let p = parts
        return p.year == today.parts.year ? "\(p.day) \(Self.months[p.month - 1])" : text
    }

    public static func < (a: CalendarDay, b: CalendarDay) -> Bool { a.number < b.number }
}

/// One document under a bike: a copy of it, the day it runs out, or both. The same rules as Android's `BikeDocument`.
public struct BikeDocument: Codable, Identifiable, Equatable, Sendable {
    public enum Standing: Sendable { case ranOut, runningOut, fine }

    /// A reminder still to come. `slot` says which of a document's three it is.
    public struct Reminder: Equatable, Sendable {
        public enum Slot: String, CaseIterable, Sendable { case first, last, again }
        public let slot: Slot
        public let day: CalendarDay
    }

    /// How many days before the end to remind the rider; 0 is off.
    public static let remindSteps = [30, 15, 7, 0]
    /// Reminders show at ten in the morning.
    public static let remindHour = 10

    public let id: String
    public let kind: DocKind
    /// What the rider calls it; only for `.other`.
    public let name: String?
    /// The bike's `key`; nil for the rider's licence.
    public let bikeKey: String?
    /// The copy's file name in this document's own folder.
    public var file: String?
    /// When this copy was kept: a renewed one can have the same file name.
    public var copiedAt: Date?
    public private(set) var until: CalendarDay?
    public private(set) var remindDays: Int
    /// The day the rider asked to be reminded again.
    public private(set) var againOn: CalendarDay?

    public init(id: String = UUID().uuidString, kind: DocKind, name: String? = nil, bikeKey: String?, until: CalendarDay? = nil, remindDays: Int = remindSteps[0]) {
        let called = name?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.id = id
        self.kind = kind
        self.name = kind == .other && !called.isEmpty ? called : nil
        self.bikeKey = kind == .licence ? nil : bikeKey
        self.until = until
        self.remindDays = remindDays
    }

    public var title: String { kind == .other ? name ?? "Other document" : kind.label }

    /// What the copy is called, because that is the name another app shows when it is shared.
    public func fileName(pdf: Bool) -> String {
        let kept = String(title.map { $0.isLetter || $0.isNumber || " ._-".contains($0) ? $0 : " " })
            .trimmingCharacters(in: CharacterSet(charactersIn: " ."))
        // A file's name can be 255 bytes at most, and a letter can take several.
        return (kept.isEmpty ? "Document" : String(kept.prefix(40))) + (pdf ? ".pdf" : ".jpg")
    }

    /// Whether there is enough to keep: a day for what runs out, else a day or a copy.
    public static func enough(_ kind: DocKind, until: CalendarDay?, hasCopy: Bool) -> Bool { until != nil || (hasCopy && !kind.needsDate) }

    // MARK: The day it runs out

    /// Days left; 0 on the last day and negative after it.
    public func daysLeft(_ today: CalendarDay) -> Int? { until.map { $0.number - today.number } }

    public func standing(_ today: CalendarDay) -> Standing {
        guard let left = daysLeft(today) else { return .fine }
        return left < 0 ? .ranOut : left <= remindDays ? .runningOut : .fine
    }

    /// "Runs out in 23 days", "Ran out on 18 Dec"; nil for a document with no date.
    public func runsOut(_ today: CalendarDay) -> String? {
        guard let until, let left = daysLeft(today) else { return nil }
        switch left {
        case ..<0: return "Ran out on \(until.short(today: today))"
        case 0: return "Runs out today"
        case 1: return "Runs out tomorrow"
        default: return "Runs out in \(left) days"
        }
    }

    /// A new day starts its reminders afresh.
    public mutating func set(until day: CalendarDay?) { (until, againOn) = (day, nil) }
    public mutating func set(remindDays days: Int) { (remindDays, againOn) = (days, nil) }

    // MARK: Reminders

    /// Those still to come, soonest first: on the day the rider picked, on the last day, and when they asked again. One
    /// that was already past when the date was set stays quiet.
    public func reminders(after now: Date, in zone: TimeZone = .current) -> [Reminder] {
        guard let until, remindDays > 0 else { return [] }
        var all = [Reminder(slot: .first, day: until.adding(-remindDays)), Reminder(slot: .last, day: until)]
        if let againOn, againOn < until, againOn != all[0].day { all.append(Reminder(slot: .again, day: againOn)) }
        return all.filter { $0.day.at(hour: Self.remindHour, in: zone) > now }.sorted { $0.day < $1.day }
    }

    /// The notification's title on `day`: "Insurance runs out in 30 days".
    public func reminderTitle(on day: CalendarDay) -> String {
        guard let out = runsOut(day) else { return title }
        return "\(title) \(out.prefix(1).lowercased())\(out.dropFirst())"
    }

    /// And its text. `whose` is nil for the licence.
    public func reminderText(on day: CalendarDay, whose: String?) -> String {
        [whose, (daysLeft(day) ?? 0) > 0 ? until.map { "Valid until \($0.text)." } : nil].compactMap { $0 }.joined(separator: " ")
    }

    /// Within the last week the next reminder is the last day's anyway.
    public func offersAgain(on day: CalendarDay) -> Bool { (daysLeft(day) ?? 0) > 7 }

    /// "Remind me in a week". The button can be tapped long after the reminder showed, when it no longer helps.
    public mutating func remindAgain(_ today: CalendarDay) { if offersAgain(on: today) { againOn = today.adding(7) } }

    /// What the "Remind me" row says under its name.
    public func nextLine(now: Date, in zone: TimeZone = .current) -> String? {
        guard let until else { return nil }
        if remindDays == 0 { return "No reminder is set" }
        guard let next = reminders(after: now, in: zone).first else { return "No more reminders for this date" }
        return (next.day == until ? "Next on the last day, " : "Next on ") + next.day.short(today: CalendarDay(now, in: zone))
    }
}

extension [BikeDocument] {
    /// The documents under one bike, the ones running out first.
    public func under(_ bikeKey: String?, today: CalendarDay) -> [BikeDocument] {
        func order(_ d: BikeDocument) -> (Int, Int, Int) {
            let kind = DocKind.allCases.firstIndex(of: d.kind) ?? 0
            return d.standing(today) == .fine ? (1, 0, kind) : (0, d.until?.number ?? 0, kind)
        }
        return filter { $0.bikeKey == nil || $0.bikeKey == bikeKey }.sorted { order($0) < order($1) }
    }
}
