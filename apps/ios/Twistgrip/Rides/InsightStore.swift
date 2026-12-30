import Foundation
import SwiftData
import TwistgripRides

/// A ride as Insights reads it. Its samples are fetched only when a figure needs them, in a context of their own, so a
/// long logbook is never in memory at once.
struct InsightRide: Sendable, Identifiable {
    let start: Date
    let end: Date
    /// Without its breaks.
    let seconds: Double
    let rode: [DateInterval]
    let km: Double
    let topSpeedKmh: Int
    let maxRpm: Int?
    let shifts: [RideCounts.Shift]?
    /// The gauge's first and last reading, for rides from before samples kept it.
    let gaugeDrop: Int?
    let demo: Bool
    let bike: String?
    let samples: @Sendable () -> [InsightSample]

    var id: Date { start }
    var facts: RideFacts<Date> { RideFacts(id: start, start: start, km: km, seconds: seconds, topSpeedKmh: topSpeedKmh, shifts: shifts, rode: rode) }
    var key: String { String(Int(start.timeIntervalSince1970 * 1000)) }
    /// Changes when the ride itself does.
    var stamp: String { "\(Int(end.timeIntervalSince1970)):\(km)" }

    /// Every finished ride, oldest first.
    static func all(except recording: PersistentIdentifier?, store: ModelContainer) -> [InsightRide] {
        let rides = (try? ModelContext(store).fetch(FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start)]))) ?? []
        return rides.filter { $0.persistentModelID != recording }.map { r in
            let start = r.start
            return InsightRide(start: start, end: r.end, seconds: r.duration, rode: r.rode, km: r.distanceKm, topSpeedKmh: r.topSpeedKmh, maxRpm: r.maxRpm, shifts: r.shifts,
                               gaugeDrop: r.startFuelPct.flatMap { a in r.endFuelPct.map { max(0, a - $0) } }, demo: r.demo, bike: r.bikeKey) {
                autoreleasepool {
                    (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start == start })).first)?.insightSamples ?? []
                }
            }
        }
    }
}

/// What a ride's samples come to, kept so they are read once.
struct RideSummary: Codable, Sendable {
    let stamp: String
    let figures: RideFigures
    let fuelUsedPct: Int?
    /// Average speed while moving.
    let movingKmh: Double
    /// The highest revs of its samples, which are a second apart.
    let maxRpm: Int
    let rider: [RiderMetrics]
    let gears: GearTime

    /// Raise when `RiderMetrics` or `GearTime` works something out another way.
    private static let version = 2

    static func stamp(_ r: InsightRide) -> String { "\(RideFigures.version).\(version):\(r.stamp)" }

    init(_ r: InsightRide, _ samples: [InsightSample]) {
        stamp = Self.stamp(r)
        figures = RideFigures(start: r.start, samples: samples)
        fuelUsedPct = RideMath.fuelUsedPct(samples.map { FuelReading(t: $0.t, speedKmh: $0.speedKmh, fuelPct: $0.fuelPct) }) ?? r.gaugeDrop
        let moving = samples.compactMap(\.speedKmh).filter { $0 > 0 }
        movingKmh = moving.isEmpty ? 0 : Double(moving.reduce(0, +)) / Double(moving.count)
        maxRpm = samples.compactMap(\.rpm).max() ?? 0
        rider = RiderMetrics.parts(samples, km: r.km)
        gears = GearTime(samples)
    }
}

/// One bike's efficiency score over the last 90 days, or how far it is from having one.
struct BikeEfficiency: Sendable, Equatable {
    let bike: String?
    let km: Double
    let rides: Int
    let score: EfficiencyScore.Overall?
    /// Whether the score's limits come from riding this model.
    let tested: Bool
}

/// What Insights has worked out, in files that stay on this phone and out of its backup: a summary of each ride, each
/// past month's figures for the trends, which 50 m squares have been ridden through, and the rides' names (`RidePlaces`).
/// All of it can be made again from the rides. Called away from the main thread.
enum InsightStore {
    private static let lock = NSLock()

    private static var folder: URL? {
        guard var dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?.appendingPathComponent("Insights", isDirectory: true) else { return nil }
        if !FileManager.default.fileExists(atPath: dir.path) {
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? dir.setResourceValues(values)
        }
        return dir
    }

    static func read<T: Decodable>(_ name: String, as type: T.Type) -> T? {
        folder.flatMap { try? Data(contentsOf: $0.appendingPathComponent(name)) }.flatMap { try? JSONDecoder().decode(type, from: $0) }
    }

