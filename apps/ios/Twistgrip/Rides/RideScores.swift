import Foundation
import SwiftData
import TwistgripRides

/// The recorder keeps 0 for a reading the bike didn't send. Both of these are judged over a whole ride.
extension [RideSample] {
    /// A shut throttle still reads a few percent, so a ride at 0 throughout is on a bike that doesn't send it, such as a scooter.
    var haveThrottle: Bool { contains { $0.throttlePct > 0 } }
    /// 0 is neutral, and nobody rides a whole ride in it: that bike has no gears.
    var haveGear: Bool { contains { $0.gear > 0 } }
}

extension Ride {
    /// The samples as the insights read them.
    var insightSamples: [InsightSample] {
        let sorted = sortedSamples
        let throttled = sorted.haveThrottle
        return sorted.map { s in
            // A running engine never reads 0 rpm.
            InsightSample(t: s.t, speedKmh: s.speedKmh, rpm: s.rpm > 0 ? s.rpm : nil, gear: s.gear > 0 ? s.gear : nil,
                          throttlePct: throttled ? s.throttlePct : nil, brake: s.brake, fuelPct: s.fuelPct, odoKm: s.odoKm,
                          lat: s.lat, lon: s.lon, altM: s.altM, engineTempRaw: s.engineTempRaw)
        }
    }

    func facts(score: Int? = nil) -> RideFacts<PersistentIdentifier> {
        RideFacts(id: persistentModelID, start: start, km: distanceKm, seconds: duration, topSpeedKmh: topSpeedKmh, shifts: shifts, score: score, rode: rode)
    }
}

/// Each ride's rider score, kept so the records don't read every ride's samples each time they open.
enum RideScores {
    private static let key = "rideScores"
    /// Raise when `RiderMetrics` or `Eco` works a score out another way, so kept scores are too.
    private static let version = 2

    /// Scores every ride long enough to judge, reading samples only for rides not scored before. Away from the main thread.
    nonisolated static func all(except recording: PersistentIdentifier?, store: ModelContainer) -> [PersistentIdentifier: Int] {
        let rides = (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }))) ?? []
        let old = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
        var kept: [String: String] = [:]
        var out: [PersistentIdentifier: Int] = [:]
        for r in rides where r.persistentModelID != recording && r.distanceKm >= RecordBook.smoothMinKm {
            let id = String(Int(r.start.timeIntervalSince1970 * 1000))
            let stamp = "\(version):\(Int(r.end.timeIntervalSince1970)):\(r.distanceKm)="
            let score: Int
            if let k = old[id], k.hasPrefix(stamp), let v = Int(k.dropFirst(stamp.count)) {
                score = v
            } else {
                // A context of its own, so a long logbook's samples aren't all in memory at once.
                let ride = r.start
                score = autoreleasepool {
                    let one = try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start == ride && !$0.demo })).first
                    return one.flatMap { RiderMetrics.of($0.insightSamples, km: $0.distanceKm).overall } ?? -1
                }
            }
            kept[id] = stamp + "\(score)"       // -1: too little riding to judge
            if score >= 0 { out[r.persistentModelID] = score }
        }
        UserDefaults.standard.set(kept, forKey: key)
        return out
    }
}
