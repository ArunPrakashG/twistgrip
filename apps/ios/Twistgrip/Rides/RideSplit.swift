import Foundation
import SwiftData
import TwistgripRides

extension Ride {
    /// Undoes a join: from `atS`, where one of the ride's legs starts, the rest becomes a ride of its own, with its samples
    /// and alerts. Returns the new ride, or nil when there is nothing on one side.
    @MainActor
    @discardableResult
    func split(atS: Double, in context: ModelContext) -> Ride? {
        guard let parts = RideLegs.split(legs, atS: atS) else { return nil }
        let at = start.addingTimeInterval(atS), all = sortedSamples
        let early = all.filter { $0.t < atS }, late = all.filter { $0.t >= atS }
        guard let firstLate = late.first, !early.isEmpty else { return nil }

        let r = Ride(start: at, demo: demo, startOdoDeciKm: firstLate.odoKm.map { Int(($0 * 10).rounded()) }, startFuelPct: late.lazy.compactMap(\.fuelPct).first)
        r.bikeKey = bikeKey
        r.end = end
        r.endFuelPct = endFuelPct
        context.insert(r)
        for s in late { s.t -= atS }
        // Whole lists, this ride's first: moving them the other way round, or one by one, takes minutes for a long ride.
        samples = early
        r.samples = late
        let id = persistentModelID
        for a in (try? context.fetch(FetchDescriptor<AlertEvent>(predicate: #Predicate { $0.ride?.persistentModelID == id && $0.at >= at }))) ?? [] { a.ride = r }

        end = start.addingTimeInterval(parts.first.last!.toS)
        endFuelPct = early.last { $0.speedKmh > 0 && $0.fuelPct != nil }?.fuelPct ?? endFuelPct
        let every = shifts, mine = parts.first.reduce(0) { $0 + $1.upshifts }
        shifts = every.map { Array($0.prefix(mine)) }
        r.shifts = every.map { Array($0.dropFirst(mine)) }
        // The highest revs belong to one side. The other falls back to its samples.
        let peak = maxRpm, atLate = (late.map(\.rpm).max() ?? 0) > (early.map(\.rpm).max() ?? 0)
        maxRpm = atLate ? nil : peak
        r.maxRpm = atLate ? peak : nil
        take(parts.first)
        r.take(parts.second)
        if uploadID != nil { rev += 1 }
        uploadedAt = nil
        try? context.save()
        return r
    }

    /// The figures its legs come to.
    private func take(_ legs: [RideLeg]) {
        distanceKm = legs.reduce(0) { $0 + $1.km }
        topSpeedKmh = legs.map(\.topKmh).max() ?? 0
        upshifts = legs.reduce(0) { $0 + $1.upshifts }
        self.legs = legs
    }
}
