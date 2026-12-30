import Foundation

/// The records a rider can set, in the order the logbook shows them. Android's `records/RecordBook.kt`, without the
/// launch timer, which the iPhone app doesn't have yet.
public enum RecordKind: String, CaseIterable, Sendable {
    case topSpeed = "top-speed", longest, day, smoothest, month, streak

    public var label: String {
        switch self {
        case .topSpeed: return "Top speed"
        case .longest: return "Longest ride"
        case .day: return "Most in a day"
        case .smoothest: return "Smoothest ride"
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
    /// Without its breaks.
    public let seconds: Double
    public let topSpeedKmh: Int
    /// The upshifts as the ride's frames showed them; nil for a ride recorded before the app kept them.
    public let shifts: [RideCounts.Shift]?
    /// The ride's rider score, where there was enough riding to judge.
    public let score: Int?
    /// When it was actually ridden, for a ride with breaks in it. Empty for one without.
    public let rode: [DateInterval]
    public init(id: ID, start: Date, km: Double, seconds: Double, topSpeedKmh: Int, shifts: [RideCounts.Shift]? = nil, score: Int? = nil,
                rode: [DateInterval] = []) {
        self.id = id; self.start = start; self.km = km; self.seconds = seconds; self.topSpeedKmh = topSpeedKmh
        self.shifts = shifts; self.score = score; self.rode = rode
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

/// A record a ride just set, for the moment after it.
public struct NewRecord<ID: Hashable & Sendable>: Sendable {
    public let kind: RecordKind
    public let value: Double
    /// What it beat.
    public let old: RecordEntry<ID>
    /// How many times this record has been set, this one included.
    public let nth: Int
}

public enum RecordBook {
    /// A ride shorter than this is too short to judge for smoothness.
    public static let smoothMinKm = 5.0

    /// `all` must already be the rides that count: finished, and not the demo bike.
    public static func build<ID>(_ all: [RideFacts<ID>], now: Date = .now, calendar: Calendar = .current) -> RecordBookResult<ID> {
        let rides = all.sorted { $0.start < $1.start }
        let cal = calendar
        var out: [RecordKind: Record<ID>] = [:]
        for (k, es) in entries(rides, cal) {
            let climb = climb(es)
            guard let holder = climb.last else { continue }
            let next = es.enumerated().filter { $0.offset != holder }.max { $0.element.value < $1.element.value }?.element
            out[k] = Record(kind: k, climb: climb.map { es[$0] }, nextBest: next)
        }
        let yesterday = cal.date(byAdding: .day, value: -1, to: cal.startOfDay(for: now))!
        let streakNow = runs(rides, cal).last.flatMap { cal.startOfDay(for: $0[$0.count - 1].start) >= yesterday ? days($0, cal) : nil } ?? 0

        let dayKm = grouped(rides) { cal.startOfDay(for: $0.start) }.map { $0.reduce(0) { $0 + $1.km } }.sorted()
        let n = dayKm.count
        let usual: Double? = n == 0 ? nil : n % 2 == 1 ? dayKm[n / 2] : (dayKm[n / 2 - 1] + dayKm[n / 2]) / 2
        // A record only reads as one once it has beaten an earlier best: a first ride holds them all by default.
        let holders = Set([RecordKind.topSpeed, .longest, .smoothest].compactMap { k in out[k].flatMap { $0.climb.count > 1 ? $0.best.rideID : nil } })
        return RecordBookResult(records: out, streakNow: streakNow, usualDayKm: usual,
                                thisMonthKm: rides.filter { cal.isDate($0.start, equalTo: now, toGranularity: .month) }.reduce(0) { $0 + $1.km },
                                holders: holders)
    }

    /// The record a ride set, if it set one, the most telling first. `all` as for `build`. A first ride sets nothing:
    /// there was no record to beat. A day, month or streak is measured against the best other one, and only the ride
    /// that takes it past that sets the record, not every ride after.
    public static func setBy<ID>(_ id: ID, in all: [RideFacts<ID>], calendar cal: Calendar = .current) -> NewRecord<ID>? {
        guard let ride = all.first(where: { $0.id == id }) else { return nil }
        let earlier = all.filter { $0.id != id && $0.start < ride.start }.sorted { $0.start < $1.start }
        let before = entries(earlier, cal), after = entries(earlier + [ride], cal)
        for k in [RecordKind.longest, .topSpeed, .day, .month, .streak, .smoothest] {
            let es = after[k] ?? []
            guard let mine = es.lastIndex(where: { $0.from <= ride.start && ride.start <= $0.to }),
                  let old = es.enumerated().filter({ $0.offset != mine }).max(by: { $0.element.value < $1.element.value })?.element,
                  es[mine].value > old.value else { continue }
            // The same day, month or streak without this ride. Already past the old best: an earlier ride set it.
            if let without = before[k]?.first(where: { $0.from == es[mine].from }), without.value > old.value { continue }
            return NewRecord(kind: k, value: es[mine].value, old: old, nth: climb(es).count)
        }
        return nil
    }

    /// Which entries beat everything before them. A tie doesn't break a record.
    private static func climb<ID>(_ entries: [RecordEntry<ID>]) -> [Int] {
        var best = 0.0
        return entries.indices.filter { i in
            guard entries[i].value > best else { return false }
            best = entries[i].value
            return true
        }
    }

    /// Every entry each record is kept over, oldest first.
    private static func entries<ID>(_ rides: [RideFacts<ID>], _ cal: Calendar) -> [RecordKind: [RecordEntry<ID>]] {
        func ride(_ r: RideFacts<ID>, _ v: Double) -> RecordEntry<ID> { .init(value: v, from: r.start, to: r.start, rideID: r.id, rides: 1) }
        func group(_ v: Double, _ rs: [RideFacts<ID>]) -> RecordEntry<ID> {
            .init(value: v, from: rs[0].start, to: rs[rs.count - 1].start, rideID: rs.count == 1 ? rs[0].id : nil, rides: rs.count)
        }
        func km(_ rs: [RideFacts<ID>]) -> RecordEntry<ID> { group(rs.reduce(0) { $0 + $1.km }, rs) }
        return [
            .topSpeed: rides.filter { $0.topSpeedKmh > 0 }.map { ride($0, Double($0.topSpeedKmh)) },
            .longest: rides.filter { $0.km > 0 }.map { ride($0, $0.km) },
            .day: grouped(rides) { cal.startOfDay(for: $0.start) }.map(km),
            .smoothest: rides.filter { $0.km >= smoothMinKm }.compactMap { r in r.score.map { ride(r, Double($0)) } },
            .month: grouped(rides) { cal.dateComponents([.year, .month], from: $0.start) }.map(km),
            .streak: runs(rides, cal).map { group(Double(days($0, cal)), $0) },
        ]
    }

    /// Groups in the order they first appear, which is ride order.
    private static func grouped<ID, K: Hashable>(_ rides: [RideFacts<ID>], _ key: (RideFacts<ID>) -> K) -> [[RideFacts<ID>]] {
        var order: [K] = []
        var map: [K: [RideFacts<ID>]] = [:]
        for r in rides {
            let k = key(r)
            if map[k] == nil { order.append(k) }
            map[k, default: []].append(r)
        }
        return order.map { map[$0]! }
    }

    /// Runs of consecutive riding days, oldest first.
    private static func runs<ID>(_ rides: [RideFacts<ID>], _ cal: Calendar) -> [[RideFacts<ID>]] {
        var runs: [[RideFacts<ID>]] = []
        var last: Date?
        for r in rides {
            let d = cal.startOfDay(for: r.start)
            if let l = last, l == d || cal.date(byAdding: .day, value: 1, to: l) == d { runs[runs.count - 1].append(r) } else { runs.append([r]) }
            last = d
        }
        return runs
    }

    private static func days<ID>(_ rs: [RideFacts<ID>], _ cal: Calendar) -> Int { Set(rs.map { cal.startOfDay(for: $0.start) }).count }
}
