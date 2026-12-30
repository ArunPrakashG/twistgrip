import SwiftUI
import TwistgripRides

/// The next service, counted from the one the rider logged, and the cluster's own reminder beside it.
struct ServiceCard: View {
    @Environment(BikeModel.self) private var bike
    /// The cluster's service byte, nil without a live reading. It is only a flag, not a distance.
    let flag: Int?
    let onLog: () -> Void
    /// Set right after a service was logged, until what it cost is saved.
    var onCost: (() -> Void)? = nil

    var body: some View {
        let care = bike.upkeep.care, odo = bike.upkeep.odo?.km
        let state = care.serviceCare(odo, flagged: (flag ?? 0) != 0), due = state == .due
        VStack(alignment: .leading, spacing: Space.s12) {
            CareTitle(title: "Service", chip: care.serviceKm == nil && flag == 0 ? (text: "Not due", color: Pal.volt) : CareTitle.chip(state))
            if let last = care.serviceKm, let next = care.nextServiceKm {
                let toGo = odo.flatMap(care.serviceToGoKm)
                Text(words(toGo, next: next)).font(TGFont.numM).monospacedDigit().foregroundStyle(due ? Pal.amber : Pal.tx1)
                    .accessibilityIdentifier("service-to-go")
                CareBar(done: toGo.map { 1 - $0 / Double(care.serviceEveryKm) } ?? 0, color: due ? Pal.amber : Pal.volt, height: 6)
                HStack(spacing: Space.s12) {
                    Text(Upkeep.km(last) + (care.serviceAt.map { " · " + CareDay.title($0) } ?? "")).labelStyle()
                    Spacer(minLength: 0)
                    Text("Next \(Upkeep.km(next))").labelStyle(Pal.tx1)
                }
                .monospacedDigit()
            } else {
                Text("Log your last service and Twistgrip counts down to the next one.")
                    .font(TGFont.body).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            }
            // A scooter never sends one.
            if bike.scooter == nil {
                Text(flag == nil ? "Waiting for the cluster's own service reminder."
                     : flag == 0 ? "The cluster's own service reminder isn't on yet." : "The cluster's own service reminder is on.")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
            Button(care.serviceKm == nil ? "Log last service" : "Log a service", action: onLog)
                .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("service-log")
            if let onCost {
                Button(action: onCost) {
                    ListRow(title: "Add what it cost", detail: "It counts towards the bike's running costs") {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("service-cost")
            }
        }
        .card()
    }

    private func words(_ toGo: Double?, next: Double) -> String {
        guard let toGo else { return "Next at \(Upkeep.km(next))" }
        return toGo <= 0 ? "\(Upkeep.km(-toGo)) overdue" : "\(Upkeep.km(toGo)) to go"
    }
}

/// A service to count the next one from.
struct ServiceSheet: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    private let known: UpkeepStore.Odometer?
    private let bikeKey: String?
    private let onSaved: (CalendarDay) -> Void
    @State private var at = Date.now
    @State private var typed: OdoText
    @State private var every: String

    init(odo: UpkeepStore.Odometer?, everyKm: Int, bikeKey: String?, onSaved: @escaping (CalendarDay) -> Void) {
        known = odo
        self.onSaved = onSaved
        self.bikeKey = bikeKey
        _typed = State(initialValue: OdoText(odo?.km))
        _every = State(initialValue: String(everyKm))
    }

    private var everyKm: Int? { Int(every).flatMap { Upkeep.serviceRange.contains($0) ? $0 : nil } }

    var body: some View {
        let ready = typed.km != nil && everyKm != nil
        CareSheet(title: "Log a service") {
            DateField(at: $at)
            OdoField(typed: $typed, known: known, changing: false, id: "service-odo")
            CareField(label: "Service every") {
                DigitsField(text: $every, digits: 5, name: "Distance between services in kilometres", id: "service-interval")
            }
            CareNote(everyKm == nil ? "Between \(Upkeep.km(Double(Upkeep.serviceRange.lowerBound))) and \(Upkeep.km(Double(Upkeep.serviceRange.upperBound)))."
                     : "Your bike's handbook has the distance between services.")
            Button("Save") {
                if let km = typed.km, let everyKm, bike.bikes.active?.key == bikeKey {
                    bike.upkeep.logService(at: at, km: km, everyKm: everyKm)
                    onSaved(CalendarDay(at))
                }
                dismiss()
            }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(!ready)
            .opacity(ready ? 1 : 0.4)
            .accessibilityIdentifier("service-save")
        }
    }
}
