import Foundation
import SwiftData
import TwistgripRides

extension BikeHistory {
    /// What this phone holds on the bike with this key. A ride's own samples are looked up two at a time, so a long
    /// logbook is never in memory; it still reads the store once a ride, so not on the main thread.
    nonisolated static func read(bike: String?, name: String, owner: String, odo: Reading?, lastService: Reading?,
                                 except recording: PersistentIdentifier?, store: ModelContainer) -> BikeHistory {
        let context = ModelContext(store)
        func own(_ key: String?) -> Bool { key == nil || key == bike }
        func all<T: PersistentModel>(_: T.Type) -> [T] { (try? context.fetch(FetchDescriptor<T>())) ?? [] }

        var readings: [Reading] = []
        for r in (try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }))) ?? [] where own(r.bikeKey) && r.persistentModelID != recording {
            // Rides from before samples kept the odometer have only the one they started at.
            if let from = edge(of: r, .forward, context) ?? r.startOdoDeciKm.map({ Double($0) / 10 }) { readings.append(.init(at: r.start, km: from)) }
            if let to = edge(of: r, .reverse, context) { readings.append(.init(at: r.end, km: to)) }
        }
        if let odo { readings.append(odo) }
        return BikeHistory(bike: name, owner: owner, readings: readings, fills: all(FillUp.self).filter { own($0.bikeKey) }.map(\.pumped),
                           spends: all(Expense.self).filter { own($0.bikeKey) }.map(\.spend), lastService: lastService)
    }

    /// The first or the last odometer reading of a ride.
    private nonisolated static func edge(of ride: Ride, _ order: SortOrder, _ context: ModelContext) -> Double? {
        let id = ride.persistentModelID
        var d = FetchDescriptor<RideSample>(predicate: #Predicate { $0.ride?.persistentModelID == id && $0.odoKm != nil }, sortBy: [SortDescriptor(\.t, order: order)])
        d.fetchLimit = 1
        return (try? context.fetch(d))?.first?.odoKm
    }
}
