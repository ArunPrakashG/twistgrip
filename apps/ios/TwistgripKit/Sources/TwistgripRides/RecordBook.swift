import Foundation

/// The records a rider can set, in the order the logbook shows them. Android's `records/RecordBook.kt`, without the
/// smoothest ride (it needs the rider score) and the launch timer, which the iPhone app doesn't have yet.
public enum RecordKind: String, CaseIterable, Sendable {
    case topSpeed = "top-speed", longest, day, month, streak

    public var label: String {
        switch self {
        case .topSpeed: return "Top speed"
        case .longest: return "Longest ride"
        case .day: return "Most in a day"
        case .month: return "Biggest month"
        case .streak: return "Riding streak"
        }
    }
}

/// A finished ride as the records and insights see it. `id` is whatever the app keys its rides by.
public struct RideFacts<ID: Hashable>: Sendable where ID: Sendable {
    public let id: ID
    public let start: Date
    public let km: Double
    public let seconds: Double
    public let topSpeedKmh: Int
    /// The upshifts as the ride's frames showed them; nil for a ride recorded before the app kept them.
    public let shifts: [RideCounts.Shift]?
    public init(id: ID, start: Date, km: Double, seconds: Double, topSpeedKmh: Int, shifts: [RideCounts.Shift]? = nil) {
        self.id = id; self.start = start; self.km = km; self.seconds = seconds; self.topSpeedKmh = topSpeedKmh
        self.shifts = shifts
    }
}

/// One entry a record is kept over: a ride, a day, a month or a run of days. `rideID` is set for a single ride;
/// `from`...`to` are the first and last ride's start.
public struct RecordEntry<ID: Hashable & Sendable>: Sendable {
    public let value: Double
    public let from: Date
    public let to: Date
    public let rideID: ID?
    public let rides: Int
}

/// A record: every entry that beat all before it, oldest first, and the best entry it didn't come from.
public struct Record<ID: Hashable & Sendable>: Sendable {
    public let kind: RecordKind
    public let climb: [RecordEntry<ID>]
    public let nextBest: RecordEntry<ID>?
    public var best: RecordEntry<ID> { climb[climb.count - 1] }
    public var previous: RecordEntry<ID>? { climb.count > 1 ? climb[climb.count - 2] : nil }
}

public struct RecordBookResult<ID: Hashable & Sendable>: Sendable {
    public let records: [RecordKind: Record<ID>]
    /// The run of riding days that reaches today or yesterday, 0 if it has lapsed.
    public let streakNow: Int
    /// The median distance of a day with riding.
    public let usualDayKm: Double?
    public let thisMonthKm: Double
    /// Rides that hold a single-ride record of their own, beaten at least once.
    public let holders: Set<ID>
}

public enum RecordBook {
    /// `rides` must already be the ones that count: finished, and not the demo bike.
    public static func build<ID>(_ all: [RideFacts<ID>], now: Date = .now, calendar: Calendar = .current) -> RecordBookResult<ID> {
        let rides = all.sorted { $0.start < $1.start }
        let cal = calendar
        func day(_ d: Date) -> Date { cal.startOfDay(for: d) }
        func month(_ d: Date) -> DateComponents { cal.dateComponents([.year, .month], from: d) }
        func ride(_ r: RideFacts<ID>, _ v: Double) -> RecordEntry<ID> { .init(value: v, from: r.start, to: r.start, rideID: r.id, rides: 1) }
        func group(_ v: Double, _ rs: [RideFacts<ID>]) -> RecordEntry<ID> {
            .init(value: v, from: rs[0].start, to: rs[rs.count - 1].start, rideID: rs.count == 1 ? rs[0].id : nil, rides: rs.count)
        }
        // Each entry that beat everything before it. A tie doesn't break a record.
        func record(_ k: RecordKind, _ entries: [RecordEntry<ID>]) -> Record<ID>? {
            var best = 0.0
            var climb: [RecordEntry<ID>] = []
            var holderIndex = -1
            for (i, e) in entries.enumerated() where e.value > best { best = e.value; climb.append(e); holderIndex = i }
            guard !climb.isEmpty else { return nil }
            let next = entries.enumerated().filter { $0.offset != holderIndex }.max { $0.element.value < $1.element.value }?.element
            return Record(kind: k, climb: climb, nextBest: next)
        }
        // Groups in the order they first appear, which is ride order.
        func grouped<K: Hashable>(_ key: (RideFacts<ID>) -> K) -> [[RideFacts<ID>]] {
            var order: [K] = []
            var map: [K: [RideFacts<ID>]] = [:]
            for r in rides {
                let k = key(r)
                if map[k] == nil { order.append(k) }
                map[k, default: []].append(r)
            }
            return order.map { map[$0]! }
        }
        func days(_ rs: [RideFacts<ID>]) -> Int { Set(rs.map { day($0.start) }).count }

        var out: [RecordKind: Record<ID>] = [:]
        out[.topSpeed] = record(.topSpeed, rides.filter { $0.topSpeedKmh > 0 }.map { ride($0, Double($0.topSpeedKmh)) })
        out[.longest] = record(.longest, rides.filter { $0.km > 0 }.map { ride($0, $0.km) })
        let byDay = grouped { day($0.start) }
        out[.day] = record(.day, byDay.map { rs in group(rs.reduce(0) { $0 + $1.km }, rs) })
        out[.month] = record(.month, grouped { month($0.start) }.map { rs in group(rs.reduce(0) { $0 + $1.km }, rs) })

        // Runs of consecutive riding days, oldest first.
        var runs: [[RideFacts<ID>]] = []
        var last: Date?
        for r in rides {
            let d = day(r.start)
            if let l = last, l == d || cal.date(byAdding: .day, value: 1, to: l) == d { runs[runs.count - 1].append(r) } else { runs.append([r]) }
            last = d
        }
        out[.streak] = record(.streak, runs.map { group(Double(days($0)), $0) })
        let yesterday = cal.date(byAdding: .day, value: -1, to: day(now))!
        let streakNow = runs.last.flatMap { day($0[$0.count - 1].start) >= yesterday ? days($0) : nil } ?? 0

        let dayKm = byDay.map { $0.reduce(0) { $0 + $1.km } }.sorted()
        let n = dayKm.count
        let usual: Double? = n == 0 ? nil : n % 2 == 1 ? dayKm[n / 2] : (dayKm[n / 2 - 1] + dayKm[n / 2]) / 2
        let thisMonth = month(now)
        // A record only reads as one once it has beaten an earlier best: a first ride holds them all by default.
        let holders = Set([RecordKind.topSpeed, .longest].compactMap { k in out[k].flatMap { $0.climb.count > 1 ? $0.best.rideID : nil } })
        return RecordBookResult(records: out.compactMapValues { $0 }, streakNow: streakNow, usualDayKm: usual,
                                thisMonthKm: rides.filter { month($0.start) == thisMonth }.reduce(0) { $0 + $1.km }, holders: holders)
    }
}
