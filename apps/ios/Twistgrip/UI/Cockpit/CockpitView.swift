import SwiftUI
import TwistgripGroups
import TwistgripProtocol

/// The live cockpit: rev gauge, speed and gear in the middle, the throttle trace and the ride's numbers below.
struct CockpitView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @AppStorage(Prefs.cockpitTheme) private var theme = CockpitTheme.night
    @Environment(GroupRide.self) private var group
    /// When the group's signals close by themselves. Nil while they're closed.
    @State private var panelUntil: Date?
    /// When this rider's own signal got through, so its card can make way.
    @State private var sentAt: Date?
    private var p: Palette { theme.palette }
    private var grouped: Bool { group.on && group.takesSignals }

    var body: some View {
        screen
        .background(p.bg0.ignoresSafeArea())
        .overlay { SpeedFlash() }
        .environment(\.pal, p)
        .preferredColorScheme(theme == .sunlight ? .light : .dark)
        .animation(.easeInOut(duration: 0.3), value: theme)
        .onAppear { UIApplication.shared.isIdleTimerDisabled = keepScreenOn }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
        .onChange(of: phase, initial: true) { _, now in group.cockpitShowing = now == .active }
        .onDisappear { group.cockpitShowing = false }
        .onChange(of: group.mine?.sent, initial: true) { _, sent in sentAt = sent == true ? .now : nil }
        .task(id: panelUntil) {
            guard let until = panelUntil else { return }
            try? await Task.sleep(for: .seconds(until.timeIntervalSinceNow))
            if !Task.isCancelled { panelUntil = nil }
        }
        .statusBarHidden()
    }

    /// Kept apart from `body`: with every modifier on it, the compiler gives up on the types.
    private var screen: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 20)) { ctx in
            GeometryReader { geo in page(ctx.date, size: geo.size) }
        }
    }

    @ViewBuilder private func page(_ date: Date, size: CGSize) -> some View {
        let live = bike.isLive(at: date)
        let t = bike.telemetry
        let panel = grouped && panelUntil != nil
        let note = panel ? nil : note(date)
        // The gauges fill the screen, so their text can't grow with the phone's setting. The signals scroll.
        let largest: DynamicTypeSize = panel ? .xxxLarge : .large
        VStack(spacing: Space.s12) {
            topBar(date, live: live)
            if panel {
                signalPanel(date, speed: live ? t.value(Field.speedKmh) : nil)
            } else {
                note
                if let s = bike.scooter {
                    ScooterGauges(scooter: s, live: live, speedSize: min(150, max(72, (size.height - (note == nil ? 430 : 530)) * 0.75)))
                } else {
                    IndicatorRow(indicator: live ? t[Field.indicator] : Indicator.off, rpm: live ? t[Field.rpm] : 0)
                    RevGauge(rpm: live ? max(0, t[Field.rpm]) : 0, speed: live ? t.value(Field.speedKmh) : nil,
                             gear: live ? t.gear : nil, mode: live ? modeName(t) : nil, stale: !live)
                        // Everything else takes about 450 pt; the gauge gets the rest, so the cockpit fits a 667 pt phone too.
                        .frame(height: min(size.width - Space.s32, max(180, size.height - (grouped ? 462 : 450))))
                    // Whatever the group says takes the trace's place for a few seconds, so nothing else moves.
                    if note == nil { ThrottleTrace(samples: bike.throttleTrace, now: date, current: live ? t.value(Field.throttlePct) : nil) }
                    tiles(t, live: live)
                }
                Spacer(minLength: 0)
                HoldToLeave { dismiss() }
            }
        }
        .padding(.horizontal, Space.s16)
        .padding(.bottom, Space.s8)
        .dynamicTypeSize(DynamicTypeSize.large...largest)
    }

    private func modeName(_ t: Telemetry) -> String? {
        t.value(Field.rideMode).map { "Mode \($0)" }
    }

    // MARK: The group

    /// What has just come in from the group, or how this rider's own signal is doing. Nil when neither is new.
    private func note(_ now: Date) -> AnyView? {
        guard grouped else { return nil }
        if let n = group.signals.news, n.fresh(now) {
            return AnyView(SignalCard(kind: n.kind, title: "\(n.name) \(n.kind.says)", detail: group.rider(n.short)?.whereText) { EmptyView() }
                .accessibilityElement(children: .combine).accessibilityIdentifier("signal-news"))
        }
        // One that's still waiting for a connection stays until it's gone. A sent one makes way.
        if let mine = group.mine, sentAt.map({ now.timeIntervalSince($0) < SignalNews.shownS }) ?? true {
            return AnyView(SentCard(mine: mine) { group.takeBack() })
        }
        return nil
    }

    /// The four signals in place of the gauges, with the speed still there. It closes by itself.
    private func signalPanel(_ now: Date, speed: Int?) -> some View {
        let left = max(0, Int((panelUntil ?? now).timeIntervalSince(now).rounded(.up)))
        return ScrollView {
            VStack(alignment: .leading, spacing: Space.s12) {
                ForEach(group.standing(now).prefix(3), id: \.signal.id) { SignalLine(signal: $0.signal, now: now, name: $0.name) }
                if let mine = group.mine { SentCard(mine: mine) { group.takeBack() } }
                SignalTiles { group.tell($0); panelUntil = nil }
                HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                    Text(speed.map(String.init) ?? "–").font(TGFont.archivo(44, width: 66, weight: 700)).monospacedDigit().foregroundStyle(p.tx1)
                    Text("km/h").font(TGFont.bodyS).foregroundStyle(p.tx3)
                    Spacer()
                    if left <= 60 { Text("Closes by itself in \(left) s").font(TGFont.archivo(13)).monospacedDigit().foregroundStyle(p.tx3) }
                }
                Button { panelUntil = nil } label: {
                    Text("Close").font(TGFont.button).foregroundStyle(p.tx1).frame(maxWidth: .infinity, minHeight: 56).background(p.bg2, in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize)
        .accessibilityIdentifier("signal-panel")
    }

    private func groupButton(_ now: Date) -> some View {
        let open = panelUntil != nil
        let standing = group.standing(now)
        return Button {
            // Long enough to hear all of it.
            panelUntil = open ? nil : .now.addingTimeInterval(UIAccessibility.isVoiceOverRunning ? 120 : 10)
        } label: {
            Image(systemName: "person.2").font(.system(size: 20, weight: .medium))
                .foregroundStyle(open ? p.accent : p.tx1)
                .frame(width: 56, height: 56).background(p.bg2, in: Circle())
                .overlay { if open { Circle().strokeBorder(p.accent, lineWidth: 2) } }
                .overlay(alignment: .topTrailing) {
                    if !standing.isEmpty {
                        Circle().fill(standing.contains { $0.signal.kind == .help } ? p.danger : p.warn).frame(width: 12, height: 12).padding(Space.s8)
                    }
                }
        }
        .accessibilityLabel(open ? "Close" : "Tell the group")
        .accessibilityValue(standing.map { "\($0.name) \($0.signal.kind.says)" }.joined(separator: ", "))
        .accessibilityIdentifier("cockpit-group")
    }

    private func topBar(_ now: Date, live: Bool) -> some View {
        HStack(spacing: Space.s12) {
            HStack(spacing: Space.s8) {
                StatusDot(color: live ? p.accent : p.tx4)
                Text(sourceText).font(TGFont.label).tracking(1).foregroundStyle(p.tx2)
                if let r = recorder.current {
                    Text(Fmt.clock(now.timeIntervalSince(r.start) - r.stoppedS)).font(TGFont.mono(14, weight: 600)).foregroundStyle(p.tx1)
                }
            }
            .padding(.horizontal, Space.s12).frame(minHeight: 40)
            .background(p.bg2, in: Capsule())
            if live {
                Text(String(format: "%.1f/s", bike.framesPerSecond)).font(TGFont.mono(11)).foregroundStyle(p.tx3)
            } else {
                Text(bike.lastFrameAt == nil ? "NO DATA" : "STALE").font(TGFont.label).tracking(1).foregroundStyle(p.warn)
            }
            Spacer()
            if grouped { groupButton(now) }
            if grouped, panelUntil != nil {
                Button { panelUntil = nil } label: {
                    Image(systemName: "xmark").font(.system(size: 18, weight: .semibold)).foregroundStyle(p.tx1)
                        .frame(width: 56, height: 56).background(p.bg2, in: Circle())
                }
                .accessibilityLabel("Close")
            } else {
                Button { theme = theme == .sunlight ? .night : .sunlight } label: {
                    Image(systemName: theme == .sunlight ? "sun.max.fill" : "sun.max")
                        .frame(width: 44, height: 44).background(p.bg2, in: Circle())
                }
                .foregroundStyle(theme == .sunlight ? p.accent : p.tx2)
                .accessibilityLabel("Sunlight colours")
                .accessibilityValue(theme == .sunlight ? "On" : "Off")
            }
        }
        .padding(.top, Space.s8)
    }

    private var sourceText: String {
        switch bike.source {
        case .demo: return "DEMO"
        case .bike: return bike.profile.shortName.uppercased()
        case .none: return "NO BIKE"
        }
    }

    private func tiles(_ t: Telemetry, live: Bool) -> some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: Space.s12), GridItem(.flexible())], spacing: Space.s12) {
            MetricTile(label: "This ride", value: recorder.current.map { Fmt.km($0.distanceKm) }, unit: "km")
            MetricTile(label: "Range", value: live ? bike.fuel.rangeKm.map(String.init) : nil, unit: "km")
            MetricTile(label: "Fuel", value: live ? bike.fuel.pct.map(String.init) : nil, unit: "%",
                       color: (bike.fuel.pct ?? 100) <= 15 ? p.warn : p.tx1)
            MetricTile(label: "Top speed", value: live ? t.value(Field.topSpeedKmh).map(String.init) : nil, unit: "km/h")
        }
    }
}

