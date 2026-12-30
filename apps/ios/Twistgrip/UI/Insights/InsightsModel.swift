import Foundation
import Observation
import SwiftData
import TwistgripRides

/// One month of one bike, as Insights and the pages behind it show it. The parts are worked out one after another, the
/// ones at the top of the page first, and a nil one is still to come. Android's `MonthInsights`.
@MainActor @Observable
final class InsightsModel {
    /// Months back from this one.
    var back = 0
    /// Months back to the bike's first ride.
    private(set) var first = 0
    private(set) var shown: Date?

    private(set) var rides: [InsightRide] = []
    private(set) var data: Insights?
    private(set) var economy = MonthEconomy(kmPerLitre: nil, each: [])
    private(set) var before: RiderMetrics?
    private(set) var figures: InsightFigures<Date>?
    private(set) var profile: [Double] = []
    private(set) var daylight: (rise: Double, set: Double)?
    private(set) var trends: [TrendTile: Trend] = [:]
    private(set) var roads: Figure<NewRoads<Date>>?
    private(set) var road: RoadMap.Sketch?
    /// Of the last 90 days whichever month is shown, so it stays while the month changes. Nil until it is worked out.
    private(set) var efficiency: [BikeEfficiency]?
    /// Everything about the month is in.
    private(set) var done = false

    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var key: String?

    var month: Date { Self.start(back: back) }
    var last: Date { Self.start(back: back + 1) }
    var isNow: Bool { back == 0 }

    static func start(back: Int) -> Date {
        let now = Calendar.current.dateInterval(of: .month, for: .now)!.start
        return Calendar.current.date(byAdding: .month, value: -back, to: now)!
    }

    func trend(_ tile: TrendTile) -> Trend? { trends[tile] }

    /// Works the month out, unless `key` says that is done or under way. `every` reads the logbook; `counts` says which
    /// rides are this bike's, and `model` which model a bike is. The work is the model's own, so it goes on when a page opens over the one that asked.
    func load(_ key: String, bike: String?, every: @escaping @Sendable () -> [InsightRide], counts: @escaping @Sendable (InsightRide) -> Bool,
              model: @escaping @Sendable (String?) -> String?) {
        guard key != self.key else { return }
        self.key = key
        work?.cancel()
        done = false
        work = Task {
            await read(bike: bike, every: every, counts: counts, model: model)
            if !Task.isCancelled { done = true }
        }
    }

    private func read(bike: String?, every: @escaping @Sendable () -> [InsightRide], counts: @escaping @Sendable (InsightRide) -> Bool,
                      model: @escaping @Sendable (String?) -> String?) async {
        let month = month, next = Self.start(back: back - 1), last = last
        if shown != month {
            data = nil; rides = []; before = nil; figures = nil; profile = []; daylight = nil; trends = [:]; roads = nil; road = nil
            shown = month
        }
        let all = await off { every() }
        let mine = all.filter(counts)
        let list = mine.filter { $0.start >= month && $0.start < next }
        if let one = mine.first { first = Calendar.current.dateComponents([.month], from: Self.monthOf(one.start), to: Self.start(back: 0)).month ?? 0 }
        guard !Task.isCancelled else { return }

        let (d, eco) = await off { Self.month(list) }
        guard !Task.isCancelled else { return }
        rides = list
        data = d
        economy = eco

        let scores = await off { InsightStore.efficiency(all, active: bike, model: model) }
        guard !Task.isCancelled else { return }
        efficiency = scores

        let was = await off { Self.month(mine.filter { $0.start >= last && $0.start < month }).0.rider }
        guard !Task.isCancelled else { return }
        before = was
        guard !list.isEmpty else { return }

        let f = await off { Self.figures(list, earlier: mine.filter { $0.start < month }) }
        guard !Task.isCancelled else { return }
        figures = f

        let top = f.hills.value?.highest?.rideID
        let place = await off { () -> ([Double], (rise: Double, set: Double)?) in
            let heights = list.first { $0.start == top }.map { $0.samples().compactMap(\.altM) } ?? []
            return (Self.even(heights, 48), Self.daylight(list, month))
        }
        guard !Task.isCancelled else { return }
        (profile, daylight) = place

        let now = InsightTrends.month(d, fuelUsedPct: eco.usedPct, kmPerLitre: eco.kmPerLitre)
        let compared = await off { () -> [TrendTile: Trend] in
            let calendar = Calendar.current
            let months = (1...InsightTrends.months).reversed().map { k -> [TrendTile: Double] in
                let from = calendar.date(byAdding: .month, value: -k, to: month)!, to = calendar.date(byAdding: .month, value: 1, to: from)!
                let rides = mine.filter { $0.start >= from && $0.start < to }
                let c = calendar.dateComponents([.year, .month], from: from)
                return InsightStore.month("\(c.year!)-\(c.month!)-\(bike ?? "all")", rides) {
                    autoreleasepool { let (d, eco) = Self.month(rides); return InsightTrends.month(d, fuelUsedPct: eco.usedPct, kmPerLitre: eco.kmPerLitre) }
                }
            } + [now]
            return Dictionary(uniqueKeysWithValues: TrendTile.allCases.compactMap { tile in Trend.of(months.map { $0[tile] }).value.map { (tile, $0) } })
        }
        guard !Task.isCancelled else { return }
        trends = compared

        // A road is not new for being ridden on another bike, but the demo's roads are nobody's.
        let demo = list.contains(where: \.demo)
        let ground = await off { () -> (Figure<NewRoads<Date>>, RoadMap.Sketch?) in
            let every = all.filter { demo || !$0.demo }
            let found = InsightStore.roads(every)
            let these = list.map { (id: $0.start, found: found[$0.start] ?? RoadMap.Found()) }
            let result = NewRoads.of(these, earlier: every.filter { $0.start < month }.compactMap { found[$0.start] })
            let most = result.value?.byRide.first?.id
            let sketch = list.first { $0.start == most }.flatMap { r in RoadMap.sketch(InsightStore.line(r), newAt: found[r.start]?.newAt ?? []) }
            return (result, sketch)
        }
        guard !Task.isCancelled else { return }
        (roads, road) = ground
    }

