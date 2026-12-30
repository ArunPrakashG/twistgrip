import SwiftUI
import TwistgripRides

/// The pages behind Insights' tiles.
enum InsightPage: String, Hashable, Identifiable {
    case economy, braking, shifting, engine, climb, roads, breaks, hours, efficiency
    var id: String { rawValue }

    var title: String {
        switch self {
        case .economy: "Economy"
        case .braking: "Braking"
        case .shifting: "Shifting"
        case .engine: "Engine"
        case .climb: "Climbed"
        case .roads: "New roads"
        case .breaks: "Breaks"
        case .hours: "Hours"
        case .efficiency: "Efficiency"
        }
    }
}

struct InsightPageView: View {
    let page: InsightPage
    let model: InsightsModel

    var body: some View {
        InsightScaffold(title: page.title, model: model, monthly: page != .efficiency) {
            if page == .efficiency, let bikes = model.efficiency {
                EfficiencyPage(bikes: bikes)
            } else if page != .efficiency, let d = model.data {
                if d.rides == 0 { Waits(label: page.title, why: "No rides in \(InsightText.month(model.month)).") } else {
                    switch page {
                    case .economy: EconomyPage(model: model, d: d)
                    case .braking: BrakingPage(model: model, d: d)
                    case .shifting: ShiftingPage(model: model, d: d)
                    case .engine: EnginePage(model: model)
                    case .climb: ClimbPage(model: model)
                    case .roads: RoadsPage(model: model)
                    case .breaks: BreaksPage(model: model, d: d)
                    case .hours: HoursPage(model: model, d: d)
                    case .efficiency: EmptyView()
                    }
                }
                Color.clear.frame(height: 1).id("end").accessibilityHidden(true)
            } else {
                RoundedRectangle(cornerRadius: Space.card).fill(Pal.bg1).frame(height: 320).accessibilityLabel("Working it out")
            }
        }
    }
}

