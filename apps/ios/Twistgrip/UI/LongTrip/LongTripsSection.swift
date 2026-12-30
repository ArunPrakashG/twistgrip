import SwiftData
import SwiftUI
import TwistgripRides

/// The active bike's long trips in the logbook, newest first, and the way to make one. It reads its rides when it
/// appears and when one ends, not on every frame of one that records.
struct LongTripsSection: View {
    @Query(sort: \LongTrip.firstDay, order: .reverse) private var every: [LongTrip]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @State private var sums: [PersistentIdentifier: (km: Double, rides: Int)] = [:]
    @State private var all = false
    @State private var making = LaunchArgs.has("-openNewTrip")
    @State private var opened: LongTrip?

    private static let most = 3

    var body: some View {
        let trips = every.filter { bike.bikes.own($0.bikeKey) }
        GroupSection(title: "Long trips") {
            ForEach(Array((all ? trips : Array(trips.prefix(Self.most))).enumerated()), id: \.element.persistentModelID) { i, t in
                if i > 0 { RowDivider() }
                row(t.title, detail(t), id: "long-trip-\(i)") { opened = t }
            }
            if !all, trips.count > Self.most {
                RowDivider()
                Button("Show all \(trips.count) trips") { all = true }
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2).frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityIdentifier("long-trips-all")
            }
            if !trips.isEmpty { RowDivider() }
            row("Make a trip", "Put several days' rides together", id: "long-trip-make") { making = true }
        }
        .onAppear {
            read()
            if LaunchArgs.has("-openTrip"), !Self.shown { Self.shown = true; opened = trips.first }
        }
        .onChange(of: recorder.current == nil) { read() }
        .onChange(of: bike.bikes.active?.key) { read() }
        .onChange(of: every.count) { read() }
        .sheet(isPresented: $making) { EditTripSheet(trip: nil) { opened = $0 } }
        .navigationDestination(item: $opened) { LongTripView(trip: $0) }
    }

    /// Screenshot runs open the newest trip once.
    private static var shown = false

    private func row(_ title: String, _ detail: String, id: String, go: @escaping () -> Void) -> some View {
        Button(action: go) {
            ListRow(title: title, detail: detail) {
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    private func detail(_ t: LongTrip) -> String {
        let d = t.days, thisYear = d.upperBound.parts.year == CalendarDay(.now).parts.year
        // One without a name has its days in the title.
        return [t.name.isEmpty ? nil : LongTripMath.span(d.lowerBound, d.upperBound, year: !thisYear),
                sums[t.persistentModelID].map { "\(TripDay.km($0.km)) · \(TripDay.rides($0.rides))" }].compactMap { $0 }.joined(separator: " · ")
    }

    private func read() {
        sums = Dictionary(uniqueKeysWithValues: every.filter { bike.bikes.own($0.bikeKey) }.map { t in
            let days = TripDay.all(in: t.days, out: t.out, context: context, bike: bike, recorder: recorder)
            return (t.persistentModelID, (days.reduce(0) { $0 + $1.km }, days.reduce(0) { $0 + $1.rides.count }))
        })
    }
}