    private func off<T: Sendable>(_ work: @escaping @Sendable () -> T) async -> T {
        let task = Task.detached(priority: .userInitiated, operation: work)
        return await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
    }

    // MARK: Working it out

    nonisolated private static func monthOf(_ d: Date) -> Date { Calendar.current.dateInterval(of: .month, for: d)!.start }

    nonisolated private static func month(_ list: [InsightRide]) -> (Insights, MonthEconomy) {
        let read = list.map { ($0, $0.samples()) }
        let insights = InsightMath.of(read.map { ($0.facts, $1) }, litresPerPoint: Tank.litres / 100)
        return (insights, MonthEconomy(read.map { ($0, InsightStore.summary($0, $1)) }))
    }

    nonisolated private static func figures(_ list: [InsightRide], earlier: [InsightRide]) -> InsightFigures<Date> {
        let these = list.map { r -> FigureRide<Date> in
            let s = InsightStore.summary(r)
            return FigureRide(id: r.start, start: r.start, km: r.km, fuelUsedPct: s.fuelUsedPct, figures: s.figures)
        }
        // What warm is, from older rides, only when this month's can't say. The newest few long ones are enough.
        var settled: [Int] = []
        if these.filter({ $0.figures.settledRaw != nil }).count < 3 {
            for r in earlier.reversed().filter({ $0.seconds > 1_200 }).prefix(12) where settled.count < 3 {
                if let raw = InsightStore.summary(r).figures.settledRaw { settled.append(raw) }
            }
        }
        return InsightFigures(these, earlier: settled, litresPerPoint: Tank.litres / 100)
    }

    /// Sunrise and sunset in the middle of the month, in hours of the day, where the bike last was.
    nonisolated private static func daylight(_ list: [InsightRide], _ month: Date) -> (rise: Double, set: Double)? {
        guard let at = list.reversed().prefix(5).lazy.compactMap({ InsightStore.line($0).last }).first else { return nil }
        let midnight = month.addingTimeInterval(14 * 86_400)
        let up = (0..<(24 * 12)).filter { Sun.isUp(midnight.addingTimeInterval(Double($0) * 300), lat: at.lat, lon: at.lon) }
        guard let a = up.first, let b = up.last, up.count < 24 * 12 else { return nil }
        return (Double(a) / 12, Double(b + 1) / 12)
    }

    /// `n` values spread evenly over `all`.
    nonisolated private static func even(_ all: [Double], _ n: Int) -> [Double] {
        all.count <= n ? all : (0..<n).map { all[$0 * (all.count - 1) / (n - 1)] }
    }
}

/// The month's economy: every ride the gauge was read on, and each ride long enough for a figure of its own.
struct MonthEconomy: Sendable {
    struct Each: Sendable, Identifiable {
        let start: Date
        let km: Double
        let kmPerLitre: Double
        let movingKmh: Double
        var id: Date { start }
    }
    let kmPerLitre: Double?
    let each: [Each]
    var usedPct = 0

    init(kmPerLitre: Double?, each: [Each]) { self.kmPerLitre = kmPerLitre; self.each = each }

    init(_ rides: [(InsightRide, RideSummary)]) {
        // The same floor as Android's: under three points the gauge says nothing.
        func economy(_ km: Double, _ used: Int) -> Double? { used >= 3 && km > 0 ? km / (Tank.litres * Double(used) / 100) : nil }
        each = rides.compactMap { r, s in
            r.km >= 1 ? s.fuelUsedPct.flatMap { economy(r.km, $0) }.map { Each(start: r.start, km: r.km, kmPerLitre: $0, movingKmh: s.movingKmh) } : nil
        }
        let read = rides.filter { $0.1.fuelUsedPct != nil }
        usedPct = read.reduce(0) { $0 + $1.1.fuelUsedPct! }
        kmPerLitre = economy(read.reduce(0) { $0 + $1.0.km }, usedPct)
    }
}