/// A figure this month hasn't got, and what it waits for. `why` is nil while it is still being worked out.
private struct Waits: View {
    let label: String
    let why: String?
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Stat(label: label, value: why == nil ? "" : nil)
            if let why { Text(why).font(TGFont.bodyS).foregroundStyle(Pal.tx2) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

private extension View {
    /// A caption centred under a chart.
    func under(_ text: String) -> some View {
        VStack(spacing: 6) { self; InsightText.small(text).multilineTextAlignment(.center).frame(maxWidth: .infinity) }
    }
}

// MARK: Economy

/// Economy by ride, by speed and by month, and where the fuel went.
private struct EconomyPage: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @Environment(FuelStore.self) private var fuels
    let model: InsightsModel
    let d: Insights
    @State private var pick: Date?

    var body: some View {
        if let v = model.economy.kmPerLitre {
            VStack(alignment: .leading, spacing: 10) {
                Stat(label: "Km per litre by ride", value: Fmt.km(v), unit: "km/L", size: 56, said: "\(Fmt.km(v)) kilometres per litre")
                byRide(model.economy.each)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card()
        } else { Waits(label: "Economy", why: "After a longer ride") }
        if d.sweet != nil || d.level { speed(d.sweet) }
        if let t = model.trend(.economy) { TrendCard(trend: t, delta: Delta(t, goodUp: true) { Fmt.km($0) }, month: model.month) { Fmt.km($0) } }
        if let f = model.figures?.fuel.value { fuel(f) }
    }

    /// Every ride as a dot, and a row that steps through them.
    @ViewBuilder private func byRide(_ rides: [MonthEconomy.Each]) -> some View {
        if let best = rides.max(by: { $0.kmPerLitre < $1.kmPerLitre }) {
            let at = rides.firstIndex { $0.id == pick } ?? rides.firstIndex { $0.id == best.id } ?? 0, one = rides[at]
            RideScatter(rides: rides, picked: one.id)
            HStack(spacing: Space.s12) {
                step("chevron.left", "Earlier ride") { pick = rides[(at - 1 + rides.count) % rides.count].id }
                VStack(alignment: .leading, spacing: 2) {
                    Text(Ride.title(one.start)).font(TGFont.archivo(15, weight: 600)).foregroundStyle(Pal.tx1).fixedSize(horizontal: false, vertical: true)
                    InsightText.small("\(InsightText.day(one.start)) · \(Int(one.km.rounded())) km")
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Figures(value: Fmt.km(one.kmPerLitre), size: 26, color: Pal.volt).fixedSize().accessibilityLabel("\(Fmt.km(one.kmPerLitre)) kilometres per litre")
                step("chevron.right", "Later ride") { pick = rides[(at + 1) % rides.count].id }
            }
        }
    }

    private func step(_ image: String, _ label: String, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Image(systemName: image).font(.system(size: 14, weight: .semibold)).foregroundStyle(Pal.tx1).frame(width: 44, height: 44).background(Pal.bg2, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }

    private func speed(_ sweet: EconBand?) -> some View {
        let bands = d.econBands, tall = spread(bands.map(\.kmPerLitre)).map { Optional($0 * 0.8) }
        let feet = bands.indices.map { Foot(at: (Double($0) + 0.5) / Double(bands.count), text: "\(bands[$0].fromKmh)") }
        return VStack(alignment: .leading, spacing: Space.s16) {
            if let sweet {
                Pair2 { Stat(label: "Cheapest speed", value: "\(sweet.fromKmh)–\(sweet.fromKmh + 10)", unit: "km/h") } second: { end in
                    Stat(label: "Costs", value: "₹\(String(format: "%.2f", fuels.now.perLitre / sweet.kmPerLitre))", unit: "/km", end: end)
                }
            } else {
                VStack(alignment: .leading, spacing: 4) {
                    Stat(label: "Cheapest speed", value: "–", said: InsightText.level)
                    InsightText.small(InsightText.level)
                }
            }
            // The figure stands on its bar, so the tallest leaves room for it.
            BarChart(heights: tall, height: 112, feet: feet, over: bands.map { Fmt.km($0.kmPerLitre) }, overColor: { bands[$0].fromKmh == sweet?.fromKmh ? Pal.volt : Pal.tx2 }) {
                bands[$0].fromKmh == sweet?.fromKmh ? Pal.volt : Pal.bg4
            }
            .under("Km/L at each speed")
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Economy by speed: " + bands.map { "\($0.fromKmh), \(Fmt.km($0.kmPerLitre))" }.joined(separator: "; "))
        }
        .card()
    }

    private func fuel(_ f: InsightFigures<Date>.FuelSplit) -> some View {
        let most = max(f.open.litres, f.town.litres, 0.01)
        return VStack(alignment: .leading, spacing: 0) {
            HStack { Text("Where the fuel went").labelStyle(); Spacer(); InsightText.small("Estimate") }.padding(.bottom, 8)
            litres("Open road", f.open.litres, most)
            litres("Town", f.town.litres, most)
            if f.short != nil || f.highRevFuelPct > 0 || f.standingPct > 0 { CardLine() }
            if let s = f.short { part("Short trips", "against \(Fmt.km(s.restKmPerLitre)) km/L", Fmt.km(s.kmPerLitre)) }
            if f.highRevFuelPct > 0, f.highRevTimePct > 0 { part("High revs", "of the fuel in \(f.highRevTimePct)% of the time", "\(f.highRevFuelPct)%") }
            if f.standingPct > 0 { part("Standing still", "of the fuel", "\(f.standingPct)%") }
        }
        .card()
    }

    private func litres(_ name: String, _ v: Double, _ most: Double) -> some View {
        HStack(spacing: Space.s12) {
            Text(name).font(TGFont.bodyS).foregroundStyle(Pal.tx1).frame(width: large ? nil : 80, alignment: .leading)
            if large { Spacer(minLength: 0) }
            Meter(share: v / most).frame(width: large ? 64 : nil)
            Figures(value: Fmt.km(v), unit: "L", size: 18).frame(minWidth: 48, alignment: .trailing)
        }
        .frame(minHeight: 36)
        .accessibilityElement(children: .combine)
    }

    private func part(_ name: String, _ sub: String, _ value: String) -> some View {
        HStack(spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 0) { Text(name).font(TGFont.bodyS).foregroundStyle(Pal.tx1); InsightText.small(sub) }
            Spacer(minLength: 0)
            Figures(value: value, size: 20).fixedSize()
        }
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
    }
}

// MARK: Braking

/// What slows the bike down, and how far it takes to stop.
private struct BrakingPage: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let model: InsightsModel
    let d: Insights

    private var geared: Bool { d.enginePct != nil }
    private struct Band: Identifiable { let from: Int; let to: Int?; let stop: Stop; var id: Int { from } }

    private var bands: [Band] {
        [(30, 50), (50, 70), (70, nil)].compactMap { from, to in
            let s = d.stops.filter { $0.fromKmh >= from && $0.fromKmh < to ?? .max }.sorted { $0.distanceM < $1.distanceM }
            return s.isEmpty ? nil : Band(from: from, to: to, stop: s[s.count / 2])
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let engine = d.enginePct, let brakes = d.brakePct {
                Text("What slows you down").labelStyle().padding(.bottom, Space.s12)
                slowing([("Engine", engine, Pal.volt, Pal.inkOnFill), ("Brakes", brakes, Pal.coolant, Pal.bg0), ("Wind, hills", max(0, 100 - engine - brakes), Pal.bg4, Pal.tx1)])
                CardLine(gap: 16)
            }
            Facts(facts: [
                Fact(label: "Presses", value: d.presses.formatted(), sub: d.pressesPer10Km.map { "\(Fmt.km($0)) per 10 km" }),
                Fact(label: "Roll-off", value: d.rollOffS.map { Fmt.km($0) }, unit: "s", sub: "before braking"),
                Fact(label: "Hard stops", value: "\(d.hardStops.count)", sub: d.hardStops.map(\.peakG).max().map { "hardest \(String(format: "%.2f", $0))\u{00A0}g" } ?? "none this month"),
            ])
        }
        .card()
        if let t = model.trend(.engineBraking) {
            TrendCard(trend: t, delta: Delta(t, goodUp: true, unit: "points") { "\(Int($0.rounded()))" }, month: model.month) { "\(Int($0.rounded()))%" }
        }
        if !bands.isEmpty { stops }
        if let grip = d.rider?.grip {
            HStack(spacing: Space.s12) {
                Stat(label: "Grip used in emergencies", value: "\(grip)", unit: "%", said: "\(grip) percent")
                Spacer(minLength: 0)
                HalfDial(pct: grip).frame(width: 120, height: 66)
            }
            .card()
        }
    }

    private var stops: some View {
        let bands = bands, most = bands.map { max($0.stop.distanceM, $0.stop.idealM) }.max() ?? 1
        return VStack(alignment: .leading, spacing: Space.s12) {
            Text("Stopping distance").labelStyle()
            ForEach(bands) { b in
                let name = b.to.map { "\(b.from)–\($0)" } ?? "\(b.from) and over"
                VStack(spacing: 2) {
                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text(name).font(TGFont.bodyS).foregroundStyle(Pal.tx1)
                        InsightText.small("km/h")
                        Spacer(minLength: 4)
                        Figures(value: "\(Int(b.stop.distanceM.rounded()))", unit: "m", size: 18)
                    }
                    StopBar(hardM: b.stop.idealM, youM: b.stop.distanceM, mostM: most)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(InsightText.stop(name, b.stop.distanceM, b.stop.idealM))
            }
            ChartKeys(keys: [("A hard stop", Pal.tx2), ("You, usually", Pal.volt)])
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    /// Three blocks as wide as their share. One too narrow for its words is named underneath.
    private func slowing(_ parts: [(name: String, pct: Int, tone: Color, on: Color)]) -> some View {
        let shown = parts.filter { $0.pct > 0 }, room = large ? 34 : 24, rest = shown.filter { $0.pct < room }
        return VStack(alignment: .leading, spacing: 10) {
            GeometryReader { g in
                let total = CGFloat(max(1, shown.reduce(0) { $0 + max(3, $1.pct) })), wide = g.size.width - 3 * CGFloat(shown.count - 1)
                HStack(spacing: 3) {
                    ForEach(shown, id: \.name) { p in
                        VStack(alignment: .leading, spacing: 0) {
                            Spacer(minLength: 0)
                            if p.pct >= room {
                                Figures(value: "\(p.pct)%", size: 28, color: p.on)
                                InsightText.small(p.name, p.on).lineLimit(1).minimumScaleFactor(0.7)
                            }
                        }
                        .padding(p.pct >= room ? 10 : 0)
                        .frame(width: wide * CGFloat(max(3, p.pct)) / total, height: 88, alignment: .leading)
                        .background(p.tone, in: RoundedRectangle(cornerRadius: 10))
                    }
                }
            }
            .frame(height: 88)
            if !rest.isEmpty { ChartKeys(keys: rest.map { ("\($0.name) \($0.pct)%", $0.tone) }) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(parts.map { "\($0.name) \($0.pct)%" }.joined(separator: ", "))
    }
}

// MARK: Shifting

/// Where the rider changes up against the shift light, each gear's line, and where the revs go.
private struct ShiftingPage: View {
    @Environment(BikeModel.self) private var bike
    let model: InsightsModel
    let d: Insights
    @State private var gear: Int?
    @AppStorage(Prefs.shiftRpm) private var light = ShiftLight.usual
    @State private var editing = LaunchArgs.has("-openShiftLight")

    private static let tones = [Pal.tx4, Pal.coolant, Pal.volt, Pal.amber, Pal.red]

    var body: some View {
        if let rpm = d.upshiftRpm {
            VStack(alignment: .leading, spacing: 14) {
                if d.shiftPoints.isEmpty {
                    Stat(label: "Typical upshift", value: rpm.formatted(), unit: "rpm")
                } else {
                    Pair2 { Stat(label: "Typical upshift", value: rpm.formatted(), unit: "rpm") } second: { end in
                        Stat(label: "Before the light", value: "\(d.shiftPoints.filter { $0.rpm < light }.count * 100 / d.shiftPoints.count)", unit: "%", end: end)
                    }
                }
                ShiftChart(shifts: d.shiftPoints, ratios: d.ratios, light: light)
                InsightText.small("From \(d.upshiftCount.formatted()) \(d.upshiftCount == 1 ? "upshift" : "upshifts")")
                lightRow
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card()
        } else { Waits(label: "Typical upshift", why: "No gear changes recorded yet") }
        if let t = model.trend(.shiftUp) { TrendCard(trend: t, delta: Delta(t, goodUp: nil, unit: "rpm") { ShiftText.rpm($0) }, month: model.month) { ShiftText.rpm($0) } }
        if let top = d.ratios.keys.max() { gears(top) }
        if let pct = d.clutchlessPct { clutchless(pct) }
        if !d.revBands.isEmpty { revs }
    }

    private var lightRow: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Button { withAnimation(.snappy) { editing.toggle() } } label: {
                HStack(spacing: 10) {
                    Circle().fill(Pal.amber).frame(width: 8, height: 8)
                    Text("Shift light at \(light.formatted())\u{00A0}rpm").font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx1)
                        .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                    Text(editing ? "Done" : "Change").font(TGFont.archivo(13)).foregroundStyle(Pal.tx2)
                }
                .padding(.horizontal, 14).padding(.vertical, 8).frame(minHeight: 48)
                .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 14))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("shift-light")
            if editing {
                HStack {
                    step("minus", "Lower", -ShiftLight.step)
                    Text("\(light.formatted())\u{00A0}rpm").font(TGFont.archivo(16, weight: 600)).monospacedDigit().foregroundStyle(Pal.tx1).frame(maxWidth: .infinity)
                        .accessibilityIdentifier("shift-rpm")
                    step("plus", "Raise", ShiftLight.step)
                }
                InsightText.small("Match the rpm your cluster's shift light is set to. The bike doesn't send it.")
            }
        }
    }

    private func step(_ icon: String, _ says: String, _ by: Int) -> some View {
        Button { light = ShiftLight.within(light + by) } label: {
            Image(systemName: icon).font(.system(size: 17, weight: .semibold)).foregroundStyle(Pal.tx1).frame(width: 48, height: 48).background(Pal.bg3, in: Circle())
        }
        .buttonStyle(.plain)
        .buttonRepeatBehavior(.enabled)
        .disabled(ShiftLight.within(light + by) == light)
        .accessibilityLabel(says)
    }

    private func clutchless(_ pct: Int) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            SideBySide(alignment: .firstTextBaseline, spacing: Space.s8) {
                Text("Without the clutch").labelStyle().frame(maxWidth: .infinity, alignment: .leading)
                InsightText.small("Estimate")
            }
            Reading(value: "\(pct)", unit: "% of \(d.clutchlessOf.formatted()) upshifts", font: TGFont.numL)
            InsightText.small("Counted when the throttle stayed open. The bike doesn't send the clutch.")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .card()
        .id("clutch")
    }

    private func gears(_ top: Int) -> some View {
        let picked = gear.flatMap { d.ratios[$0] == nil ? nil : $0 } ?? top, ratio = d.ratios[picked] ?? 1
        return VStack(alignment: .leading, spacing: Space.s12) {
            Text("Gears").labelStyle()
            HStack(spacing: 6) {
                ForEach(1...max(top, bike.bikes.active?.model.gears ?? top), id: \.self) { g in
                    let known = d.ratios[g] != nil
                    Button { gear = g } label: {
                        Text("\(g)").font(TGFont.archivo(16, weight: 600)).foregroundStyle(g == picked ? Pal.inkOnFill : known ? Pal.tx1 : Pal.tx4)
                            .frame(maxWidth: .infinity, minHeight: 48).background(g == picked ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                    .disabled(!known)
                    .accessibilityLabel("\(InsightText.ordinal(g)) gear")
                    .accessibilityAddTraits(g == picked ? .isSelected : [])
                }
            }
            Facts(facts: [Fact(label: "Per 1,000 rpm", value: Fmt.km(ratio), unit: "km/h"), Fact(label: "At 80 km/h", value: (Int((8_000 / ratio).rounded()) * 10).formatted(), unit: "rpm"),
                          Fact(label: "At the light", value: "\(Int(Double(light) * ratio / 1_000))", unit: "km/h")])
        }
        .card()
    }

    private var revs: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Where the revs go").labelStyle()
            SharesBar(parts: d.revBands.enumerated().map { ($1.seconds, Self.tones[$0 % 5]) }, height: 12)
            ForEach(Array(d.revBands.enumerated()), id: \.element.label) { i, b in
                HStack(spacing: Space.s8) {
                    Circle().fill(Self.tones[i % 5]).frame(width: 7, height: 7)
                    Text(b.label).font(TGFont.archivo(13)).foregroundStyle(Pal.tx2).frame(maxWidth: .infinity, alignment: .leading)
                    Text(InsightText.time(Double(b.seconds))).font(TGFont.archivo(13)).foregroundStyle(Pal.tx1)
                    Text("\(b.pct)%").font(TGFont.archivo(13)).monospacedDigit().foregroundStyle(Pal.tx3).frame(minWidth: 40, alignment: .trailing)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .card()
    }
}

// MARK: Engine

/// Warming up: how long it takes, and how often a ride ends before it.
private struct EnginePage: View {
    let model: InsightsModel

    var body: some View {
        if let e = model.figures?.cold.value {
            VStack(alignment: .leading, spacing: 0) {
                Pair2 { Stat(label: "Warm in", value: e.minutesToWarm.map { "\(Int($0.rounded()))" }, unit: "min") } second: { end in
                    Stat(label: "Ended cold", value: "\(e.endedCold)", unit: "of \(e.starts)", color: e.endedCold > 0 ? Pal.amber : Pal.tx1, said: "\(e.endedCold) of \(e.starts) starts", end: end)
                }
                if e.warmed.count > 1 || e.gaveUp.count > 1 {
                    WarmChart(warmed: e.warmed.map { ($0.minutes, $0.share) }, gaveUp: e.gaveUp.map { ($0.minutes, $0.share) }).under("Minutes from the start").padding(.top, Space.s16)
                }
                CardLine(gap: 16)
                Pair2 { Stat(label: "Highest revs while cold", value: Fmt.int(e.topRpm), unit: "rpm", size: 28) } second: { end in
                    Stat(label: "Usually", value: Fmt.int(e.typicalRpm), unit: "rpm", size: 28, end: end)
                }
            }
            .card()
        } else { Waits(label: "Ended cold", why: model.figures?.cold.waits) }
    }
}

// MARK: Climbed

/// Metres climbed, and the ride that reached the highest.
private struct ClimbPage: View {
    let model: InsightsModel

    var body: some View {
        if let h = model.figures?.hills.value {
            VStack(alignment: .leading, spacing: 8) {
                Pair2 { Stat(label: "Up", value: h.climbM.formatted(), unit: "m") } second: { end in Stat(label: "Down", value: h.descentM.formatted(), unit: "m", end: end) }
                InsightText.small("Over \(Int(h.km.rounded()).formatted()) km with GPS heights")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card()
            if let top = h.highest {
                VStack(alignment: .leading, spacing: 4) {
                    Stat(label: "Lowest to highest", value: top.aboveLowestM.formatted(), unit: "m", size: 32)
                    InsightText.small("\(Ride.title(top.rideID)) · \(InsightText.day(top.at))")
                    if model.profile.count > 1 { HeightChart(heights: model.profile, height: 120).padding(.top, 10) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
            }
        } else { Waits(label: "Climbed", why: model.figures?.hills.waits) }
    }
}

// MARK: New roads

/// Kilometres on roads the phone had no earlier ride on.
private struct RoadsPage: View {
    let model: InsightsModel

    var body: some View {
        if let r = model.roads?.value {
            VStack(alignment: .leading, spacing: Space.s12) {
                Pair2 { Stat(label: "New", value: InsightText.km(r.newKm), unit: "km") } second: { end in Stat(label: "Of your riding", value: "\(r.pct)", unit: "%", end: end) }
                SharesBar(parts: [(r.pct, Pal.volt), (100 - r.pct, Pal.bg4)])
            }
            .card()
            if let road = model.road {
                VStack(alignment: .leading, spacing: Space.s12) {
                    Text("Most new road").labelStyle()
                    RoadLine(sketch: road, height: 200)
                    ChartKeys(keys: [("New", Pal.volt), ("Ridden before", Pal.bg4)])
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
            }
            if !r.byRide.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    Text("By ride").labelStyle()
                    ForEach(r.byRide.prefix(5), id: \.id) { one in
                        HStack(spacing: Space.s12) {
                            VStack(alignment: .leading, spacing: 0) {
                                Text(Ride.title(one.id)).font(TGFont.bodyS).foregroundStyle(Pal.tx1).lineLimit(1)
                                InsightText.small(InsightText.day(one.id))
                            }
                            Spacer(minLength: 0)
                            Figures(value: InsightText.km(one.km), unit: "km", size: 20).fixedSize()
                        }
                        .frame(minHeight: 48)
                        .accessibilityElement(children: .combine)
                    }
                }
                .card()
            }
        } else { Waits(label: "New roads", why: model.roads?.waits) }
    }
}

// MARK: Breaks

/// Whether a long ride gets less smooth, the breaks taken, and the time spent standing.
private struct BreaksPage: View {
    let model: InsightsModel
    let d: Insights
    /// Points of smoothness lost before it is worth saying.
    private static let tired = 8

    var body: some View {
        if let h = model.figures?.holding.value, !h.isEmpty { holding(h) }
        Facts(facts: [Fact(label: "Breaks", value: "\(d.breaks.count)"), time("Average", d.breaks.isEmpty ? nil : d.breaks.reduce(0, +) / Double(d.breaks.count)),
                      time("Longest", d.breaks.max())]).card()
        if let s = model.figures?.standing.value {
            let time = InsightText.big(s.standingS)
            VStack(alignment: .leading, spacing: 14) {
                Pair2 { Stat(label: "Standing still", value: time.value, unit: time.unit, said: InsightText.time(s.standingS)) } second: { end in
                    Stat(label: "Of \(InsightText.time(s.riddenS))", value: "\(s.pct)", unit: "%", end: end)
                }
                let bars = StandingBars(still: s, height: 84)
                if let w = s.worst { bars.under("Worst \(Hour.span(w.hour)) · \(InsightText.time(w.standingS))") } else { bars }
                CardLine(gap: 2)
                Facts(facts: [Fact(label: "Stops", value: s.stops.formatted()), Fact(label: "Longest", value: s.longestS < 60 ? "\(Int(s.longestS))" : InsightText.big(s.longestS).value, unit: s.longestS < 60 ? "s" : InsightText.big(s.longestS).unit)])
            }
            .card()
        } else { Waits(label: "Standing still", why: model.figures?.standing.waits) }
    }

    private func time(_ label: String, _ s: Double?) -> Fact {
        let t = s.map(InsightText.big)
        return Fact(label: label, value: t?.value, unit: t?.unit ?? "")
    }

    /// Each hour is compared at the same speeds as the first, so it is drawn as the first hour less what was lost.
    private func holding(_ hours: [InsightFigures<Date>.HoldingHour]) -> some View {
        let first = hours[0].firstHour, drop = hours.first { $0.firstHour - $0.smooth >= Self.tired }
        let shown = [first] + hours.map { min(max(first - ($0.firstHour - $0.smooth), 0), 100) }
        let feet = shown.indices.map { Foot(at: (Double($0) + 0.5) / Double(shown.count), text: "\(InsightText.ordinal($0 + 1)) hour".uppercased()) }
        return VStack(alignment: .leading, spacing: 14) {
            if let drop { Stat(label: "Smoothness drops in the", value: InsightText.ordinal(drop.hour), unit: "hour") }
            else { Stat(label: "Smoothness holds for", value: "\(hours[hours.count - 1].hour)", unit: "hours") }
            BarChart(heights: shown.map { Double($0) / 100 * 0.8 }, height: 110, share: 0.8, widest: 88, feet: feet, over: shown.map { "\($0)" }) {
                $0 > 0 && first - shown[$0] >= Self.tired ? Pal.amber : Pal.tx2
            }
            .under("At like speeds, from \(hours[0].rides) \(hours[0].rides == 1 ? "ride" : "rides") past an hour")
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(shown.enumerated().map { "Hour \($0 + 1), \($1) out of 100" }.joined(separator: "; "))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

// MARK: Hours

/// The hours of the day ridden in, as a dial.
private struct HoursPage: View {
    let model: InsightsModel
    let d: Insights

    var body: some View {
        VStack(spacing: 0) {
            Pair2 { Stat(label: "Before \(Hour.name(10))", value: d.before10Pct.map { "\($0)" }, unit: "%", said: d.before10Pct.map { "\($0)% of your riding" }) } second: { end in
                Stat(label: "After dark", value: (model.figures?.night.value?.pct).map { "\($0)" }, unit: "%", end: end)
            }
            HourDial(hourS: d.hourS).frame(maxWidth: 240).padding(.top, Space.s16)
            if let at = d.earliestStart {
                CardLine(gap: 16)
                Pair2 { Stat(label: "Earliest start", value: at.formatted(date: .omitted, time: .shortened), size: 24) } second: { end in
                    Stat(label: "On", value: InsightText.day(at), size: 24, end: end)
                }
            }
        }
        .card()
        if let longest { Text(longest).font(TGFont.bodyS).foregroundStyle(Pal.tx2).frame(maxWidth: .infinity, alignment: .leading).card() }
    }

    /// "Your three longest rides all started before 7:30 AM." when they share a time of day.
    private var longest: String? {
        guard model.rides.count >= 3 else { return nil }
        let at = model.rides.sorted { $0.km > $1.km }.prefix(3).map { r in
            let c = Calendar.current.dateComponents([.hour, .minute], from: r.start)
            return c.hour! * 60 + c.minute!
        }
        guard let first = at.min(), let last = at.max(), last - first <= 180 else { return nil }
        return last < 12 * 60 ? "Your three longest rides all started before \(Hour.minute((last / 30 + 1) * 30))." : "Your three longest rides all started after \(Hour.minute(first / 30 * 30))."
    }
}