    static func write<T: Encodable>(_ value: T, _ name: String) {
        guard let url = folder?.appendingPathComponent(name), let data = try? JSONEncoder().encode(value) else { return }
        // Readable once the phone has been unlocked, like the rides themselves.
        try? data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    // MARK: Rides

    /// `samples` when they are at hand already, so they aren't fetched twice.
    static func summary(_ r: InsightRide, _ samples: [InsightSample]? = nil) -> RideSummary {
        let name = "ride-\(r.key)"
        if let kept = read(name, as: RideSummary.self), kept.stamp == RideSummary.stamp(r) { return kept }
        let made = RideSummary(r, samples ?? r.samples())
        if !r.demo { write(made, name) }
        return made
    }

    // MARK: Efficiency

    private struct Kept: Codable { let stamp: String; let parts: EfficiencyScore.RideParts }
    private static let efficiencyFile = "efficiency"

    /// The efficiency score of each bike ridden in the last 90 days, the most ridden first. Rides on the demo bike never
    /// count. `active` is the bike a ride without one belongs to, and `model` says which model a bike is.
    static func efficiency(_ rides: [InsightRide], active: String?, now: Date = .now, model: (String?) -> String?) -> [BikeEfficiency] {
        let since = now.addingTimeInterval(-Double(EfficiencyScore.windowDays) * 86_400)
        let these = rides.filter { !$0.demo && $0.end >= since }
        // Without the lock: a first look reads 90 days of rides, and deleting one mustn't wait for that. A ride deleted
        // meanwhile goes from the file with the next look, which the deletion itself starts.
        let old = read(efficiencyFile, as: [String: Kept].self) ?? [:]
        var kept: [String: Kept] = [:]
        for r in these {
            if Task.isCancelled { return [] }
            let id = model(r.bike ?? active), stamp = "\(EfficiencyScore.formula):\(r.stamp):\(id ?? "")"
            if let k = old[r.key], k.stamp == stamp { kept[r.key] = k } else {
                kept[r.key] = Kept(stamp: stamp, parts: autoreleasepool { EfficiencyScore.parts(r.samples(), EfficiencyScore.limits(id)) })
            }
        }
        // Rides that have left the 90 days or the phone go from the file too.
        if kept.mapValues(\.stamp) != old.mapValues(\.stamp) { write(kept, efficiencyFile) }
        return Dictionary(grouping: these) { $0.bike ?? active }.map { bike, list in
            let km = list.reduce(0) { $0 + $1.km }, parts = list.compactMap { kept[$0.key]?.parts }
            return BikeEfficiency(bike: bike, km: km, rides: list.count,
                                  score: EfficiencyScore.enoughRiding(km: km, rides: list.count) ? EfficiencyScore.overall(parts, km: km) : nil,
                                  tested: EfficiencyScore.limits(model(bike)).tested)
        }
        .sorted { $0.km > $1.km }
    }

    // MARK: Months

    private struct Month: Codable { let stamp: String; let values: [TrendTile: Double] }
    /// Raise when `InsightMath` works out a tile another way.
    private static let monthVersion = 1

    /// One month's figures for the trends, read once for a month that is over.
    static func month(_ name: String, _ rides: [InsightRide], _ make: () -> [TrendTile: Double]) -> [TrendTile: Double] {
        guard !rides.isEmpty else { return [:] }
        let file = "month-\(name.filter { $0.isLetter || $0.isNumber || $0 == "-" })"
        let stamp = "\(monthVersion):\(rides.count):" + rides.map { "\($0.key):\($0.stamp)" }.joined(separator: ",")
        if let kept = read(file, as: Month.self), kept.stamp == stamp { return kept.values }
        let values = make()
        if !rides.contains(where: \.demo) { write(Month(stamp: stamp, values: values), file) }
        return values
    }

    // MARK: Roads

    private struct Roads: Codable {
        struct Done: Codable { let key: String; let stamp: String; let found: RoadMap.Found }
        var version = RoadMap.version
        var done: [Done] = []
        var map = RoadMap()
    }

    private static let roadsFile = "roads"
    /// Rides are saved after this many, so a long first look isn't lost when the app is closed.
    private static let saveEvery = 25

    /// How much of each ride was on a new road, by its start. `rides` are all of them, oldest first: whether a road is
    /// new depends on the ones before. Rides added at the end are the only ones read; any other change starts over.
    static func roads(_ rides: [InsightRide]) -> [Date: RoadMap.Found] {
        lock.lock()
        defer { lock.unlock() }
        let demo = rides.contains(where: \.demo)
        var kept = demo ? Roads() : read(roadsFile, as: Roads.self) ?? Roads()
        let same = kept.version == RoadMap.version && kept.done.count <= rides.count && zip(kept.done, rides).allSatisfy { $0.key == $1.key && $0.stamp == $1.stamp }
        if !same { kept = Roads() }
        var unsaved = 0
        for r in rides.dropFirst(kept.done.count) {
            if Task.isCancelled { break }
            kept.done.append(.init(key: r.key, stamp: r.stamp, found: kept.map.add(line(r))))
            unsaved += 1
            if unsaved == saveEvery, !demo { write(kept, roadsFile); unsaved = 0 }
        }
        if unsaved > 0, !demo { write(kept, roadsFile) }
        return Dictionary(zip(rides.map(\.start), kept.done.map(\.found)), uniquingKeysWith: { a, _ in a })
    }

    static func line(_ r: InsightRide) -> [Fix] {
        r.samples().compactMap { s in s.lat.flatMap { lat in s.lon.map { Fix(lat: lat, lon: $0) } } }
    }

    // MARK: Deleting

    /// A deleted ride takes what was made from it along: its summary, its month and the roads.
    static func forget(_ start: Date) {
        lock.lock()
        defer { lock.unlock() }
        let c = Calendar.current.dateComponents([.year, .month], from: start)
        let month = "month-\(c.year!)-\(c.month!)-"
        let months = folder.flatMap { try? FileManager.default.contentsOfDirectory(atPath: $0.path) }?.filter { $0.hasPrefix(month) } ?? []
        for name in ["ride-\(Int(start.timeIntervalSince1970 * 1000))", roadsFile] + months { remove(name) }
        if var kept = read(efficiencyFile, as: [String: Kept].self), kept.removeValue(forKey: String(Int(start.timeIntervalSince1970 * 1000))) != nil { write(kept, efficiencyFile) }
    }

    static func forgetAll() {
        lock.lock()
        defer { lock.unlock() }
        if let folder { try? FileManager.default.removeItem(at: folder) }
    }

    private static func remove(_ name: String) { if let folder { try? FileManager.default.removeItem(at: folder.appendingPathComponent(name)) } }
}
