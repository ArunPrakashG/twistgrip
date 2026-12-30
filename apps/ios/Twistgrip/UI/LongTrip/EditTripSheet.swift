import SwiftData
import SwiftUI
import TwistgripRides

/// A trip's name, its first and last day, and which days in between are part of it. Without a `trip` it makes one.
struct EditTripSheet: View {
    let trip: LongTrip?
    let onSaved: (LongTrip) -> Void
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    /// Nil until it is known where to start.
    @State private var span: ClosedRange<CalendarDay>?
    @State private var out: Set<CalendarDay> = []
    @State private var days: [TripDay] = []

    var body: some View {
        CareSheet(title: trip == nil ? "Make a trip" : "Change the trip", tall: true) {
            if let span {
                CareField(label: "Name") {
                    EntryField(text: $name, empty: LongTripMath.span(span.lowerBound, span.upperBound, year: false), name: "Name of the trip", id: "long-trip-name",
                               font: TGFont.body, keyboard: .default) { String($0.prefix(40)) }
                }
                day("First day", span.lowerBound, id: "long-trip-first") { LongTripMath.days(first: $0, keeping: span.upperBound) }
                day("Last day", span.upperBound, id: "long-trip-last") { LongTripMath.days(last: $0, keeping: span.lowerBound) }
                CareField(label: "Rides on those days") {
                    if days.isEmpty {
                        Text("No rides on those days").font(TGFont.bodyS).foregroundStyle(Pal.tx2).frame(minHeight: 44).accessibilityIdentifier("long-trip-none")
                    }
                    ForEach(Array(days.enumerated()), id: \.element.id) { i, d in
                        if i > 0 { RowDivider() }
                        PictureSwitch(title: d.day.at(hour: 12).formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)),
                                      detail: "\(TripDay.rides(d.rides.count)) · \(TripDay.km(d.km))",
                                      on: Binding(get: { !out.contains(d.day) }, set: { if $0 { out.remove(d.day) } else { out.insert(d.day) } }))
                            .accessibilityIdentifier("long-trip-use-\(i)")
                    }
                }
                let some = days.contains { !out.contains($0.day) }
                Button("Save") { save(span) }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(!some)
                    .opacity(some ? 1 : 0.4)
                    .accessibilityIdentifier("long-trip-save")
                CareNote("The rides stay in the logbook as they are. Deleting a trip never deletes a ride.")
            }
        }
        .onAppear(perform: start)
    }

    private func day(_ label: String, _ d: CalendarDay, id: String, move: @escaping (CalendarDay) -> ClosedRange<CalendarDay>) -> some View {
        CareField(label: label) {
            DatePicker(label, selection: Binding(get: { d.at(hour: 12) }, set: { show(move(CalendarDay($0))) }), in: ...max(Date.now, d.at(hour: 12)), displayedComponents: .date)
                .labelsHidden().tint(Pal.volt).accessibilityIdentifier(id)
        }
    }

    private func start() {
        guard span == nil else { return }
        if let trip {
            name = trip.name
            out = trip.out
            show(trip.days)
        } else {
            // The last days ridden are what a trip just finished looks like.
            let last = TripDay.last(context: context, bike: bike, recorder: recorder) ?? CalendarDay(.now)
            show(last.adding(-1)...last)
        }
    }

    private func show(_ to: ClosedRange<CalendarDay>) {
        span = to
        days = TripDay.all(in: to, context: context, bike: bike, recorder: recorder)
    }

    private func save(_ span: ClosedRange<CalendarDay>) {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines), out = out.filter(span.contains)
        let t = trip ?? LongTrip(name: name, days: span, out: out, bikeKey: bike.bikes.active?.key)
        if trip == nil {
            context.insert(t)
        } else {
            t.name = name
            t.days = span
            t.out = out
        }
        try? context.save()
        onSaved(t)
        dismiss()
    }
}
