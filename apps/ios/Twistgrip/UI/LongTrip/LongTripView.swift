import SwiftData
import SwiftUI
import TwistgripRides

/// Several days' rides as one story: totals, one map, the days in order, and what it all cost.
struct LongTripView: View {
    let trip: LongTrip
    @Query(sort: \FillUp.date) private var fills: [FillUp]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(FuelStore.self) private var fuels
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @State private var days: [TripDay]?
    @State private var read: TripRead?
    /// The day whose rides are listed.
    @State private var open: Int?
    @State private var ride: Ride?
    @State private var cost: TripCostDraft?
    @State private var editing = LaunchArgs.has("-openTripEdit")
    @State private var confirmDelete = false
    @State private var gone = false

    /// A day's colour, on the map and in the list: three that no warning uses, and the same again after that.
    private static let colors = [Pal.volt, Pal.tx1, Pal.coolant]

    var body: some View {
        ScrollViewReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s16) {
                    if !gone, let days {
                        ScreenHeader(title: trip.title, subtitle: LongTripMath.span(trip.days.lowerBound, trip.days.upperBound))
                        let fuel = fuel(days)
                        if days.isEmpty {
                            Text("There are no rides on these days now.").font(TGFont.bodyS).foregroundStyle(Pal.tx2).accessibilityIdentifier("long-trip-empty")
                        } else {
                            story(days, fuel)
                        }
                        costs(fuel).id("costs")
                        Button("Change its name or days") { editing = true }
                            .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("long-trip-edit")
                        Button("Delete trip", role: .destructive) { confirmDelete = true }
                            .font(TGFont.button).foregroundStyle(Pal.red).frame(maxWidth: .infinity, minHeight: 44)
                            .accessibilityIdentifier("long-trip-delete")
                            .confirmationDialog("Delete this trip?", isPresented: $confirmDelete, titleVisibility: .visible) {
                                Button("Delete trip", role: .destructive, action: delete)
                            } message: { Text("Its rides stay in the logbook. Its costs go with it.") }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .task(id: read == nil) {
                if read != nil, LaunchArgs.value("-scrollTo") == "costs" { page.scrollTo("costs", anchor: .top) }
            }
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        // Also on the way back from a ride, which may have been deleted or split there.
        .onAppear(perform: look)
        .onChange(of: recorder.current == nil) { look() }
        .task(id: days) { await readSamples() }
        .navigationDestination(item: $ride) { RideDetailView(ride: $0) }
        .sheet(item: $cost) { TripCostSheet(trip: trip, draft: $0) }
        .sheet(isPresented: $editing) { EditTripSheet(trip: trip) { _ in look() } }
    }

    // MARK: Reading

    private func look() {
        guard !gone else { return }
        let now = TripDay.all(in: trip.days, out: trip.out, context: context, bike: bike, recorder: recorder)
        guard now != days else { return }
        read = nil
        days = now
    }

    private func readSamples() async {
        guard let days, !days.isEmpty else { return }
        let ids = days.map { ($0.id, $0.rides.map(\.id)) }, pump = pump != nil, key = bike.bikes.active?.key
        let store = context.container, recording = recorder.current?.persistentModelID
        let got = await Task.detached { TripRead.of(ids, pump: pump, bike: key, except: recording, store: store) }.value
        if !Task.isCancelled { read = got }
    }

    private var own: [FillUp] { fills.filter { bike.bikes.own($0.bikeKey) } }
    private var pump: Double? { PumpMileage.kmPerLitre(own.map(\.pumped)) }

    /// Nothing until the gauge has been read: a guess from the distance would change under the rider's eyes.
    private func fuel(_ days: [TripDay]) -> TripFuel? {
        guard let read else { return nil }
        let on = Set(days.map(\.day))
        let rides = days.flatMap { d in d.rides.map { GaugeFuel.Ride(km: $0.km, pct: read.days[d.id]?.used[$0.id]) } }
        return TripFuel(rides: rides, usual: pump ?? read.gauge, litresPerPoint: Tank.litres / 100,
                        fills: own.filter { on.contains(CalendarDay($0.date)) }.map(\.burn), perLitre: fuels.now.perLitre)
    }

    private func delete() {
        gone = true
        context.delete(trip)
        try? context.save()
        dismiss()
    }

    // MARK: The trip

    @ViewBuilder private func story(_ days: [TripDay], _ fuel: TripFuel?) -> some View {
        if let read {
            TripMap(days: days.enumerated().map { i, d in (read.days[d.id]?.lines ?? [], Self.colors[i % Self.colors.count]) })
            let lost = days.reduce(0) { $0 + (read.days[$1.id]?.noRoute ?? 0) }
            if lost > 0 {
                CareNote(lost == 1 ? "1 ride has no route, so it's missing from the map." : "\(lost) rides have no route, so they're missing from the map.")
                    .accessibilityIdentifier("long-trip-no-route")
            }
        } else {
            RoundedRectangle(cornerRadius: Space.card).fill(Pal.bg1).frame(height: TripMap.height)
        }
        TileGrid(columns: 2) {
            MetricTile(label: "Distance", value: Fmt.int(Int(days.reduce(0) { $0 + $1.km }.rounded())), unit: "km")
            MetricTile(label: "Riding time", value: Fmt.duration(days.reduce(0) { $0 + $1.seconds }))
            MetricTile(label: "Fuel", value: fuel.map { Fmt.about(Fmt.km($0.litres)) }, unit: "L")
            MetricTile(label: "Fuel cost", value: fuel.map { Fmt.about(Fmt.money($0.rupees)) })
        }
        .accessibilityIdentifier("long-trip-totals")
        // Two Mondays in one trip are told apart by their dates.
        let named = Set(days.map { $0.id % 7 }).count == days.count
        GroupSection(title: "Day by day") {
            ForEach(Array(days.enumerated()), id: \.element.id) { i, d in
                if i > 0 { RowDivider() }
                dayRow(d, i, named: named)
                if open == d.id {
                    ForEach(d.rides) { r in rideRow(r) }
                }
            }
        }
        CareNote("One colour a day, on the map and in the list\(days.count > Self.colors.count ? ", and the same again after \(Self.colors.count) days" : ""). Tap a day for its rides.")
    }

    private func dayRow(_ d: TripDay, _ i: Int, named: Bool) -> some View {
        let date = d.day.at(hour: 12), longest = read?.days[d.id]?.longestS
        return Button { withAnimation(.snappy(duration: 0.2)) { open = open == d.id ? nil : d.id } } label: {
            HStack(spacing: Space.s16) {
                Circle().fill(Self.colors[i % Self.colors.count]).frame(width: 12, height: 12)
                SideBySide(alignment: .center, spacing: Space.s8) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(date.formatted(named ? .dateTime.weekday(.wide) : .dateTime.weekday(.abbreviated).day().month(.abbreviated)))
                            .font(TGFont.button).foregroundStyle(Pal.tx1)
                        Text("\(TripDay.rides(d.rides.count)) · \(Fmt.duration(d.seconds)) riding").font(TGFont.caption).foregroundStyle(Pal.tx3)
                        if let longest { Text("Longest without a break \(Fmt.duration(longest))").font(TGFont.caption).foregroundStyle(Pal.tx3) }
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                    Reading(value: Fmt.int(Int(d.km.rounded())), unit: "km", font: TGFont.numS)
                }
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityHint(open == d.id ? "Hides its rides" : "Shows its rides")
        .accessibilityIdentifier("long-trip-day-\(i)")
    }

    private func rideRow(_ r: TripRide) -> some View {
        Button {
            let at = r.start
            ride = try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start == at })).first
        } label: {
            ListRow(title: Ride.title(r.start), detail: "\(TripDay.km(r.km)) · \(Fmt.duration(r.seconds)) riding") {
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
            .padding(.leading, 28)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("long-trip-ride")
    }

    // MARK: What it cost

    @ViewBuilder private func costs(_ fuel: TripFuel?) -> some View {
        let paid = trip.costs.sorted { ($0.what == .rest ? 1 : 0, $0.added) < ($1.what == .rest ? 1 : 0, $1.added) }
        let total = (fuel?.rupees ?? 0) + paid.reduce(0) { $0 + $1.rupees }
        let reading = read == nil && days?.isEmpty == false
        GroupSection(title: "Cost") {
            costRow("Fuel", reading ? "Reading the gauge" : fuel?.basis ?? "Nothing to work it out from", fuel.map { Fmt.about(Fmt.money($0.rupees)) })
                .accessibilityIdentifier("trip-cost-fuel")
            ForEach(paid) { c in
                RowDivider()
                Button { cost = TripCostDraft(c) } label: { costRow(c.what.label, c.note, Fmt.money(c.rupees)) }
                    .buttonStyle(.plain)
                    .accessibilityHint("Opens it to change or delete")
                    .accessibilityIdentifier("trip-cost")
            }
            RowDivider()
            // Without the fuel it would be less than the trip cost, so it says what it adds up.
            costRow("Total", fuel == nil && !reading ? "Without the fuel" : nil, reading ? nil : fuel == nil ? Fmt.money(total) : Fmt.about(Fmt.money(total)))
                .accessibilityIdentifier("trip-cost-total")
        }
        Button("Add a cost") { cost = TripCostDraft() }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("trip-cost-add")
        CareNote("Kept with the trip. Stay and food are not running costs, so they never change the bike's cost per km.")
    }

    private func costRow(_ title: String, _ detail: String?, _ value: String?) -> some View {
        ListRow(title: title, detail: detail) {
            Text(value ?? "–").font(TGFont.numS).monospacedDigit().foregroundStyle(value == nil ? Pal.tx4 : Pal.tx1).fixedSize()
        }
        .accessibilityElement(children: .combine)
    }
}

/// Every day's rides on one drawing, with no map under it, so nothing about the trip leaves the phone.
private struct TripMap: View {
    let days: [(lines: [DayRead.Line], color: Color)]
    static let height: CGFloat = 210

