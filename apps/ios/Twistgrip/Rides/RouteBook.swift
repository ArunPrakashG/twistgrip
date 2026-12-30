import Foundation
import Observation
import SwiftData
import TwistgripRides

/// The routes the active bike rides again and again, worked out on the phone from where its rides started and ended, and
/// what the rider said about them. Names and routes left out are in the phone's backup; the rest is made from the rides.
/// Android's `RegularRoutes`.
@MainActor
@Observable
final class RouteBook {
    static let shared = RouteBook()

    private struct Known: Equatable { let changes: Int; let saved: [SavedRoute]; let bike: String? }

    private var saved: [SavedRoute] = []
    /// The most ridden first; nil until they have been looked for.
    private(set) var routes: [RegularRoute]?
    /// What `routes` were made from.
    private var from: Known?
    @ObservationIgnored private var store: ModelContainer?
    @ObservationIgnored private var recorder: Recorder?

    private static let key = "regularRoutes"
    /// Screenshot runs have routes of their own.
    private static var keeps: Bool { !LaunchArgs.has("-uiPreview") }

    func start(_ store: ModelContainer, _ recorder: Recorder) {
        self.store = store
        self.recorder = recorder
        if Self.keeps, let data = UserDefaults.standard.data(forKey: Self.key) {
            saved = (try? JSONDecoder().decode([SavedRoute].self, from: data)) ?? []
        }
    }

    var leftOut: [SavedRoute] { saved.filter(\.out).sorted { $0.at > $1.at } }

    /// The name the rider gave the route that ride is on.
    func name(_ start: Date) -> String? {
        // Most riders name none, and this is asked for every row of a list.
        saved.isEmpty ? nil : RidePlaces.shared.ends(start).flatMap { SavedRoute.name($0, in: saved) }
    }

    func route(_ start: Date) -> RegularRoute? { routes?.first { $0.rides.contains { $0.start == start } } }

    /// Every ride has been placed, so a route that isn't here isn't one.
    var settled: Bool { RidePlaces.shared.settled && from?.changes == RidePlaces.shared.changes }

    /// Changes when the routes have to be looked for again: `look` is called with it from the pages that show them.
    func need(_ bike: String?) -> String { "\(RidePlaces.shared.changes):\(bike ?? ""):" + saved.map { "\($0.id)\($0.at.timeIntervalSince1970)" }.joined() }

    func look(_ bike: String?) async {
        let known = Known(changes: RidePlaces.shared.changes, saved: saved, bike: bike)
        guard let store, known != from else { return }
        if from?.bike != bike { routes = nil }
        let places = RidePlaces.shared.known, saved = saved, recording = recorder?.current?.persistentModelID
        let found = await Task.detached(priority: .userInitiated) {
            RegularRoute.all(InsightRide.all(except: recording, store: store).compactMap { r in
                guard !r.demo, r.bike == nil || r.bike == bike, let p = places[RidePlaces.key(r.start)] else { return nil }
                return .init(start: r.start, seconds: r.seconds, km: r.km, ends: p.ends, place: p.title)
            }, saved)
        }.value
        guard !Task.isCancelled else { return }
        routes = found
        from = known
        #if DEBUG
        if settled { DemoRoutes.name(self) }
        #endif
    }

    func rename(_ r: RegularRoute, _ name: String) { keep(r.renamed(name, in: saved)) }
    func leaveOut(_ r: RegularRoute) { keep(r.leftOut(in: saved)) }
    func bringBack(_ s: SavedRoute) { keep(RegularRoute.broughtBack(s.id, in: saved)) }

    /// For when the ride history is deleted.
    func forgetAll() {
        routes = nil
        from = nil
        keep([])
    }

    private func keep(_ all: [SavedRoute]) {
        saved = all
        if Self.keeps { UserDefaults.standard.set(try? JSONEncoder().encode(all), forKey: Self.key) }
    }
}

/// What the rides on a route used, which needs their samples.
struct RouteUse: Sendable, Equatable {
    /// km per litre over all of them, and the band most of them fall in.
    var mileage: Double?
    var band: Usual?
    /// Litres each time, by the gauge or from the distance.
    var litres: Double?
    var byGauge = false
    var standingS: Double?

    /// How many of the latest rides are read for the time standing still.
    private static let standingRides = 20

    /// Away from the main thread. `fuel` is false for a scooter, whose bars are too coarse for it.
    nonisolated static func of(_ rides: [RegularRoute.Ride], fuel: Bool, standing: Bool, bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> RouteUse {
        var out = RouteUse()
        let context = ModelContext(store), perPoint = Tank.litres / 100
        if fuel {
            let used = RideFuel.used(bike: bike, except: recording, store: store)
            let byStart = Dictionary(used.compactMap { id, pct in (context.model(for: id) as? Ride).map { ($0.start, pct) } }, uniquingKeysWith: { $1 })
            let read = rides.map { GaugeFuel.Ride(km: $0.km, pct: byStart[$0.start]) }
            out.mileage = GaugeFuel.kmPerLitre(read, litresPerPoint: perPoint)
            out.band = GaugeFuel.usual(read, litresPerPoint: perPoint)
            if standing {
                let fills = ((try? context.fetch(FetchDescriptor<FillUp>())) ?? []).filter { $0.bikeKey == nil || $0.bikeKey == bike }
                let usual = PumpMileage.kmPerLitre(fills.map(\.pumped)) ?? RideFuel.kmPerLitre(bike: bike, except: recording, store: store)
                // With no mileage to go by, only the rides the gauge was read on have litres.
                let counted = usual == nil ? read.filter { $0.pct != nil } : read
                out.litres = GaugeFuel.litres(counted, usual: usual, litresPerPoint: perPoint).map { $0 / Double(counted.count) }
                out.byGauge = GaugeFuel.reads(read)
            }
        }
        if standing {
            out.standingS = RegularRoute.middle(rides.prefix(standingRides).compactMap { r in
                Task.isCancelled ? nil : RegularRoute.standingS(samples(r.start, store))
            })
        }
        return out
    }

    /// The way the ride went.
    nonisolated static func outline(_ start: Date, _ store: ModelContainer) -> RideOutline? {
        RideOutline.route(samples(start, store).compactMap { s in s.lat.flatMap { lat in s.lon.map { Fix(lat: lat, lon: $0) } } })
    }

    nonisolated private static func samples(_ start: Date, _ store: ModelContainer) -> [InsightSample] {
        autoreleasepool {
            (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start == start && !$0.demo })).first)?.insightSamples ?? []
        }
    }
}

