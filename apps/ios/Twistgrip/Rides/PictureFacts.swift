import Foundation
import SwiftData
import TwistgripRides

extension Ride {
    /// The ride as a picture counts it, before its fuel is known.
    var pictured: RidePicture.Ride { pictured(fuelPct: nil) }

    func pictured(fuelPct: Int?) -> RidePicture.Ride {
        RidePicture.Ride(start: start, km: distanceKm, seconds: duration, topKmh: topSpeedKmh, fuelPct: fuelPct)
    }
}

/// The day pictures are made on: today, or the one given with `-pictureDay` for a screenshot.
enum PictureDay {
    static var now: Date {
        guard let day = LaunchArgs.value("-pictureDay") else { return .now }
        let n = day.split(separator: "-").compactMap { Int($0) }
        guard n.count == 3 else { return .now }
        return RidePicture.calendar().date(from: DateComponents(year: n[0], month: n[1], day: n[2], hour: 12)) ?? .now
    }

    static var today: (year: Int, month: Int) {
        let c = RidePicture.calendar().dateComponents([.year, .month], from: now)
        return (c.year!, c.month!)
    }
}

/// The pictures the rider has looked at, which Insights doesn't offer again.
enum PicturesOpened {
    private static let key = "picturesOpened"
    static var all: Set<String> { Set(UserDefaults.standard.stringArray(forKey: key) ?? []) }

    static func add(_ picture: String) {
        let old = UserDefaults.standard.stringArray(forKey: key) ?? []
        // Older ones are never offered again, so only the last few are worth keeping.
        if !old.contains(picture) { UserDefaults.standard.set(Array((old + [picture]).suffix(24)), forKey: key) }
    }
}

/// What the picture page shows: the figures of a month and of a year.
struct PictureFacts: Sendable {
    /// The year `whole` is about.
    let year: Int
    let month: PictureFigures?
    let whole: PictureFigures?
    /// False while the fuel gauge hasn't been read for every ride: mileage and cost are still to come.
    let fuelRead: Bool

    /// Reads the logbook, away from the main thread. With `fuel` it needs the samples of every ride not read before.
    nonisolated static func read(year: Int, month: Int, bike: String?, price: Double, fuel: Bool, except recording: PersistentIdentifier?, store: ModelContainer) -> PictureFacts {
        let context = ModelContext(store), today = PictureDay.now
        let used = fuel ? RideFuel.used(bike: bike, except: recording, store: store) : [:]
        let rides = ((try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }))) ?? [])
            .filter { $0.persistentModelID != recording && ($0.bikeKey == nil || $0.bikeKey == bike) }
            .map { $0.pictured(fuelPct: used[$0.persistentModelID]) }
        let fills = ((try? context.fetch(FetchDescriptor<FillUp>())) ?? []).filter { $0.bikeKey == nil || $0.bikeKey == bike }
        let pump = PumpMileage.kmPerLitre(fills.map { .init(date: $0.date, litres: $0.litres, odoKm: $0.odoKm, full: $0.fullTank) })
        func figures(_ y: Int, _ m: Int?) -> PictureFigures? {
            // Without the gauge the cost would change under the rider's eyes, so it waits for it.
            RidePicture.figures(year: y, month: m, every: rides, today: today, pumpKmpl: pump, price: fuel && price > 0 ? price : nil,
                                litresPerPoint: Tank.litres / 100)
        }
        let whole = RidePicture.currentYear(rides, today: today)
        return PictureFacts(year: whole, month: figures(year, month), whole: figures(whole, nil), fuelRead: fuel)
    }
}

/// Points of the tank each ride used, kept so a year's picture reads every ride's samples only once.
enum RideFuel {
    private static let key = "rideFuel"
    /// Raise when `RideMath.fuelUsedPct` works it out another way, so kept figures are worked out again.
    private static let version = 1

    /// The rides of one bike that read the gauge.
    nonisolated static func used(bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> [PersistentIdentifier: Int] {
        let rides = (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }))) ?? []
        let old = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
        var kept: [String: String] = [:]
        var out: [PersistentIdentifier: Int] = [:]
        for r in rides where r.persistentModelID != recording {
            let id = String(Int(r.start.timeIntervalSince1970 * 1000))
            guard r.bikeKey == nil || r.bikeKey == bike else { kept[id] = old[id]; continue }
            let stamp = "\(version):\(Int(r.end.timeIntervalSince1970)):\(r.distanceKm)="
            let pct: Int
            if let k = old[id], k.hasPrefix(stamp), let v = Int(k.dropFirst(stamp.count)) {
                pct = v
            } else {
                // A context of its own, so a long logbook's samples aren't all in memory at once.
                let ride = r.start
                pct = autoreleasepool {
                    let one = try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start == ride && !$0.demo })).first
                    return one.flatMap { $0.fuelUsedPct($0.sortedSamples) } ?? -1
                }
            }
            kept[id] = stamp + "\(pct)"         // -1: the gauge was never read
            if pct >= 0 { out[r.persistentModelID] = pct }
        }
        UserDefaults.standard.set(kept, forKey: key)
        return out
    }
}