/// A scooter's cockpit: the speed, the fuel in the bars it sends, and what else it says. No gear, indicators, range or
/// red zone, because it sends none of them.
private struct ScooterGauges: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.pal) private var p
    let scooter: ModelProfile
    let live: Bool
    let speedSize: CGFloat

    var body: some View {
        let t = bike.telemetry
        let bars = live ? t.value(Field.fuelBars) : nil
        VStack(spacing: Space.s12) {
            Spacer(minLength: 0)
            VStack(spacing: 0) {
                Text("Speed").labelStyle()
                Text(live ? t.value(Field.speedKmh).map(String.init) ?? "–" : "–")
                    .font(TGFont.archivo(speedSize, width: 66, weight: 700)).monospacedDigit()
                    .foregroundStyle(live ? p.tx1 : p.tx4).contentTransition(.numericText())
                Text("km/h").font(TGFont.bodyS).foregroundStyle(p.tx3)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(live ? t.value(Field.speedKmh).map { "\($0) kilometres an hour" } ?? "No speed" : "No speed")
            Spacer(minLength: 0)
            VStack(spacing: Space.s8) {
                HStack {
                    Text("Fuel").labelStyle()
                    Spacer()
                    Text(bars.map { "\($0) of \(scooter.fuelBars) bars" } ?? "–").font(TGFont.button).monospacedDigit()
                        .foregroundStyle(bars.map { $0 <= FuelBars.low ? p.warn : p.tx1 } ?? p.tx4)
                }
                FuelBars(bars: bars, of: scooter.fuelBars)
            }
            .card(padding: Space.s12)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("scooter-fuel")
            LazyVGrid(columns: [GridItem(.flexible(), spacing: Space.s12), GridItem(.flexible())], spacing: Space.s12) {
                MetricTile(label: "Revs", value: live ? t.value(Field.rpm)?.formatted() : nil, unit: "rpm")
                MetricTile(label: "Mode", value: live ? t.value(Field.rideMode).map { $0 == 1 ? "Power" : "Eco" } : nil)
                MetricTile(label: "Trip", value: recorder.current.map { Fmt.km($0.distanceKm) }, unit: "km")
                MetricTile(label: "Battery", value: live ? bike.voltsText : nil, unit: "V",
                           color: bike.charge == .notCharging ? p.danger : bike.charge == .low ? p.warn : p.tx1)
            }
        }
    }
}

