import Charts
import MapKit
import SwiftData
import SwiftUI
import TwistgripRides

/// One ride: its numbers, its route, and a replay that moves along the route second by second.
struct RideDetailView: View {
    let ride: Ride
    @Environment(BikeModel.self) private var bike
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @Environment(GroupUploads.self) private var uploads
    @Environment(FuelStore.self) private var fuels
    @Environment(Recorder.self) private var recorder
    @Environment(CrashChecks.self) private var crash
    @AppStorage(Prefs.shiftRpm) private var shiftRpm = ShiftLight.usual
    @State private var cursor: Double = 0
    @State private var playing = false
    @State private var rate: Double = 60
    @State private var confirmDelete = false
    @State private var picture = false
    @State private var samples: [RideSample] = []
    /// `samples` as the exported files carry them.
    @State private var rows: [ExportSample] = []
    /// The model the ride was on.
    @State private var model = ""
    /// `samples` cut where the bike wasn't heard for a while: a line across a break would be made up.
    @State private var parts: [[RideSample]] = []
    /// The legs worth showing; empty for a ride without a break.
    @State private var legs: [RideLeg] = []
    /// The fill-up made at a stop, by the stop.
    @State private var fuelStops: [Int: FillUp] = [:]
    @State private var editing: FillUpDraft?
    /// Where the replay ends, when it's one leg's.
    @State private var playTo: Double?
    /// Burned on this ride by the gauge, once it has dropped by at least a point.
    @State private var litres: Double?

    var body: some View {
        // Moved off again while its page was open.
        if recorder.current === ride { carriedOn } else { page.looksForRoutes() }
    }

