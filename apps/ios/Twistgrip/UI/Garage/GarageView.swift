import SwiftData
import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// Home: the bike at a glance, what it's connected to, and the way into bike health.
struct GarageView: View {
    let openFuel: () -> Void
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(AlertCenter.self) private var alerts
    @AppStorage(Prefs.riderName) private var riderName = ""
    @State private var openHealth = LaunchArgs.has("-openHealth")
    @State private var openAlerts = LaunchArgs.has("-openAlerts")
    @State private var openFindBike = LaunchArgs.has("-openFindBike")
    @State private var openLaunch = LaunchArgs.has("-openLaunch")
    @State private var openLook = LaunchArgs.has("-openLook")
    @State private var stage = Garage3D.stage()
    @State private var openBikes = LaunchArgs.has("-openBikes") || LaunchArgs.has("-openAddBike")

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let t = bike.telemetry
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    header(ctx.date, live: live)
                    SwitchedStrip()
                    UpdateStrip()
                    RainHeadsUp(now: ctx.date)
                    VStack(spacing: Space.s4) {
                        if in3D {
                            Garage3D(fuel: live ? LaunchArgs.value("-previewFuel").flatMap(Int.init) ?? bike.fuel.pct : nil, stage: stage, openFuel: openFuel) { openLook = true }
                        } else {
                            BikeArtView(fuelPct: live ? bike.fuel.pct : nil, scooter: bike.scooter != nil)
                                .frame(height: BikeArtView.height)
                                .opacity(live ? 1 : 0.75)
                        }
                        WheelPressures(now: ctx.date, stage: in3D ? stage : nil)
                        if let s = bike.scooter { bars(live ? t.value(Field.fuelBars) : nil, of: s.fuelBars) }
                    }
                    .padding(.vertical, Space.s8)
                    TileGrid(columns: 2) {
                        MetricTile(label: "Battery", value: live ? bike.voltsText : nil, unit: "V",
                                   detail: live ? batteryDetail : nil, color: live ? batteryColor : Pal.tx1)
                        if bike.scooter == nil {
                            MetricTile(label: "Fuel", value: live ? bike.fuel.pct.map(String.init) : nil, unit: "%",
                                       detail: live ? fuelDetail(t) : nil,
                                       color: (bike.fuel.pct ?? 100) <= 15 ? Pal.amber : Pal.tx1)
                        }
                        MetricTile(label: "Odometer", value: live ? t.odoKm.map { Fmt.km($0) } : nil, unit: "km")
                        // A scooter sends neither its engine light nor its temperature.
                        if bike.scooter == nil {
                            MetricTile(label: "Engine", value: live ? engineText(t) : nil,
                                       detail: live ? t.engineTempC.map { "\($0) °C" } : nil,
                                       color: t[Field.mil] == 1 ? Pal.amber : Pal.tx1)
                        }
                    }
                    sourceCard(live: live)
                    NavigationLink { HealthView() } label: {
                        ListRow(title: "Bike health", detail: bike.scooter == nil ? "Battery, engine light, tyres, service and chain" : "Battery and service",
                                systemImage: "heart.text.square") {
                            Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                        }
                        .card()
                    }
                    .buttonStyle(.plain)
                    FindBikeLink()
                    LaunchLink()
                    AlertsLink(bike: bike.bikes.active?.key, now: ctx.date)
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
        }
        .background(Pal.bg0)
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $openBikes) { BikesSheet() }
        .fullScreenCover(isPresented: $openLook) { BikeLookView() }
        .navigationDestination(isPresented: $openHealth) { HealthView() }
        .onChange(of: alerts.openHealth, initial: true) { _, open in
            guard open else { return }
            alerts.openHealth = false
            openHealth = true
        }
        .navigationDestination(isPresented: $openAlerts) { AlertsView() }
        .navigationDestination(isPresented: $openFindBike) { FindBikeView() }
        .navigationDestination(isPresented: $openLaunch) { LaunchView() }
    }

    /// The model is of the RTR 310; the others keep their drawings. So does an iPhone that can't draw it.
    private var in3D: Bool { bike.profile.id == Models.rtr310.id && bike.scooter == nil && BikeGraphics.shared.works }

    private func header(_ now: Date, live: Bool) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(now.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).hour().minute()))
                .font(TGFont.mono(11)).foregroundStyle(Pal.tx3).textCase(.uppercase)
                .padding(.top, Space.s16)
            Text(greeting(now)).font(TGFont.heading).foregroundStyle(Pal.tx1).lineLimit(1).minimumScaleFactor(0.6)
            if let active = bike.bikes.active {
                BikePill(bike: active, live: live && bike.source == .bike) { openBikes = true }
            }
            // The pill's dot and the card below say the rest once there is a bike.
            if bike.bikes.active == nil || bike.source == .demo {
                HStack(spacing: Space.s8) {
                    StatusDot(color: live ? Pal.volt : Pal.tx4)
                    Text(statusLine(live)).font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                }
            }
        }
    }

    private func greeting(_ now: Date) -> String {
        let h = Calendar.current.component(.hour, from: now)
        let part = h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening"
        let name = riderName.trimmingCharacters(in: .whitespaces)
        return name.isEmpty ? part : "\(part), \(name.capitalized)"
    }

    private func statusLine(_ live: Bool) -> String {
        switch bike.source {
        case .demo: return live ? "Demo bike running · invented data" : "Demo bike paused"
        case .bike: return live ? "\(bike.profile.shortName) live" : "\(bike.profile.shortName) · no data for a moment"
        case .none: return bike.hasPairedBike ? bike.link.text : "No bike yet"
        }
    }

    /// A scooter's fuel under its drawing.
    private func bars(_ n: Int?, of all: Int) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack(alignment: .firstTextBaseline, spacing: Space.s8) {
                Text(n.map(String.init) ?? "–").font(TGFont.numM).monospacedDigit()
                    .foregroundStyle(n == nil ? Pal.tx4 : n! <= FuelBars.low ? Pal.amber : Pal.tx1)
                Text(n == nil ? "No fuel reading yet" : "of \(all) bars of fuel").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
            }
            FuelBars(bars: n, of: all, height: 8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(n.map { "Fuel, \($0) of \(all) bars\($0 <= FuelBars.low ? ", low" : "")" } ?? "Fuel, no reading yet")
        .accessibilityIdentifier("garage-bars")
    }

    private var batteryDetail: String? {
        switch bike.charge {
        case .unknown: return nil
        case .resting: return "engine off"
        case .low: return "low"
        case .running: return "engine running"
        case .charging: return "charging"
        case .notCharging: return "not charging"
        }
    }

    private var batteryColor: Color {
        switch bike.charge {
        case .low: return Pal.amber
        case .notCharging: return Pal.red
        default: return Pal.tx1
        }
    }

    /// The gauge reads high on the side stand, so with nothing read upright yet there is no figure to show.
    private func fuelDetail(_ t: Telemetry) -> String? {
        if bike.fuel.pct == nil { return t[Field.sideStandDown] == 1 ? "lift it off the stand" : nil }
        return bike.fuel.rangeKm.map { "\($0) km range" }
    }

    private func engineText(_ t: Telemetry) -> String? {
        if t[Field.mil] == 1 { return "Check" }
        return t.has(Field.mil) ? "Normal" : nil
    }

    private func sourceCard(live: Bool) -> some View {
        // Dark on the lime card, light on the dark one.
        let ink = live ? Pal.inkOnFill : Pal.tx1
        return HStack(spacing: Space.s12) {
            ZStack {
                Circle().fill(ink.opacity(0.15)).frame(width: 36, height: 36)
                Circle().fill(recorder.recording ? Pal.red : ink).frame(width: 10, height: 10)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(sourceTitle).font(TGFont.button)
                Text(sourceDetail).font(TGFont.caption).opacity(0.75)
            }
            Spacer()
            if bike.source == .demo {
                Button("Stop") { bike.stopDemo() }
                    .font(TGFont.button)
                    .padding(.horizontal, Space.s16).frame(minHeight: 44)
                    .background(ink.opacity(0.12), in: Capsule())
            } else if !bike.hasPairedBike {
                Button("Demo") { bike.startDemo() }
                    .font(TGFont.button)
                    .padding(.horizontal, Space.s16).frame(minHeight: 44)
                    .background(ink.opacity(0.12), in: Capsule())
            }
        }
        .foregroundStyle(ink)
        .padding(Space.s16)
        .background(live ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    private var sourceTitle: String {
        switch bike.source {
        case .demo: return "Demo bike on"
        case .bike: return recorder.recording ? "Recording a ride" : "Bike connected"
        case .none:
            if case .failed(let trouble) = bike.link { return trouble.title }
            return bike.hasPairedBike ? "Waiting for your bike" : "No bike connected"
        }
    }

    private var sourceDetail: String {
        if recorder.recording { return "The ride saves itself when you stop" }
        switch bike.source {
        case .demo: return "Records once it pulls away"
        case .bike: return "Rides log themselves when you ride off"
        case .none:
            if case .failed = bike.link { return "Settings has what to try next" }
            return bike.hasPairedBike ? "Switch the ignition on" : "Pair in Settings, or try the demo bike"
        }
    }
}

/// The way into the alerts, with the newest one of the active bike.
private struct AlertsLink: View {
    let now: Date
    @Query private var latest: [AlertEvent]

    init(bike: String?, now: Date) {
        self.now = now
        var d = FetchDescriptor<AlertEvent>(predicate: #Predicate { $0.bikeKey == nil || $0.bikeKey == bike },
                                            sortBy: [SortDescriptor(\.at, order: .reverse)])
        d.fetchLimit = 1
        _latest = Query(d)
    }

    var body: some View {
        NavigationLink { AlertsView() } label: {
            ListRow(title: "Alerts", detail: detail, systemImage: "bell") {
                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
            }
            .card()
        }
        .buttonStyle(.plain)
    }

    private var detail: String {
        guard let a = latest.first else { return "Indicator left on, low fuel, side stand and more. Nothing flagged yet." }
        let when = a.at.formatted(.relative(presentation: .named))
        return "Latest: \(a.title), \(when)\(a.demo ? " (demo)" : "")"
    }
}