/// The arc of revs, 0 to 12,000, with the redline from 10,000. Speed and gear sit inside it.
struct RevGauge: View {
    @Environment(\.pal) private var p
    static let maxRPM = 12_000.0
    static let redline = 10_000.0
    private static let designSide: CGFloat = 360
    let rpm: Int
    let speed: Int?
    let gear: Int?
    let mode: String?
    var stale = false

    private let startAngle = 135.0, sweep = 270.0

    var body: some View {
        GeometryReader { geo in
            let side = min(geo.size.width, geo.size.height)
            let lw = side * 0.05
            // The readouts are laid out for a gauge at least this wide and shrink with a smaller one, so the
            // mode chip and the labels keep clear of the numbers round the arc.
            let full = max(side, Self.designSide)
            let frac = min(1, Double(rpm) / Self.maxRPM)
            let redFrac = Self.redline / Self.maxRPM
            ZStack {
                arc(0, 1).stroke(p.bg2, style: StrokeStyle(lineWidth: lw, lineCap: .butt))
                arc(redFrac, 1).stroke(p.danger.opacity(0.35), style: StrokeStyle(lineWidth: lw, lineCap: .butt))
                arc(0, frac).stroke(frac >= redFrac ? p.danger : p.accent, style: StrokeStyle(lineWidth: lw, lineCap: .butt))
                    .shadow(color: p.accent.opacity(stale || !p.glows ? 0 : 0.35), radius: 10)
                ticks(side: side)
                VStack(spacing: full * 0.008) {
                    if let mode { Chip(text: mode, color: p.tx2) }
                    Text(speed.map(String.init) ?? "–")
                        .font(TGFont.archivo(full * 0.25, width: 66, weight: 700)).monospacedDigit()
                        .foregroundStyle(stale ? p.tx4 : p.tx1)
                        .contentTransition(.numericText())
                    Text("KM/H").labelStyle()
                    Text(gear.map { $0 == 0 ? "N" : String($0) } ?? "–")
                        .font(TGFont.archivo(full * 0.1, width: 66, weight: 700))
                        .foregroundStyle(gear == 0 ? p.accent : p.tx1)
                        .frame(width: full * 0.14, height: full * 0.14)
                        .background(p.bg2, in: RoundedRectangle(cornerRadius: 12))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.hairline))
                    Text("GEAR").labelStyle()
                }
                .fixedSize()
                .scaleEffect(side / full)
                .frame(width: side, height: side)
                .offset(y: side * 0.02)
                Text("× 1000 RPM").font(TGFont.mono(9 * side / full)).foregroundStyle(p.tx3)
                    .position(x: side / 2, y: side * 0.9)
            }
            .frame(width: side, height: side)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(speed.map { "\($0) kilometres an hour" } ?? "No speed"), gear \(gear.map(String.init) ?? "unknown"), \(rpm) RPM")
    }

    private func arc(_ from: Double, _ to: Double) -> some Shape {
        GaugeArc(start: startAngle + sweep * from, end: startAngle + sweep * max(from, to))
    }

    private func ticks(side: CGFloat) -> some View {
        ZStack {
            ForEach(0...12, id: \.self) { i in
                let angle = Angle.degrees(startAngle + sweep * Double(i) / 12)
                let r = side * 0.36
                Text("\(i)")
                    .font(TGFont.mono(side * 0.032, weight: 500))
                    .foregroundStyle(Double(i) * 1000 >= Self.redline ? p.danger : p.tx3)
                    .position(x: side / 2 + cos(angle.radians) * r, y: side / 2 + sin(angle.radians) * r)
            }
        }
    }
}

