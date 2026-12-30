import SwiftUI
import TwistgripProtocol
import TwistgripRides
import UIKit

/// The way to the launch timer from the Garage, with the active bike's best.
struct LaunchLink: View {
    @Environment(BikeModel.self) private var bike

    var body: some View {
        NavigationLink { LaunchView() } label: {
            ListRow(title: "Launch timer", detail: detail, systemImage: "stopwatch") {
                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
            }
            .card()
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("garage-launch")
    }

    private var detail: String {
        for t in LaunchTarget.allCases {
            if let b = bike.launch.best(t) { return "Best \(t.label)\u{00A0}km/h in \(LaunchTimer.seconds(b.ms))\u{00A0}s" }
        }
        return "0–60, 0–100 and 60–100\u{00A0}km/h"
    }
}

/// Times a launch from the bike's own speed: arm it, stop, and go. The bike's own readings start and stop the clock.
struct LaunchView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.scenePhase) private var phase

    var body: some View {
        let store = bike.launch, timer = store.timer, best = store.best(timer.target)
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Launch timer")
                Picker("What to time", selection: Binding(get: { timer.target }, set: { store.pick($0) })) {
                    ForEach(LaunchTarget.allCases, id: \.self) { Text($0.label).tag($0) }
                }
                .pickerStyle(.segmented)
                .disabled(timer.busy)
                .accessibilityIdentifier("launch-target")
                VStack(spacing: Space.s8) {
                    SideBySide(alignment: .firstTextBaseline) {
                        Text("\(timer.target.label)\u{00A0}km/h").labelStyle()
                        Spacer(minLength: 0)
                        if let best { Text("Best \(LaunchTimer.seconds(best.ms))\u{00A0}s").labelStyle().accessibilityIdentifier("launch-best") }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    LaunchClock(timer: timer)
                    LaunchStatus(timer: timer)
                }
                LaunchSpeed(target: timer.target)
                if timer.busy {
                    Button("Cancel run") { store.cancel() }.buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("launch-cancel")
                } else {
                    Button(timer.state == .idle ? "Arm the timer" : "Arm again") { store.arm(timer.target) }
                        .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("launch-arm")
                }
                LaunchChart(trace: timer.trace, best: best?.trace ?? [], target: timer.target)
                splits(timer)
                VStack(alignment: .leading, spacing: Space.s8) {
                    if case .done(let r) = timer.state, let c = r.clusterMs {
                        note("The bike's own 0–60 timer says \(LaunchTimer.seconds(c))\u{00A0}s.")
                    }
                    if bike.source == .none { note("Connect the bike or start the demo bike. The timer runs on the bike's own speed.") }
                    note("Closed roads or a track only. Braking cancels the run.")
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        // Once the screen locks, iOS holds the app and the run is lost.
        .onAppear { UIApplication.shared.isIdleTimerDisabled = timer.busy }
        .onChange(of: timer.busy) { _, on in UIApplication.shared.isIdleTimerDisabled = on }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
        // The timer hears of a silence only from the next frame, which may not come.
        .task(id: timer.busy) {
            while timer.busy, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                if !Task.isCancelled, !bike.isLive() { store.lost() }
            }
        }
    }

    private func splits(_ timer: LaunchTimer) -> some View {
        TileGrid(columns: 3) {
            ForEach(timer.target.marks, id: \.self) { mark in
                let ms = finished(timer, mark) ?? LaunchTimer.reached(mark, in: timer.trace)
                MetricTile(label: "\(timer.target.from)–\(mark)", value: ms.map(LaunchTimer.seconds), unit: "s")
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("launch-split-\(mark)")
            }
        }
    }

    /// The whole run is the time shown above, not one read off the trace again.
    private func finished(_ timer: LaunchTimer, _ mark: Int) -> Int? {
        guard mark == timer.target.to, case .done(let r) = timer.state else { return nil }
        return r.ms
    }

    private func note(_ s: String) -> some View {
        Text(s).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
    }
}

/// The time in large figures, counting while a run is on.
private struct LaunchClock: View {
    let timer: LaunchTimer

    var body: some View {
        switch timer.state {
        case .running(let start):
            TimelineView(.animation) { ctx in
                let ms = Int64(ctx.date.timeIntervalSince1970 * 1000) - start
                figure(Int(min(max(ms, 0), LaunchTimer.maxRunMs)), Pal.tx1, "Timer")
            }
        case .done(let r): figure(r.ms, Pal.volt, "Run took")
        default: figure(0, Pal.tx3, "Timer")
        }
    }

    private func figure(_ ms: Int, _ color: Color, _ said: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
            Text(LaunchTimer.seconds(ms)).font(TGFont.numXL).monospacedDigit().foregroundStyle(color)
            Text("s").font(TGFont.numM).foregroundStyle(Pal.tx3)
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(said) \(LaunchTimer.seconds(ms)) seconds")
        .accessibilityIdentifier("launch-time")
    }
}

private struct LaunchStatus: View {
    let timer: LaunchTimer

    var body: some View {
        HStack(spacing: Space.s8) {
            Circle().fill(color).frame(width: 6, height: 6)
            Text(text).labelStyle(color).multilineTextAlignment(.leading).accessibilityIdentifier("launch-status")
        }
        .padding(.horizontal, Space.s12).padding(.vertical, Space.s8)
        .background(Pal.bg1, in: Capsule())
    }

