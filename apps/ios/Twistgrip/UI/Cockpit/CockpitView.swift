import SwiftUI
import TwistgripProtocol

/// The live cockpit: rev gauge, speed and gear in the middle, the throttle trace and the ride's numbers below.
struct CockpitView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @AppStorage(Prefs.cockpitTheme) private var theme = CockpitTheme.night
    private var p: Palette { theme.palette }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 20)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let t = bike.telemetry
            GeometryReader { geo in
                VStack(spacing: Space.s12) {
                    topBar(ctx.date, live: live)
                    IndicatorRow(indicator: live ? t[Field.indicator] : Indicator.off, rpm: live ? t[Field.rpm] : 0)
                    RevGauge(rpm: live ? max(0, t[Field.rpm]) : 0, speed: live ? t.value(Field.speedKmh) : nil,
                             gear: live ? t.gear : nil, mode: live ? modeName(t) : nil, stale: !live)
                        // Everything else takes about 450 pt; the gauge gets the rest, so the cockpit fits a 667 pt phone too.
                        .frame(height: min(geo.size.width - Space.s32, max(180, geo.size.height - 450)))
                    ThrottleTrace(samples: bike.throttleTrace, now: ctx.date, current: live ? t.value(Field.throttlePct) : nil)
                    tiles(t, live: live)
                    Spacer(minLength: 0)
                    HoldToLeave { dismiss() }
                }
                .padding(.horizontal, Space.s16)
                .padding(.bottom, Space.s8)
            }
        }
        .background(p.bg0.ignoresSafeArea())
        .environment(\.pal, p)
        .preferredColorScheme(theme == .sunlight ? .light : .dark)
        .animation(.easeInOut(duration: 0.3), value: theme)
        .onAppear { UIApplication.shared.isIdleTimerDisabled = keepScreenOn }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
        .statusBarHidden()
    }

    private func modeName(_ t: Telemetry) -> String? {
        t.value(Field.rideMode).map { "Mode \($0)" }
    }

    private func topBar(_ now: Date, live: Bool) -> some View {
        HStack(spacing: Space.s12) {
            HStack(spacing: Space.s8) {
                StatusDot(color: live ? p.accent : p.tx4)
                Text(sourceText).font(TGFont.label).tracking(1).foregroundStyle(p.tx2)
                if let r = recorder.current {
                    Text(Fmt.clock(now.timeIntervalSince(r.start))).font(TGFont.mono(14, weight: 600)).foregroundStyle(p.tx1)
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
            Button { theme = theme == .sunlight ? .night : .sunlight } label: {
                Image(systemName: theme == .sunlight ? "sun.max.fill" : "sun.max")
                    .frame(width: 44, height: 44).background(p.bg2, in: Circle())
            }
            .foregroundStyle(theme == .sunlight ? p.accent : p.tx2)
            .accessibilityLabel("Sunlight colours")
            .accessibilityValue(theme == .sunlight ? "On" : "Off")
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

/// Indicator arrows at each end and shift lights that build towards the redline.
struct IndicatorRow: View {
    @Environment(\.pal) private var p
    let indicator: Int
    let rpm: Int

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.4)) { ctx in
            let on = Int(ctx.date.timeIntervalSinceReferenceDate / 0.4) % 2 == 0
            HStack(spacing: Space.s8) {
                arrow("arrowshape.left.fill", lit: (indicator == Indicator.left || indicator == Indicator.hazard) && on)
                HStack(spacing: 4) {
                    ForEach(0..<12, id: \.self) { i in
                        let threshold = 6_000 + i * 400
                        RoundedRectangle(cornerRadius: 2)
                            .fill(rpm >= threshold ? (i >= 9 ? p.danger : i >= 6 ? p.warn : p.accent) : p.bg3)
                            .frame(height: 8)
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