struct GaugeArc: Shape {
    var start: Double
    var end: Double
    func path(in rect: CGRect) -> Path {
        var p = Path()
        let r = min(rect.width, rect.height) / 2 * 0.9
        p.addArc(center: CGPoint(x: rect.midX, y: rect.midY), radius: r, startAngle: .degrees(start), endAngle: .degrees(end), clockwise: false)
        return p
    }
}

/// Indicator arrows at each end and lights that fill towards the rider's shift light and flash at it.
struct IndicatorRow: View {
    @Environment(\.pal) private var p
    let indicator: Int
    let rpm: Int
    @AppStorage(Prefs.shiftRpm) private var light = ShiftLight.usual
    @Environment(\.accessibilityReduceMotion) private var still
    private static let lights = 15

    var body: some View {
        let over = rpm >= light && !still
        TimelineView(.periodic(from: .now, by: over ? 0.1 : 0.4)) { ctx in
            let dim = over && Int(ctx.date.timeIntervalSinceReferenceDate / 0.1) % 2 == 0
            let on = Int(ctx.date.timeIntervalSinceReferenceDate / 0.4) % 2 == 0
            HStack(spacing: Space.s8) {
                arrow("arrowshape.left.fill", lit: (indicator == Indicator.left || indicator == Indicator.hazard) && on)
                HStack(spacing: 4) {
                    ForEach(0..<Self.lights, id: \.self) { i in
                        let lit = rpm >= light - ShiftLight.fill + i * (ShiftLight.fill / (Self.lights - 1))
                        RoundedRectangle(cornerRadius: 2)
                            .fill(lit ? (i >= 10 ? p.danger : i >= 5 ? p.warn : p.accent) : p.bg3)
                            .frame(height: 8)
                            .opacity(lit && dim ? 0.2 : 1)
                    }
                }
                arrow("arrowshape.right.fill", lit: (indicator == Indicator.right || indicator == Indicator.hazard) && on)
            }
        }
    }

