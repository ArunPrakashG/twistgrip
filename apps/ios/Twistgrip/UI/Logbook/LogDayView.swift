import MapKit
import SwiftData
import SwiftUI
import TwistgripRides

/// One day from the logbook's calendar: what its rides add up to, where they went, and the rides and fill-ups in the
/// order they happened. The arrows step to the days before and after that have something on them.
struct LogDayView: View {
    @State var day: Date
    @Query(sort: \Ride.start) private var rides: [Ride]
    @Query(sort: \FillUp.date) private var fills: [FillUp]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @Environment(FuelStore.self) private var fuels
    @State private var read: DayRead?
    @State private var editing: FillUpDraft?

    var body: some View {
        let cal = Calendar.current
        let own = rides.filter { $0 !== recorder.current && bike.bikes.own($0.bikeKey) }
        let filled = fills.filter { bike.bikes.own($0.bikeKey) }
        let here = own.filter { cal.isDate($0.start, inSameDayAs: day) }
        let fillsHere = filled.filter { cal.isDate($0.date, inSameDayAs: day) }
        // The demo's rides are listed, marked; its kilometres are not the rider's.
        let counted = here.filter(bike.counts)
        let busy = own.map(\.start) + filled.map(\.date)
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                HStack(alignment: .top, spacing: Space.s8) {
                    ScreenHeader(title: day.formatted(.dateTime.weekday(.abbreviated).day().month(.wide)), subtitle: subtitle(here.count))
                    StepButton(back: true, label: "Earlier day with rides", id: "log-day-earlier", to: busy.filter { $0 < cal.startOfDay(for: day) }.max()) { step(to: $0) }
                    StepButton(back: false, label: "Later day with rides", id: "log-day-later", to: busy.filter { $0 > day && !cal.isDate($0, inSameDayAs: day) }.min()) { step(to: $0) }
                }
                if !counted.isEmpty {
                    if let read {
                        if !read.lines.isEmpty { map(read.lines) }
                    } else {
                        RoundedRectangle(cornerRadius: Space.card).fill(Pal.bg1).frame(height: 210)
                    }
                    totals(counted, filled)
                    if read?.used.isEmpty == false { CareNote(FuelText.costedAt(fuels.now)) }
                }
                if here.isEmpty, fillsHere.isEmpty {
                    Text("Nothing was recorded on this day.").font(TGFont.bodyS).foregroundStyle(Pal.tx2).accessibilityIdentifier("log-day-empty")
                } else {
                    Text(here.isEmpty ? "Fill-ups" : "Rides").labelStyle()
                    VStack(spacing: Space.s8) {
                        ForEach(entries(here, fillsHere)) { e in
                            switch e {
                            case .ride(let r): NavigationLink { RideDetailView(ride: r) } label: { RideRow(ride: r) }.buttonStyle(.plain)
                            case .fill(let f):
                                Button { editing = FillUpDraft(f) } label: { FillRow(fill: f) }
                                    .buttonStyle(.plain)
                                    .accessibilityHint("Opens this fill-up")
                                    .accessibilityIdentifier("log-day-fill")
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $editing) { FillUpSheet(draft: $0) }
        .task(id: counted.map(\.persistentModelID)) {
            let ids = counted.map(\.persistentModelID), store = context.container
            guard !ids.isEmpty else { return }
            let got = await Task.detached { DayRead.of(ids, store: store) }.value
            if !Task.isCancelled { read = got }
        }
    }

    private func step(to date: Date) {
        read = nil
        day = date
    }

    private func subtitle(_ rides: Int) -> String {
        let cal = Calendar.current
        let year = cal.isDate(day, equalTo: .now, toGranularity: .year) ? nil : day.formatted(.dateTime.year())
        return [year, rides == 0 ? "No rides" : rides == 1 ? "1 ride" : "\(rides) rides"].compactMap { $0 }.joined(separator: " · ")
    }

    // MARK: Parts

    private func map(_ lines: [DayRead.Line]) -> some View {
        Map(initialPosition: .automatic, interactionModes: [.zoom, .pan]) {
            ForEach(lines) { l in
                MapPolyline(coordinates: l.points.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }).stroke(Pal.volt, lineWidth: 4)
            }
        }
        .mapStyle(.standard(elevation: .flat, emphasis: .muted, pointsOfInterest: .excludingAll))
        .environment(\.colorScheme, .dark)
        .id(day)
        .frame(height: 210)
        .clipShape(RoundedRectangle(cornerRadius: Space.card, style: .continuous))
        .accessibilityLabel("Where you rode that day")
        .accessibilityIdentifier("log-day-map")
    }

    /// What the day's rides add up to.
    private func totals(_ rides: [Ride], _ fills: [FillUp]) -> some View {
        let km = rides.reduce(0) { $0 + $1.distanceKm }, seconds = rides.reduce(0) { $0 + $1.duration }
        let fuel = rides.map { GaugeFuel.Ride(km: $0.distanceKm, pct: read?.used[$0.persistentModelID]) }
        let pump = PumpMileage.kmPerLitre(fills.map(\.pumped))
        let kmpl = GaugeFuel.kmPerLitre(fuel, litresPerPoint: Tank.litres / 100)
        // Until the gauge has been read, nothing: a guess from the distance would change under the rider's eyes.
        let litres = read == nil ? nil : GaugeFuel.litres(fuel, usual: pump, litresPerPoint: Tank.litres / 100)
        return TileGrid(columns: 2) {
            MetricTile(label: "Distance", value: Fmt.km(km), unit: "km")
            MetricTile(label: "Riding time", value: Fmt.duration(seconds))
            MetricTile(label: "Average", value: seconds > 0 ? "\(Int((km * 3600 / seconds).rounded()))" : nil, unit: "km/h")
            MetricTile(label: "Mileage", value: kmpl.map { Fmt.km($0) }, unit: "km/l")
            MetricTile(label: "Fuel", value: litres.map { Fmt.about(Fmt.km($0)) }, unit: "L")
            MetricTile(label: "Fuel cost", value: litres.map { Fmt.about(Fmt.money($0 * fuels.now.perLitre)) })
        }
        .accessibilityIdentifier("log-day-totals")
    }

    private enum Entry: Identifiable {
        case ride(Ride), fill(FillUp)
        var id: PersistentIdentifier {
            switch self {
            case .ride(let r): r.persistentModelID
            case .fill(let f): f.persistentModelID
            }
        }
        var at: Date {
            switch self {
            case .ride(let r): r.start
            case .fill(let f): f.date
            }
        }
    }

    private func entries(_ rides: [Ride], _ fills: [FillUp]) -> [Entry] {
        (rides.map(Entry.ride) + fills.map(Entry.fill)).sorted { $0.at < $1.at }
    }
}

/// A trip to the pump between the day's rides, slimmer than a ride.
struct FillRow: View {
    let fill: FillUp

    private var what: String {
        let litres = "\(Fmt.km(fill.litres)) L"
        return (fill.auto ? Fmt.about(litres) : litres) + (fill.fuel == Fuels.e20 ? "" : " \(fill.fuel)") + (fill.fullTank ? ", full tank" : "")
    }

    var body: some View {
        HStack(spacing: Space.s12) {
            Image(systemName: "drop.fill").font(.system(size: 13)).foregroundStyle(Pal.coolant)
            Text(what).font(TGFont.bodyS).foregroundStyle(Pal.tx1)
            Text(fill.date.formatted(date: .omitted, time: .shortened)).font(TGFont.caption).foregroundStyle(Pal.tx3)
            Spacer(minLength: 0)
            if let cost = fill.costText { Text(cost).font(TGFont.bodyS).foregroundStyle(Pal.tx2).monospacedDigit() }
        }
        .card(padding: Space.s12)
        .accessibilityElement(children: .combine)
    }
}

/// A round arrow to another day or month; dim and dead when there is none that way.
struct StepButton: View {
    let back: Bool
    let label: String
    let id: String
    let to: Date?
    let go: (Date) -> Void

    var body: some View {
        Button { if let to { go(to) } } label: {
            Image(systemName: back ? "chevron.left" : "chevron.right").font(.system(size: 16, weight: .semibold))
                .foregroundStyle(to == nil ? Pal.tx4 : Pal.tx1)
                .frame(width: 44, height: 44)
                .background(Pal.bg2, in: Circle())
        }
        .buttonStyle(.plain)
        .disabled(to == nil)
        .accessibilityLabel(label)
        .accessibilityIdentifier(id)
    }
}

/// What a day needs from its rides' samples.
struct DayRead: Sendable {
    struct Point: Sendable { let lat: Double, lon: Double }
    struct Line: Identifiable, Sendable { let id: Int, points: [Point] }

    let lines: [Line]
    /// Points of the tank each ride used, for the ones that read the gauge.
    let used: [PersistentIdentifier: Int]
    /// How many of the rides have no route.
    let noRoute: Int
    /// The longest stretch without a break, in seconds; nil with no readings.
    let longestS: Double?

    /// Reads every sample of the day's rides, given oldest first, so away from the main thread.
    nonisolated static func of(_ ids: [PersistentIdentifier], store: ModelContainer) -> DayRead {
        var lines: [Line] = [], used: [PersistentIdentifier: Int] = [:], noRoute = 0, moving: [Double] = []
        for id in ids {
            autoreleasepool {
                guard let ride = ModelContext(store).model(for: id) as? Ride else { return }
                let samples = ride.sortedSamples, start = ride.start.timeIntervalSince1970, before = lines.count
                used[id] = ride.fuelUsedPct(samples)
                moving += samples.lazy.filter { $0.speedKmh >= LongTripMath.movingKmh }.map { start + $0.t }
                // Cut where the phone had no position for a while, so the map draws no straight line across it.
                var points: [Point] = [], last = 0.0
                func close() {
                    if points.count > 1 { lines.append(Line(id: lines.count, points: points)) }
                    points = []
                }
                for s in samples {
                    guard let lat = s.lat, let lon = s.lon else { continue }
                    if s.t - last > RideMath.stopGapS { close() }
                    points.append(Point(lat: lat, lon: lon))
                    last = s.t
                }
                close()
                if lines.count == before { noRoute += 1 }
            }
        }
        return DayRead(lines: lines, used: used, noRoute: noRoute, longestS: LongTripMath.longestS(moving: moving))
    }
}