#if DEBUG
/// `-uiPreview -previewRoutes`: seven weeks of made-up rides to work and home again, and a few to the next town. The one
/// to work has a name. With `-previewRoutes out` the way home is left out.
enum DemoRoutes {
    static func seed(into context: ModelContext, now: Date = .now) {
        guard LaunchArgs.has("-previewRoutes") else { return }
        let cal = Calendar.current
        let a = Fix(lat: 12.2700, lon: 76.6600), b = Fix(lat: 12.3500, lon: 76.6000), far = Fix(lat: 12.5223, lon: 76.8975)
        // Days ago, the time it set off, minutes, minutes at lights.
        let work: [(Int, Int, Int, Int, Int)] = [
            (1, 8, 41, 33, 6), (2, 8, 20, 35, 7), (3, 8, 35, 38, 8), (5, 9, 5, 34, 6), (8, 8, 25, 36, 6), (9, 7, 40, 28, 3), (10, 8, 30, 34, 5),
            (12, 9, 10, 32, 5), (15, 8, 45, 40, 9), (17, 8, 30, 33, 6), (19, 9, 20, 36, 6), (22, 10, 30, 30, 4), (24, 8, 15, 31, 5), (29, 8, 40, 72, 15),
            (31, 7, 45, 29, 3), (36, 9, 5, 34, 5), (43, 8, 50, 37, 7), (50, 8, 35, 41, 8),
        ]
        for (i, r) in work.enumerated() {
            add(cal, now, r.0, r.1, r.2, r.3, r.4, a, b, 14.2, i, context)
            if i % 9 != 4 { add(cal, now, r.0, 18, 5 + i * 2 % 40, 35 + i * 5 % 11, 6 + i % 4, b, a, 14.4, i, context) }
        }
        for (i, d) in [4, 18, 32, 46].enumerated() { add(cal, now, d, 7, 10 + i * 9, 56 + i * 2, 4, a, far, 46, i, context) }
        try? context.save()
    }

    /// Names the way to work, and leaves out the way home when asked, once the rides are placed.
    @MainActor static func name(_ book: RouteBook) {
        guard LaunchArgs.has("-previewRoutes"), let all = book.routes, all.count >= 2, all[0].saved == nil else { return }
        if LaunchArgs.value("-previewRoutes") == "out" { book.leaveOut(all[1]) }
        book.rename(all[0], "To work")
    }

    private static func add(_ cal: Calendar, _ now: Date, _ daysAgo: Int, _ hour: Int, _ minute: Int, _ minutes: Int, _ rest: Int, _ a: Fix, _ b: Fix, _ km: Double, _ i: Int, _ context: ModelContext) {
        guard let day = cal.date(byAdding: .day, value: -daysAgo, to: now), let start = cal.date(bySettingHour: hour, minute: minute, second: 0, of: day) else { return }
        let fuel = 90 - i * 7 % 50, used = km / (31 + Double(i * 3 % 5)) / Tank.litres * 100, n = minutes * 20, still = rest * 20
        let ride = Ride(start: start, demo: false, startOdoDeciKm: 100_000, startFuelPct: fuel)
        context.insert(ride)
        ride.samples = (0...n).map { s in
            let standing = s >= n / 2 && s < n / 2 + still || s == 0
            let f = Double(s < n / 2 ? s : max(n / 2, s - still)) / Double(n - still)
            // Bends that are nothing at both ends.
            let bend = sin(f * .pi) * 0.012 * sin(f * 9) + sin(f * .pi) * 0.004 * sin(f * 31), v = 38 + Int(16 * sin(f * 40))
            let p = RideSample(t: Double(s * 3), speedKmh: standing ? 0 : v, rpm: standing ? 1_480 : 4_300, gear: standing ? 0 : 4, throttlePct: standing ? 0 : 18,
                               lat: a.lat + (b.lat - a.lat) * f + bend + Double(i % 3) * 0.0003, lon: a.lon + (b.lon - a.lon) * f + bend)
            p.fuelPct = fuel - Int((used * f).rounded())
            return p
        }
        ride.end = start.addingTimeInterval(Double(minutes * 60))
        ride.distanceKm = km + Double(i % 3) * 0.1
        ride.topSpeedKmh = 54
        ride.endFuelPct = fuel - Int(used.rounded())
    }
}
#endif