    private func arrow(_ name: String, lit: Bool) -> some View {
        Image(systemName: name).font(.system(size: 20)).foregroundStyle(lit ? p.accent : p.bg4).frame(width: 28)
    }
}

/// The speed alert: the screen's edge flashes red three times when the rider's own speed is reached.
private struct SpeedFlash: View {
    @Environment(AlertCenter.self) private var alerts
    @Environment(\.pal) private var p
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var glow = 0.0

    var body: some View {
        RoundedRectangle(cornerRadius: 56, style: .continuous).strokeBorder(p.danger, lineWidth: 12)
            .opacity(glow)
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .task(id: alerts.tooFast) {
                // Only a fresh one: opening the cockpit later doesn't replay an old one.
                guard let now = alerts.tooFast, Date.now.timeIntervalSince(now.at) < 2 else { glow = 0; return }
                AccessibilityNotification.Announcement("Speed alert, \(now.kmh) km/h").post()
                if still {
                    glow = 1
                    try? await Task.sleep(for: .seconds(1.2))
                    glow = 0
                    return
                }
                for _ in 0..<3 where !Task.isCancelled {
                    withAnimation(.easeOut(duration: 0.16)) { glow = 1 }
                    try? await Task.sleep(for: .milliseconds(160))
                    withAnimation(.easeIn(duration: 0.24)) { glow = 0 }
                    try? await Task.sleep(for: .milliseconds(240))
                }
            }
    }
}

/// Throttle over the last 10 seconds, with braking marked.
struct ThrottleTrace: View {
    @Environment(\.pal) private var p
    let samples: [(t: Date, pct: Int, brake: Bool)]
    let now: Date
    let current: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text("Throttle").labelStyle()
                Text(current.map { "\($0)%" } ?? "–").font(TGFont.mono(12, weight: 600)).foregroundStyle(p.tx1)
                Spacer()
                Text("Last 10 s").labelStyle(p.tx4)
            }
            Canvas { ctx, size in
                guard samples.count > 1 else { return }
                func x(_ d: Date) -> CGFloat { size.width * (1 - CGFloat(now.timeIntervalSince(d) / 10)) }
                func y(_ p: Int) -> CGFloat { size.height * (1 - CGFloat(p) / 100) }
                for s in samples where s.brake {
                    ctx.fill(Path(CGRect(x: x(s.t), y: 0, width: 3, height: size.height)), with: .color(p.danger.opacity(0.25)))
                }
                var line = Path()
                line.move(to: CGPoint(x: x(samples[0].t), y: y(samples[0].pct)))
                for s in samples.dropFirst() { line.addLine(to: CGPoint(x: x(s.t), y: y(s.pct))) }
                var area = line
                area.addLine(to: CGPoint(x: x(samples.last!.t), y: size.height))
                area.addLine(to: CGPoint(x: x(samples[0].t), y: size.height))
                area.closeSubpath()
                ctx.fill(area, with: .color(p.accent.opacity(0.18)))
                ctx.stroke(line, with: .color(p.accent), lineWidth: 2)
            }
            .frame(height: 56)
            .background(p.bg1, in: RoundedRectangle(cornerRadius: 10))
        }
    }
}

/// Leaving the cockpit takes a press and hold, so a bump on the road doesn't do it.
struct HoldToLeave: View {
    @Environment(\.pal) private var p
    var action: () -> Void
    @State private var progress: CGFloat = 0

    var body: some View {
        ZStack(alignment: .leading) {
            Capsule().fill(p.bg2)
            GeometryReader { g in Capsule().fill(p.bg4).frame(width: g.size.width * progress) }
            HStack(spacing: Space.s8) {
                Circle().fill(p.danger).frame(width: 12, height: 12)
                Text("Hold to leave cockpit").font(TGFont.button).foregroundStyle(p.tx1)
            }
            .frame(maxWidth: .infinity)
        }
        .frame(height: 56)
        .overlay(Capsule().stroke(p.hairline))
        .onLongPressGesture(minimumDuration: 0.6, perform: action) { pressing in
            withAnimation(pressing ? .linear(duration: 0.6) : .easeOut(duration: 0.2)) { progress = pressing ? 1 : 0 }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Leave cockpit")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { action() }
    }
}