    var body: some View {
        let all = days.flatMap { $0.lines.flatMap(\.points) }
        ZStack {
            RoundedRectangle(cornerRadius: Space.card, style: .continuous).fill(Pal.bg1)
            if all.isEmpty {
                Text("None of these rides has a route").font(TGFont.bodyS).foregroundStyle(Pal.tx3)
            } else {
                Canvas { c, size in draw(c, size, all) }
                    .accessibilityElement()
                    .accessibilityLabel("Where the trip went, one colour a day")
                    .accessibilityIdentifier("long-trip-map")
            }
        }
        .frame(height: Self.height)
    }

    private func draw(_ c: GraphicsContext, _ size: CGSize, _ all: [DayRead.Point]) {
        let west = all.map(\.lon).min()!, north = all.map(\.lat).max()!, south = all.map(\.lat).min()!
        let across = 111_320 * cos((north + south) / 2 * .pi / 180)
        let w = max((all.map(\.lon).max()! - west) * across, 1), h = max((north - south) * 111_320, 1), pad = 24.0
        let scale = min((size.width - pad * 2) / w, (size.height - pad * 2) / h)
        let left = (size.width - w * scale) / 2, top = (size.height - h * scale) / 2
        func on(_ p: DayRead.Point) -> CGPoint { CGPoint(x: left + (p.lon - west) * across * scale, y: top + (north - p.lat) * 111_320 * scale) }
        for d in days {
            for l in d.lines {
                c.stroke(Path { $0.addLines(l.points.map(on)) }, with: .color(d.color), style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
            }
        }
        for end in [all.first!, all.last!].map(on) {
            func dot(_ r: CGFloat) -> Path { Path(ellipseIn: CGRect(x: end.x - r, y: end.y - r, width: r * 2, height: r * 2)) }
            c.fill(dot(8), with: .color(Pal.bg1))
            c.fill(dot(6), with: .color(Pal.tx1))
        }
    }
}