    private var carriedOn: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                header
                CareNote("You rode on, so this ride is being recorded again. Its page is back once the ride ends.")
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(Pal.bg0)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
    }

    private var page: some View {
        ScrollViewReader { scroll in
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                header
                CrashSection(ride: ride, samples: samples, onMap: !samples.contains { $0.lat != nil } ? nil : { at in
                    playing = false
                    cursor = min(length, max(0, at))
                    withAnimation { scroll.scrollTo("replay", anchor: .top) }
                })
                summary
                if litres != nil, !scooter { CareNote(FuelText.costedAt(fuels.now)) }
                if let unheard { CareNote(unheard) }
                RideRouteCard(start: ride.start, seconds: ride.duration)
                if !legs.isEmpty {
                    LegsSection(start: ride.start, legs: legs, fuel: fuelStops,
                                onLeg: { leg in
                                    cursor = leg.fromS
                                    playTo = leg.toS
                                    playing = true
                                    withAnimation { scroll.scrollTo("replay", anchor: .top) }
                                },
                                onFill: { editing = FillUpDraft($0) }, onSplit: split)
                }
                VStack(spacing: Space.s16) {
                    if samples.contains(where: { $0.lat != nil }) { routeCard }
                    replayControls
                }
                .id("replay")
                chart("Speed", unit: "km/h", value: { Double($0.speedKmh) }, color: Pal.volt)
                chart("RPM", unit: "", value: { Double($0.rpm) }, color: Pal.coolant, light: scooter ? nil : shiftRpm).id("rpm")
                Button("Delete ride", role: .destructive) { confirmDelete = true }
                    .font(TGFont.button).foregroundStyle(Pal.red)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
            .frame(maxWidth: .infinity)
        }
        .scrollIndicators(.hidden)
        .task { if let id = LaunchArgs.value("-scrollTo") { try? await Task.sleep(for: .seconds(1)); scroll.scrollTo(id, anchor: .top) } }
        }
        .background(Pal.bg0)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button { picture = true } label: { Label("Picture of the ride", systemImage: "photo") }
                    if samples.contains(where: { $0.lat != nil && $0.lon != nil }) {
                        ShareLink(item: RideGPX(ride: ride, bike: model, rows: rows), preview: SharePreview("Route (GPX)")) {
                            Label("Export GPX", systemImage: "map")
                        }
                    }
                    ShareLink(item: RideCSV(ride: ride, rows: rows), preview: SharePreview("Every second (CSV)")) {
                        Label("Export CSV", systemImage: "tablecells")
                    }
                } label: {
                    Image(systemName: "square.and.arrow.up").foregroundStyle(Pal.tx1)
                }
                .accessibilityLabel("Share or export ride")
                .disabled(samples.isEmpty)
            }
        }
        .onAppear {
            // Screenshot runs open the picture straight away.
            if samples.isEmpty, LaunchArgs.has("-openRidePicture") { picture = true }
            load()
            // Debug check of the export without the share sheet: both files go to the app's Documents.
            if LaunchArgs.has("-exportRide"), let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
                let gpx = RideGPX(ride: ride, bike: model, rows: rows), csv = RideCSV(ride: ride, rows: rows)
                try? Data(gpx.make().utf8).write(to: docs.appendingPathComponent(gpx.name))
                try? Data(csv.make().utf8).write(to: docs.appendingPathComponent(csv.name))
            }
        }
        .sheet(item: $editing) { FillUpSheet(draft: $0) }
        .navigationDestination(isPresented: $picture) { ShareRideView(ride: ride) }
        .task(id: playing) { await play() }
        .confirmationDialog("Delete this ride?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete ride", role: .destructive) {
                GroupUploads.willDelete([ride])
                InsightStore.forget(ride.start)
                crash.willDelete(ride)
                context.delete(ride)
                try? context.save()
                recorder.reread()
                RidePlaces.shared.refresh()
                uploads.kick()
                dismiss()
            }
        } message: {
            Text("It goes from this phone for good." + (ride.uploadID == nil ? "" : " Your group's copy goes too."))
        }
    }

    private func load() {
        samples = ride.sortedSamples
        rows = RideRows.of(ride, samples)
        model = SharedBike(ride.bikeKey, of: bike).name
        parts = samples.reduce(into: []) { out, s in
            if let last = out.last?.last, s.t - last.t <= Self.gapS { out[out.count - 1].append(s) } else { out.append([s]) }
        }
        litres = ride.fuelUsedPct(samples).flatMap { $0 > 0 ? Tank.litres * Double($0) / 100 : nil }
        legs = RideLegs.shown(ride.legs)
        let stops = RideLegs.stops(legs)
        guard !stops.isEmpty else { fuelStops = [:]; return }
        let from = ride.start, to = ride.end
        let fills = ((try? context.fetch(FetchDescriptor<FillUp>(predicate: #Predicate { $0.date >= from && $0.date <= to }))) ?? [])
            .filter { ride.demo || ride.bikeKey == nil || $0.bikeKey == nil || $0.bikeKey == ride.bikeKey }
        fuelStops = RideLegs.fuelStops(stops, fillsAtS: fills.map { $0.date.timeIntervalSince(from) }).mapValues { fills[$0] }
    }

    /// The rest of the ride from this stop on becomes a ride of its own. This page stays on the first part.
    private func split(_ stop: RideStop) {
        playing = false
        guard ride.split(atS: stop.toS, in: context) != nil else { return }
        recorder.reread()
        RidePlaces.shared.refresh()
        cursor = 0
        load()
        uploads.kick()
    }

    /// Says so when some of the ride happened out of the phone's hearing.
    private var unheard: String? {
        let all = ride.legs
        let gaps = zip(all, all.dropFirst()).filter { $0.0.unheardKm != nil }
        guard !gaps.isEmpty else { return nil }
        let km = gaps.reduce(0) { $0 + ($1.0.unheardKm ?? 0) }, s = gaps.reduce(0) { $0 + $1.1.fromS - $1.0.toS }
        return "\(Fmt.km(km)) km of this was ridden while the phone wasn't connected, over \(Fmt.brief(s)). The distance and riding time count it. The speeds, charts and route leave it out."
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text(ride.start.formatted(.dateTime.weekday(.wide).day().month(.wide).hour().minute())).labelStyle()
                if ride.demo { Chip(text: "Demo", color: Pal.tx3) }
            }
            Text(ride.title).font(TGFont.heading).foregroundStyle(Pal.tx1)
        }
    }

    /// Ridden on a scooter: no gear, and its bars are too coarse to say what one ride burned.
    private var scooter: Bool { bike.bikes.all.first { $0.key == ride.bikeKey }?.model.sendsBars == true }

    private var summary: some View {
        TileGrid(columns: scooter ? 2 : 3) {
            MetricTile(label: "Distance", value: Fmt.km(ride.distanceKm), unit: "km")
            MetricTile(label: ride.stoppedS > 0 ? "Riding" : "Time", value: Fmt.clock(ride.duration))
            MetricTile(label: "Average", value: String(format: "%.0f", ride.avgKmh), unit: "km/h")
            MetricTile(label: "Top", value: "\(ride.topSpeedKmh)", unit: "km/h")
            if !scooter {
                MetricTile(label: "Fuel", value: litres.map { Fmt.about(String(format: "%.2f", $0)) }, unit: "L")
                MetricTile(label: "Cost", value: litres.map { Fmt.about(Fmt.money($0 * fuels.now.perLitre)) })
            }
        }
    }

    // MARK: Route

    private var current: RideSample? {
        samples.last(where: { $0.t <= cursor }) ?? samples.first
    }

    /// Longer than this without a sample and the phone wasn't hearing the bike.
    private static let gapS = 60.0

    /// `current`, unless the cursor is in a break: nothing was read then.
    private var heard: RideSample? { current.flatMap { cursor - $0.t > Self.gapS && cursor < length ? nil : $0 } }

    private var routeCard: some View {
        let lines = parts.map { part in
            part.compactMap { s -> CLLocationCoordinate2D? in
                guard let lat = s.lat, let lon = s.lon else { return nil }
                return CLLocationCoordinate2D(latitude: lat, longitude: lon)
            }
        }
        return ZStack(alignment: .bottomLeading) {
            Map(initialPosition: .automatic, interactionModes: [.zoom, .pan]) {
                ForEach(lines.indices, id: \.self) { MapPolyline(coordinates: lines[$0]).stroke(Pal.volt, lineWidth: 4) }
                if let first = lines.lazy.compactMap(\.first).first {
                    Annotation("Start", coordinate: first) { Circle().stroke(Pal.tx1, lineWidth: 2).frame(width: 12, height: 12) }
                        .annotationTitles(.hidden)
                }
                if let c = current, let lat = c.lat, let lon = c.lon {
                    Annotation("Now", coordinate: CLLocationCoordinate2D(latitude: lat, longitude: lon)) {
                        Circle().fill(Pal.volt).frame(width: 16, height: 16)
                            .overlay(Circle().stroke(Pal.volt.opacity(0.35), lineWidth: 8))
                    }
                    .annotationTitles(.hidden)
                }
            }
            .mapStyle(.standard(elevation: .flat, emphasis: .muted, pointsOfInterest: .excludingAll))
            .environment(\.colorScheme, .dark)
            HStack(spacing: Space.s16) {
                readout(heard.map { "\($0.speedKmh)" }, "km/h")
                if !scooter { readout(heard.map { $0.gear == 0 ? "N" : "\($0.gear)" }, "gear") }
                readout(heard.map { $0.rpm.formatted() }, "rpm")
            }
            .padding(Space.s12)
            .background(Pal.bg0.opacity(0.85), in: RoundedRectangle(cornerRadius: 12))
            .padding(Space.s12)
        }
        .frame(height: 320)
        .clipShape(RoundedRectangle(cornerRadius: Space.card, style: .continuous))
    }

    private func readout(_ v: String?, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(v ?? "–").font(TGFont.numS).foregroundStyle(Pal.tx1).monospacedDigit()
            Text(unit).labelStyle()
        }
    }

    // MARK: Replay

    private var length: Double { max(1, samples.last?.t ?? 1) }

    private var replayControls: some View {
        VStack(spacing: Space.s12) {
            Slider(value: $cursor, in: 0...length) { if $0 { playTo = nil } }.tint(Pal.volt)
            HStack {
                Text(ride.start.addingTimeInterval(cursor).formatted(date: .omitted, time: .standard))
                    .font(TGFont.mono(11)).foregroundStyle(Pal.tx3)
                Spacer()
                Text(ride.end.formatted(date: .omitted, time: .shortened)).font(TGFont.mono(11)).foregroundStyle(Pal.tx3)
            }
            HStack(spacing: Space.s8) {
                roundButton("backward.fill") { cursor = max(0, cursor - 30) }
                Button { if cursor >= length { cursor = 0 }; if !playing { playTo = nil }; playing.toggle() } label: {
                    Image(systemName: playing ? "pause.fill" : "play.fill").font(.system(size: 22, weight: .bold))
                        .foregroundStyle(Pal.inkOnFill).frame(width: 60, height: 60).background(Pal.volt, in: Circle())
                }
                .accessibilityLabel(playing ? "Pause" : "Play")
                roundButton("forward.fill") { cursor = min(length, cursor + 30) }
                Spacer(minLength: 0)
                HStack(spacing: 2) {
                    ForEach([30.0, 60, 120], id: \.self) { r in
                        Button("×\(Int(r))") { rate = r }
                            .font(TGFont.mono(12, weight: 600).fixed)
                            .foregroundStyle(rate == r ? Pal.tx1 : Pal.tx3)
                            .frame(width: 40, height: 40)
                            .background(rate == r ? Pal.bg3 : .clear, in: Capsule())
                    }
                }
                .padding(3)
                .background(Pal.bg1, in: Capsule())
            }
        }
        .card()
    }

    private func roundButton(_ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).foregroundStyle(Pal.tx1).frame(width: 44, height: 44).background(Pal.bg2, in: Circle())
        }
    }

    private func play() async {
        guard playing else { return }
        while playing && !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(50))
            // Paused, dragged or split while asleep.
            guard playing, !Task.isCancelled else { return }
            let end = min(length, playTo ?? length)
            var next = cursor + rate * 0.05
            // Straight over a break.
            if let i = parts.firstIndex(where: { ($0.first?.t ?? 0) > next }), i > 0, let last = parts[i - 1].last, next > last.t { next = parts[i][0].t }
            cursor = min(end, next)
            if cursor >= end { playing = false; playTo = nil }
        }
    }

    private func chart(_ title: String, unit: String, value: @escaping (RideSample) -> Double, color: Color, light: Int? = nil) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text(title).labelStyle()
                if let light { Text("Shift light \(light.formatted())").labelStyle(Pal.amber) }
                Spacer()
                if let c = heard { Text("\(Int(value(c)).formatted()) \(unit)".uppercased()).font(TGFont.mono(11, weight: 600)).foregroundStyle(Pal.tx1) }
            }
            Chart {
                ForEach(parts.indices, id: \.self) { i in
                    ForEach(parts[i], id: \.t) { s in
                        LineMark(x: .value("Time", s.t), y: .value(title, value(s)), series: .value("Part", i))
                            .foregroundStyle(color)
                            .lineStyle(StrokeStyle(lineWidth: 1.5))
                            .interpolationMethod(.stepEnd)
                    }
                }
                if let light { RuleMark(y: .value("Shift light", light)).foregroundStyle(Pal.amber).lineStyle(StrokeStyle(lineWidth: 1, dash: [5, 4])) }
                RuleMark(x: .value("Now", cursor)).foregroundStyle(Pal.tx2.opacity(0.6)).lineStyle(StrokeStyle(lineWidth: 1))
            }
            .chartXAxis(.hidden)
            .chartYAxis { AxisMarks(position: .leading) { _ in AxisGridLine().foregroundStyle(Pal.hairline); AxisValueLabel().foregroundStyle(Pal.tx3) } }
            .chartXScale(domain: 0...length)
            .frame(height: 110)
            .chartOverlay { proxy in
                GeometryReader { _ in
                    SidewaysTouch { x in
                        if let t: Double = proxy.value(atX: x) { cursor = min(length, max(0, t)) }
                    }
                }
            }
        }
        .card()
    }
}

/// A tap or a sideways drag, by where it is across the view. An upward swipe is left to the page's own scroll.
private struct SidewaysTouch: UIViewRepresentable {
    let at: (CGFloat) -> Void

    func makeUIView(context: Context) -> Pad { Pad() }
    func updateUIView(_ view: Pad, context: Context) { view.at = at }

    final class Pad: UIView, UIGestureRecognizerDelegate {
        var at: (CGFloat) -> Void = { _ in }

        init() {
            super.init(frame: .zero)
            let pan = UIPanGestureRecognizer(target: self, action: #selector(touched))
            pan.maximumNumberOfTouches = 1
            pan.delegate = self
            addGestureRecognizer(pan)
            addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(touched)))
        }

        required init?(coder: NSCoder) { fatalError("made in code") }

        @objc private func touched(_ g: UIGestureRecognizer) { at(g.location(in: self).x) }

        override func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard g.view === self, let pan = g as? UIPanGestureRecognizer else { return true }   // the page's scroll asks here too
            let v = pan.velocity(in: self)
            return abs(v.x) > abs(v.y)
        }
    }
}
