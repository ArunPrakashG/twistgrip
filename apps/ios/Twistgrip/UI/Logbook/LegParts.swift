import SwiftUI
import TwistgripRides

/// A joined ride's legs as bars in time order, with a dotted gap for each stop. A long stop is drawn no wider than a short
/// leg would need, so a lunch break doesn't squeeze the riding into a sliver.
struct LegStrip: View {
    let legs: [RideLeg]
    /// The stops with a fill-up, which get a drop in the gap.
    var fuel: Set<Int> = []

    var body: some View {
        Canvas { ctx, size in
            let stops = RideLegs.stops(legs)
            let riding = max(1, legs.reduce(0) { $0 + $1.seconds })
            let drop = ctx.resolve(Image(systemName: "drop.fill").renderingMode(.template))
            let gaps = stops.indices.map { i in
                fuel.contains(i) ? 20 : min(max(stops[i].seconds / riding * size.width, 8), 24)
            }
            let room = max(size.width - gaps.reduce(0, +), Double(legs.count) * 4)
            let wide = legs.map { max($0.seconds / riding * room, 4) }
            let scale = room / wide.reduce(0, +), y = size.height / 2, thick = 6.0
            var x = 0.0
            for i in legs.indices {
                let w = wide[i] * scale
                ctx.fill(Path(roundedRect: CGRect(x: x, y: y - thick / 2, width: w, height: thick), cornerRadius: min(thick, w) / 2), with: .color(Pal.volt))
                x += w
                guard i < gaps.count else { break }
                if fuel.contains(i) {
                    var c = ctx
                    c.addFilter(.colorMultiply(Pal.coolant))
                    c.draw(drop, in: CGRect(x: x + gaps[i] / 2 - 4, y: y - 5.5, width: 8, height: 11))
                } else {
                    let n = max(1, Int((gaps[i] - 8) / 4))
                    let from = x + (gaps[i] - Double(n - 1) * 4) / 2
                    for k in 0..<n { ctx.fill(Path(ellipseIn: CGRect(x: from + Double(k) * 4 - 1, y: y - 1, width: 2, height: 2)), with: .color(Pal.tx3)) }
                }
                x += gaps[i]
            }
        }
        .frame(height: 12)
        .accessibilityHidden(true)
    }

    /// "3 legs · 39 min stopped".
    static func words(_ legs: [RideLeg]) -> String {
        "\(legs.count) legs · \(Fmt.brief(RideLegs.stops(legs).reduce(0) { $0 + $1.seconds })) stopped"
    }
}

/// The ride page's legs: a strip for the whole ride, then each leg with the stop after it, where the ride can be split.
struct LegsSection: View {
    let start: Date
    let legs: [RideLeg]
    /// The fill-up made at a stop, by the stop.
    let fuel: [Int: FillUp]
    let onLeg: (RideLeg) -> Void
    let onFill: (FillUp) -> Void
    /// Nil while the ride can't be changed.
    let onSplit: ((RideStop) -> Void)?
    @State private var splitting: RideStop?
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    var body: some View {
        let stops = RideLegs.stops(legs)
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("Legs").labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) {
                LegStrip(legs: legs, fuel: Set(fuel.keys))
                Text(LegStrip.words(legs)).font(TGFont.caption).foregroundStyle(Pal.tx3).accessibilityIdentifier("legs-summary")
            }
            .card(padding: Space.s16)
            VStack(spacing: 0) {
                ForEach(legs.indices, id: \.self) { i in
                    LegRow(n: i + 1, leg: legs[i], start: start) { onLeg(legs[i]) }
                    if i < stops.count { stopRow(i, stops[i]) }
                }
            }
        }
        .confirmationDialog("Split the ride here?", isPresented: Binding(get: { splitting != nil }, set: { if !$0 { splitting = nil } }), titleVisibility: .visible,
                            presenting: splitting) { stop in
            Button("Split into two rides") { onSplit?(stop) }
        } message: { _ in
            Text("The legs after this stop become a ride of their own. This can't be undone.")
        }
    }

    private func stopRow(_ i: Int, _ stop: RideStop) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SideBySide(alignment: .center) {
                Label {
                    Text(fuel[i] == nil ? "Stopped \(Fmt.brief(stop.seconds))" : "Fuel stop, \(Fmt.brief(stop.seconds))").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                } icon: {
                    Image(systemName: fuel[i] == nil ? "pause.fill" : "drop.fill").font(.system(size: 12)).foregroundStyle(fuel[i] == nil ? Pal.tx3 : Pal.coolant)
                }
                Spacer(minLength: 0)
                if onSplit != nil {
                    Button("Split here") { splitting = stop }
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx1).underline()
                        .frame(minHeight: 44)
                        .accessibilityLabel("Split the ride after leg \(i + 1)")
                        .accessibilityIdentifier("split-\(i + 1)")
                }
            }
            .frame(minHeight: 44)
            .padding(.top, large ? Space.s12 : 0)
            if let f = fuel[i] {
                Button { onFill(f) } label: { FillRow(fill: f) }
                    .buttonStyle(.plain)
                    .accessibilityHint("Opens this fill-up")
                    .accessibilityIdentifier("fuel-stop-\(i + 1)")
                    .padding(.bottom, Space.s8)
            }
        }
        .padding(.leading, Space.s16)
    }
}

private struct LegRow: View {
    let n: Int
    let leg: RideLeg
    let start: Date
    let play: () -> Void

    var body: some View {
        let from = clock(leg.fromS), to = clock(leg.toS)
        Button(action: play) {
            HStack(spacing: Space.s12) {
                Text("\(n)").font(TGFont.mono(12, weight: 700)).foregroundStyle(Pal.inkOnFill)
                    .frame(minWidth: 24, minHeight: 24).padding(2).background(Pal.volt, in: Circle())
                SideBySide(alignment: .center) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("\(from) to \(to)").font(TGFont.button).foregroundStyle(Pal.tx1)
                        Text("\(Fmt.duration(leg.seconds)) · top \(leg.topKmh) km/h").font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    Spacer(minLength: 0)
                    Reading(value: Fmt.km(leg.km), unit: "km", font: TGFont.numS)
                }
            }
            .card(padding: Space.s16)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel("Leg \(n), \(from) to \(to), \(Fmt.km(leg.km)) km")
        .accessibilityHint("Replays this leg")
        .accessibilityIdentifier("leg-\(n)")
    }

    private func clock(_ s: Double) -> String { start.addingTimeInterval(s).formatted(date: .omitted, time: .shortened) }
}
