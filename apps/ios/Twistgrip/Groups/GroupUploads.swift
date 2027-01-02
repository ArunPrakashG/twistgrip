import Foundation
import Observation
import SwiftData
import TwistgripGroups
import UIKit

/// Sends a group what it needs from this iPhone: each ride recorded during one of its group rides, with its readings,
/// so the group can show routes and efficiency. No other ride leaves the iPhone, and nothing runs without a group
/// account. Being cut off at any point just means the next pass carries on. Mirrors Android's `GroupSync`.
@MainActor
@Observable
final class GroupUploads {
    private static let removalsKey = "groupRideRemovals"

    @ObservationIgnored private let context: ModelContext
    @ObservationIgnored private let account: GroupAccount
    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let recorder: Recorder
    @ObservationIgnored private var running = false
    @ObservationIgnored private var again = false

    init(context: ModelContext, account: GroupAccount, bike: BikeModel, recorder: Recorder) {
        self.context = context
        self.account = account
        self.bike = bike
        self.recorder = recorder
        recorder.addFinishedListener { [weak self] ride in if ride != nil { self?.kick() } }
    }

    /// Call before a ride is deleted from this iPhone: a copy the group has goes with it.
    static func willDelete(_ rides: [Ride]) {
        let ids = rides.compactMap(\.uploadID)
        guard !ids.isEmpty else { return }
        UserDefaults.standard.set((UserDefaults.standard.stringArray(forKey: removalsKey) ?? []) + ids, forKey: removalsKey)
    }

    func kick() {
        guard account.exists else { return }
        if running { again = true; return }
        running = true
        // A ride often ends in a pocket: ask iOS for the time to finish.
        let task = UIApplication.shared.beginBackgroundTask(withName: "group-ride")
        Task {
            repeat {
                again = false
                await account.syncName()
                do { try await pass() } catch { break }     // the next ride or start carries on
            } while again
            running = false
            UIApplication.shared.endBackgroundTask(task)
        }
    }

    private func pass() async throws {
        for id in UserDefaults.standard.stringArray(forKey: Self.removalsKey) ?? [] {
            try await account.api.deleteRide(id)
            let left = (UserDefaults.standard.stringArray(forKey: Self.removalsKey) ?? []).filter { $0 != id }
            UserDefaults.standard.set(left, forKey: Self.removalsKey)
        }
        let sessions = try context.fetch(FetchDescriptor<GroupSession>(sortBy: [SortDescriptor(\.joinedAt)]))
        guard let first = sessions.first?.joinedAt else { return }
        let rides = try context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo && $0.uploadedAt == nil && $0.end >= first }))
        for ride in rides {
            // The ride being recorded is in the store too.
            guard ride !== recorder.current,
                  let s = sessions.first(where: { $0.joinedAt <= ride.end && ($0.leftAt ?? .distantFuture) >= ride.start }) else { continue }
            let rev = ride.rev
            do {
                try await upload(ride, session: s.id)
            } catch let e as APIError where e.code == "deleted" {}
            // Deleted by the rider while it was on its way up.
            if ride.isDeleted || ride.modelContext == nil { again = true; continue }
            // Carried on or split meanwhile: what went up is out of date.
            if ride.rev != rev || ride === recorder.current { again = ride !== recorder.current; continue }
            ride.uploadedAt = .now
            try context.save()
        }
    }

    private func upload(_ ride: Ride, session: String) async throws {
        let id = ride.uploadID ?? UUID().uuidString.lowercased(), rev = ride.rev
        ride.uploadID = id
        try context.save()
        let xs = ride.sortedSamples
        let moving = xs.map(\.speedKmh).filter { $0 > 0 }
        let braked = xs.map { $0.brake ?? false }
        let start = ms(ride.start), throttled = xs.haveThrottle, geared = xs.haveGear
        let samples = xs.map {
            RideBlob.Sample(tMs: start + Int64($0.t * 1000), speedKmh: $0.speedKmh, rpm: $0.rpm, throttlePct: throttled ? $0.throttlePct : nil,
                            gear: geared ? $0.gear : nil, brake: $0.brake, fuelPct: $0.fuelPct, odoKm: $0.odoKm, lat: $0.lat, lon: $0.lon, altM: $0.altM)
        }
        // The server ties it to the group ride only if this rider really was in it.
        try await account.api.putRide(id, [
            "rev": rev, "origin": "bike", "start_ms": start, "end_ms": ms(ride.end), "duration_s": Int(ride.duration), "distance_km": ride.distanceKm,
            "meta": [
                "max_speed_kmh": ride.topSpeedKmh, "avg_speed_kmh": moving.isEmpty ? 0 : Double(moving.reduce(0, +)) / Double(moving.count),
                "max_rpm": max(ride.maxRpm ?? 0, xs.map(\.rpm).max() ?? 0), "brake_count": zip(braked, [false] + braked).filter { $0 && !$1 }.count,
                "fuel_used_pct": ride.fuelUsedPct(xs) ?? NSNull(), "has_route": xs.contains { $0.lat != nil }, "upshifts": ride.upshifts,
                "model": bike.bikes.model(of: ride.bikeKey).id, "session": session,
            ] as [String: Any],
        ])
        guard !xs.isEmpty else { return }
        let blob = try await Task.detached { try RideBlob.encode(samples) }.value
        try await account.api.putSamples(id, rev: rev, blob)
    }

    private func ms(_ d: Date) -> Int64 { Int64(d.timeIntervalSince1970 * 1000) }
}
