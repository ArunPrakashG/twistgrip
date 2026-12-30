import SwiftData
import SwiftUI
import TwistgripRides

/// The hard knocks on a ride's page, oldest first. Nothing at all for a ride without one.
struct CrashSection: View {
    let ride: Ride
    let samples: [RideSample]
    /// Moves the replay to so many seconds into the ride. Nil without a route to show it on.
    let onMap: ((Double) -> Void)?
    @Environment(CrashChecks.self) private var crash
    @Query private var alerts: [AlertEvent]

    init(ride: Ride, samples: [RideSample], onMap: ((Double) -> Void)?) {
        self.ride = ride
        self.samples = samples
        self.onMap = onMap
        let id = ride.persistentModelID, kind = AlertKind.crash.rawValue
        _alerts = Query(filter: #Predicate { $0.kind == kind && $0.ride?.persistentModelID == id }, sort: \AlertEvent.at)
    }

    var body: some View {
        ForEach(alerts.compactMap(crash.of)) { r in
            if r.answer == .cameOff { CrashCard(record: r, atS: atS(r), samples: samples, onMap: onMap) } else { knock(r) }
        }
    }

    private func atS(_ r: CrashRecord) -> Double { r.at.timeIntervalSince(ride.start) }

    /// Not a crash until the rider says so: one quiet row that opens the question.
    private func knock(_ r: CrashRecord) -> some View {
        Button { crash.show(r.id) } label: {
            ListRow(title: r.answer.title, detail: r.summary, systemImage: AlertRule.icon(AlertKind.crash.rawValue)) {
                if r.answer == .asked { Text("Answer").labelStyle(Pal.amber) } else { Image(systemName: "chevron.right").foregroundStyle(Pal.tx3) }
            }
            .card()
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ride-knock")
    }
}

private struct CrashCard: View {
    let record: CrashRecord
    let atS: Double
    let samples: [RideSample]
    let onMap: ((Double) -> Void)?
    @Environment(CrashChecks.self) private var crash
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @State private var confirmRemove = false

    /// The minute drawn, most of it before the knock.
    private static let beforeS = 42.0, afterS = 18.0

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            VStack(alignment: .leading, spacing: Space.s12) {
                SideBySide(alignment: .firstTextBaseline, spacing: Space.s8) {
                    Label { Text("You came off here").font(TGFont.button).foregroundStyle(Pal.tx1) } icon: {
                        Image(systemName: "exclamationmark.triangle").foregroundStyle(Pal.amber)
                    }
                    if !large { Spacer(minLength: 0) }
                    Text(record.time).labelStyle()
                }
                trace
                if !record.note.isEmpty {
                    Text("“\(record.note)”").font(TGFont.body).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("ride-crash-note")
                }
                SideBySide(alignment: .firstTextBaseline, spacing: Space.s8) {
                    figure("Speed", "\(record.speedKmh)", "km/h")
                    figure("Gear", record.gear.map { $0 == 0 ? "N" : "\($0)" } ?? "–", "")
                    figure("Stopped in", String(format: "%.1f", Double(record.stopMs) / 1000), "s")
                }
            }
            .card()
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("ride-crash")
            VStack(spacing: Space.s8) {
                if let onMap {
                    row("See it on the map", nil, "ride-crash-map") { onMap(atS) }
                    RowDivider()
                }
                row(record.note.isEmpty ? "Add a note" : "Edit the note", nil, "ride-crash-edit") { crash.show(record.id) }
                RowDivider()
                row("It was a false alarm", "Changes the answer", "ride-crash-false") { crash.answer(record.id, .falseAlarm) }
            }
            .card()
            Button("Remove from this ride") { confirmRemove = true }
                .buttonStyle(SecondaryButtonStyle(color: Pal.red)).accessibilityIdentifier("ride-crash-remove")
                .confirmationDialog("Remove this from the ride?", isPresented: $confirmRemove, titleVisibility: .visible) {
                    Button("Remove", role: .destructive) { crash.remove(record.id) }
                } message: {
                    Text("The record and its note go for good. The ride stays.")
                }
            CareNote("Speed and gear are the bike's own, from just before the knock.")
        }
    }

    private func row(_ title: String, _ detail: String?, _ id: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            ListRow(title: title, detail: detail) { Image(systemName: "chevron.right").foregroundStyle(Pal.tx3) }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    private func figure(_ label: String, _ value: String, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Reading(value: value, unit: unit, font: TGFont.numM)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// The bike's speed through that minute, with a line at the knock. Nothing when the ride has no readings there.
    @ViewBuilder private var trace: some View {
        let from = atS - Self.beforeS, points = samples.filter { $0.t >= from && $0.t <= atS + Self.afterS }
        if points.count > 1 {
            let top = Double(max((points.map(\.speedKmh).max() ?? 0) + 10, 30))
            VStack(spacing: Space.s4) {
                Canvas { c, size in
                    func x(_ t: Double) -> Double { size.width * (t - from) / (Self.beforeS + Self.afterS) }
                    func y(_ v: Int) -> Double { 4 + (size.height - 8) * (1 - Double(v) / top) }
                    var knock = Path(), line = Path()
                    knock.move(to: CGPoint(x: x(atS), y: 0))
                    knock.addLine(to: CGPoint(x: x(atS), y: size.height))
                    line.addLines(points.map { CGPoint(x: x($0.t), y: y($0.speedKmh)) })
                    c.stroke(knock, with: .color(Pal.amber), style: StrokeStyle(lineWidth: 1.5, dash: [3, 4]))
                    c.stroke(line, with: .color(Pal.volt), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                }
                .frame(height: 92)
                .accessibilityLabel("Speed in the minute around the knock")
                .accessibilityIdentifier("ride-crash-trace")
                SideBySide(alignment: .firstTextBaseline, spacing: Space.s8) {
                    Text("Speed, last 60\u{00A0}s").labelStyle()
                    if !large { Spacer(minLength: 0) }
                    Text("\(record.speed), then 0").labelStyle()
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}
