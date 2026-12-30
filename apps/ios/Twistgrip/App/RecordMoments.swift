import SwiftData
import SwiftUI
import TwistgripRides

/// A ride that set a record, for the screen that says so.
struct RecordMoment: Identifiable {
    let ride: Ride
    let record: NewRecord<PersistentIdentifier>
    var id: Date { ride.start }
}

/// Looks at each ride as it's saved, and keeps the record it set until the rider has seen it. Demo rides set none.
@MainActor
@Observable
final class RecordMoments {
    var pending: RecordMoment?
    private let context: ModelContext
    private let alerts: AlertCenter
    /// What has been said about which ride: one that carries on after a stop ends more than once.
    private var said: [Date: Set<RecordKind>] = [:]

    init(context: ModelContext, recorder: Recorder, alerts: AlertCenter) {
        self.context = context
        self.alerts = alerts
        recorder.addFinishedListener { [weak self] ride in if let ride { self?.look(at: ride) } }
    }

    func look(at ride: Ride) {
        guard !ride.demo else { return }
        let store = context.container, id = ride.persistentModelID
        Task {
            let scores = await Task.detached { RideScores.all(except: nil, store: store) }.value
            // Each bike has its own records.
            let rides = ((try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }))) ?? []).filter { $0.bikeKey == ride.bikeKey }
            // The next ride can already be recording; it starts later, so it's never compared.
            guard rides.contains(where: { $0.persistentModelID == id }),
                  let new = RecordBook.setBy(id, in: rides.map { $0.facts(score: scores[$0.persistentModelID]) }) else { return }
            let again = said[ride.start]?.contains(new.kind) == true
            if again, pending?.id != ride.start { return }
            said[ride.start, default: []].insert(new.kind)
            pending = RecordMoment(ride: ride, record: new)
            if !again, UIApplication.shared.applicationState != .active { alerts.newRecord(new) }
        }
    }
}