    private var text: String {
        let from = timer.target.from
        switch timer.state {
        case .idle: return "Ready · stop, then arm"
        case .armed: return from == 0 ? "Armed · come to a stop" : "Armed · drop under \(from)\u{00A0}km/h"
        case .ready: return from == 0 ? "Ready · go when you are" : "Rolling · timer starts at \(from)"
        case .running: return "Timing"
        case .done(let r):
            if r.demo { return "Demo run · not saved" }
            return r.newBest ? "New best" : "+\(LaunchTimer.seconds(r.ms - (r.bestMs ?? r.ms)))\u{00A0}s off your best"
        case .cancelled(.braked): return "Braking cancelled the run"
        case .cancelled(.slowed): return "Speed dropped, so the run was cancelled"
        case .cancelled(.tooLong): return "Took longer than 30\u{00A0}s"
        case .cancelled(.quiet): return "The bike went quiet, so the run was cancelled"
        }
    }

    private var color: Color {
        switch timer.state {
        case .idle, .armed: return Pal.tx3
        case .ready, .running, .done: return Pal.volt
        case .cancelled: return Pal.amber
        }
    }
}

/// The speed now, and how far along the run it is. By itself, because it changes ten times a second.
private struct LaunchSpeed: View {
    @Environment(BikeModel.self) private var bike
    let target: LaunchTarget

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let kmh = live ? bike.telemetry.value(Field.speedKmh) : nil
            let share = kmh.map { min(max(Double($0 - target.from) / Double(target.to - target.from), 0), 1) } ?? 0
            VStack(alignment: .leading, spacing: Space.s8) {
                HStack(alignment: .firstTextBaseline) {
                    Reading(value: kmh.map(String.init), unit: "km/h")
                    Spacer(minLength: Space.s8)
                    if bike.scooter == nil {
                        Text("Gear \(live ? bike.telemetry.gear.map { $0 == 0 ? "N" : String($0) } ?? "–" : "–")").labelStyle()
                    }
                }
                Capsule().fill(Pal.bg3).frame(height: 6)
                    .overlay(alignment: .leading) {
                        GeometryReader { g in Capsule().fill(Pal.volt).frame(width: g.size.width * share) }
                    }
                HStack {
                    Text("\(target.from)")
                    Spacer()
                    Text("\(target.to)")
                }
                .labelStyle()
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(kmh.map { "Speed \($0) kilometres an hour" } ?? "No speed yet")
            .accessibilityIdentifier("launch-speed")
        }
    }
}

/// This run against the best one, on a grid of seconds.
private struct LaunchChart: View {
    @Environment(\.dynamicTypeSize) private var type
    let trace: [LaunchPoint]
    let best: [LaunchPoint]
    let target: LaunchTarget

    var body: some View {
        let longest = max(trace.last?.ms ?? 0, best.last?.ms ?? 0, 5_000)
        let seconds = (longest + 999) / 1000
        VStack(alignment: .leading, spacing: Space.s12) {
            SideBySide(alignment: .firstTextBaseline, spacing: Space.s12) {
                Text("Speed vs time").labelStyle()
                Spacer(minLength: 0)
                key("This run", Pal.volt, [])
                key("Best", Pal.tx2, [3, 3])
            }
            Canvas { ctx, size in
                let foot = TGFont.font(TGFont.label, at: min(type, .xxxLarge))
                let plot = CGSize(width: size.width, height: size.height - 24)
                func at(_ p: LaunchPoint) -> CGPoint {
                    let share = Double(p.kmh - target.from) / Double(target.to + 5 - target.from)
                    return CGPoint(x: plot.width * Double(p.ms) / Double(seconds * 1000), y: plot.height * (1 - min(max(share, 0), 1)))
                }
                for k in 0...3 {
                    let y = plot.height * Double(k) / 3
                    ctx.line(CGPoint(x: 0, y: y), CGPoint(x: plot.width, y: y), Pal.hairline)
                }
                // Every second has its line, and as many have their number as there is room for.
                let step = seconds > 20 ? 5 : seconds > 8 ? 2 : 1
                for s in 0...seconds {
                    let x = plot.width * Double(s) / Double(seconds)
                    if s > 0, s < seconds { ctx.line(CGPoint(x: x, y: 0), CGPoint(x: x, y: plot.height), Pal.hairline) }
                    if s % step == 0 { ctx.write("\(s) s", foot, Pal.tx3, x: x, y: plot.height + 8, align: s == 0 ? 0 : s == seconds ? 1 : 0.5, in: size) }
                }
                func curve(_ pts: [LaunchPoint], _ color: Color, _ style: StrokeStyle) {
                    guard pts.count > 1 else { return }
                    ctx.stroke(Path { $0.addLines(pts.map(at)) }, with: .color(color), style: style)
                }
                curve(best, Pal.tx2, StrokeStyle(lineWidth: 1.5, dash: [3, 3]))
                curve(trace, Pal.volt, StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            }
            .frame(height: 154)
            .accessibilityLabel("Speed against time for this run")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
    }

    private func key(_ s: String, _ color: Color, _ dash: [CGFloat]) -> some View {
        HStack(spacing: Space.s4) {
            Path { $0.move(to: CGPoint(x: 0, y: 1)); $0.addLine(to: CGPoint(x: 14, y: 1)) }
                .stroke(color, style: StrokeStyle(lineWidth: 2, dash: dash)).frame(width: 14, height: 2)
            Text(s).labelStyle()
        }
    }
}
