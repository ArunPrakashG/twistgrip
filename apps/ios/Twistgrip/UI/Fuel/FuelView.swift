import SwiftData
import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// The tank as the bike reports it, and what riding costs from the rider's own fill-ups.
struct FuelView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @Query(sort: \FillUp.date, order: .reverse) private var everyFill: [FillUp]
    @Query(sort: \Ride.start, order: .reverse) private var rides: [Ride]
    @Environment(FuelStore.self) private var fuels
    @State private var editing: FillUpDraft?
    @State private var openPrices = LaunchArgs.has("-openFuelPrices")
    @State private var openCosts = LaunchArgs.has("-openCosts") || LaunchArgs.has("-openExpense")
    /// What the gauge says this month's rides burned, and the distance of the rides that read it.
    @State private var burned: (litres: Double, km: Double)?

    private var fills: [FillUp] { everyFill.filter { bike.bikes.own($0.bikeKey) } }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let pct = live ? bike.fuel.pct : nil
            let range = live ? bike.fuel.rangeKm : nil
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    if let s = bike.scooter {
                        ScreenHeader(title: "Fuel", subtitle: "Your scooter sends fuel as bars, not as a percentage.").padding(.top, Space.s16)
                        barsCard(live ? bike.telemetry.value(Field.fuelBars) : nil, of: s.fuelBars)
                        mileage
                    } else {
                        ScreenHeader(title: "Fuel & range", subtitle: subtitle(pct, range, live: live), kicker: "Tank \(Int(Tank.litres)) L")
                            .padding(.top, Space.s16)
                        TankGauge(pct: pct).frame(height: 180).frame(maxWidth: .infinity)
                        HStack(alignment: .lastTextBaseline) {
                            VStack(alignment: .leading, spacing: 2) {
                                Reading(value: pct.map(String.init), unit: "%", font: TGFont.numL)
                                Text("Upright reading").labelStyle()
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                Reading(value: range.map(String.init), unit: "km", font: TGFont.numM)
                                Text("Range").labelStyle()
                            }
                        }
                    }
                    if let seen = fills.first(where: { $0.auto && $0.date > ctx.date.addingTimeInterval(-86_400) }) { noticed(seen) }
                    costCard
                    VStack(spacing: Space.s8) {
                        Button { openCosts = true } label: { RunningCostsRow() }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("open-costs")
                        RowDivider()
                        Button { openPrices = true } label: {
                            ListRow(title: "Fuel prices", detail: "\(Fuels.label(fuels.usual)) is your usual fuel") {
                                Text(Fmt.paise(fuels.now.perLitre)).font(TGFont.numS).monospacedDigit().foregroundStyle(Pal.tx1).fixedSize()
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("open-prices")
                    }
                    .card(padding: Space.s16)
                    Button("Add a fill-up") { editing = FillUpDraft(odoKm: bike.source == .bike ? bike.telemetry.odoKm : nil) }
                        .buttonStyle(PrimaryButtonStyle())
                        .accessibilityIdentifier("add-fill")
                    history
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
        }
        .background(Pal.bg0)
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(isPresented: $openCosts) { RunningCostsView() }
        .navigationDestination(isPresented: $openPrices) { FuelPricesView() }
        .sheet(item: $editing) { FillUpSheet(draft: $0) }
        #if DEBUG
        .onAppear {
            if LaunchArgs.has("-openFillUp") { editing = fills.first.map(FillUpDraft.init) ?? FillUpDraft(odoKm: nil) }
            if LaunchArgs.has("-openNewFillUp") { editing = FillUpDraft(odoKm: nil) }
        }
        #endif
    }

    /// The app logged one by itself. It says so for a day, or until the rider has answered.
    private func noticed(_ f: FillUp) -> some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            Text("Fill-up logged for you").font(TGFont.button).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
            Text("The gauge jumped at \(f.date.formatted(date: .omitted, time: .shortened)), so Twistgrip logged about \(FuelText.litres(f.litres)) L"
                 + (f.cost.map { " (\(Fmt.money($0)))" } ?? "") + ". The gauge reads in steps, so it isn't counted as paid until you type the pump's litres.")
                .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            Button("Use the pump's litres") { editing = FillUpDraft(f) }.buttonStyle(PrimaryButtonStyle())
                .accessibilityIdentifier("noticed-edit")
            Button("Not a fill-up") { fuels.remove(f) }.buttonStyle(SecondaryButtonStyle())
                .accessibilityIdentifier("noticed-remove")
        }
        .card()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("fill-noticed")
    }

    @ViewBuilder
    private var history: some View {
        if !fills.isEmpty {
            let legs = Dictionary(PumpMileage.legs(fills.map(\.pumped)).map { ($0.end, $0) }, uniquingKeysWith: { $1 })
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("Fill-ups").labelStyle()
                VStack(spacing: Space.s8) {
                    ForEach(fills) { f in
                        if f !== fills.first { RowDivider() }
                        Button { editing = FillUpDraft(f) } label: { FillUpRow(fill: f, leg: legs[f.date], usual: fuels.usual) }
                            .buttonStyle(.plain)
                            .accessibilityHint("Opens this fill-up")
                            .accessibilityIdentifier("fill-up")
                    }
                }
                .card(padding: Space.s16)
            }
        }
    }

    /// A scooter's fuel: the bars it sends, and nothing worked out from them.
    private func barsCard(_ n: Int?, of all: Int) -> some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            Text("Fuel").labelStyle()
            Reading(value: n.map(String.init), unit: "of \(all) bars", font: TGFont.numL, color: (n ?? all) <= FuelBars.low ? Pal.amber : nil)
            FuelBars(bars: n, of: all)
            if n == nil {
                Text("No reading: the scooter isn't connected.").font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
        }
        .card()
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("fuel-bars")
    }

    /// From the pump's own litres, which a scooter's bars are too coarse to give.
    private var pumpKmPerLitre: Double? {
        PumpMileage.kmPerLitre(fills.map(\.pumped))
    }

    private var mileage: some View {
        let kmpl = pumpKmPerLitre
        return VStack(alignment: .leading, spacing: Space.s8) {
            Text("Mileage").labelStyle()
            VStack(alignment: .leading, spacing: Space.s4) {
                Reading(value: kmpl.map { Fmt.km($0) }, unit: "km/l", font: TGFont.numM)
                Text(kmpl == nil ? "Log two full tanks while the scooter is connected, and it shows here." : "From your fill-ups, full tank to full tank")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
            .card()
            Text("No litres left and no range here: a bar is too coarse to work them out.")
                .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, Space.s4)
        }
        .accessibilityIdentifier("pump-mileage")
    }

    private func subtitle(_ pct: Int?, _ range: Int?, live: Bool) -> String {
        guard let pct else {
            if !live { return "No reading: the bike isn't connected" }
            return bike.telemetry[Field.sideStandDown] == 1 ? "Lift the bike off its stand to read the fuel" : "Waiting for the bike"
        }
        return range.map { "\(pct)% · about \($0) km left" } ?? "\(pct)%"
    }

    private var costCard: some View {
        let month = Calendar.current.dateInterval(of: .month, for: .now)!
        let mine = fills.filter { month.contains($0.date) }
        let paid = mine.filter { !$0.auto }.reduce(0) { $0 + ($1.cost ?? 0) }
        let waiting = mine.count { $0.auto }
        let real = rides.filter { month.contains($0.start) && !$0.demo && $0 !== recorder.current && bike.bikes.own($0.bikeKey) }
        let ridden = real.reduce(0) { $0 + $1.distanceKm }
        let used = bike.scooter == nil ? burned : pumpKmPerLitre.map { (litres: ridden / $0, km: ridden) }
        let cost = used.flatMap { $0.litres > 0 ? $0.litres * fuels.now.perLitre : nil }
        return VStack(alignment: .leading, spacing: Space.s12) {
            HStack {
                Text("Fuel cost").font(TGFont.button).foregroundStyle(Pal.tx1)
                Spacer()
                Text(month.start.formatted(.dateTime.month(.wide))).labelStyle()
            }
            SideBySide {
                figure("Paid at the pump", Fmt.money(paid))
                figure("Burned riding", cost.map { Fmt.about(Fmt.money($0)) })
                figure("Per km", cost.flatMap { c in used.flatMap { $0.km > 0 ? Fmt.about(String(format: "₹ %.1f", c / $0.km)) : nil } })
            }
            if waiting > 0 {
                Text(waiting == 1 ? "One this month was read off the gauge; open it and type the pump's litres to count it."
                     : "\(waiting) this month were read off the gauge; open them and type the pump's litres to count them.")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("fuel-waiting")
            }
            Text("≈\u{00A0}is an estimate: \(bike.scooter == nil ? "the litres the gauge says you burned on your own rides" : "litres from the distance you rode and your fill-ups"), at \(Fmt.paise(fuels.now.perLitre)) a litre, \(FuelText.source(fuels.now)). Demo rides don't count.")
                .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
        }
        .card()
        .task(id: real.map(\.persistentModelID)) {
            let store = context.container, recording = recorder.current?.persistentModelID, key = bike.bikes.active?.key
            let sum = await Task.detached { FuelView.burnedFuel(in: month, bike: key, except: recording, store: store) }.value
            if !Task.isCancelled { burned = sum }
        }
    }

    /// Reads every sample of the month's rides, so away from the main thread and only when the rides change.
    nonisolated static func burnedFuel(in month: DateInterval, bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> (litres: Double, km: Double) {
        let from = month.start, to = month.end
        let rides = (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start >= from && $0.start < to && !$0.demo }))) ?? []
        var pct = 0, km = 0.0
        for r in rides where r.persistentModelID != recording && (r.bikeKey == nil || r.bikeKey == bike) {
            guard let used = r.fuelUsedPct(r.sortedSamples) else { continue }
            pct += used
            km += r.distanceKm
        }
        return (Double(pct) / 100 * Tank.litres, km)
    }

    private func figure(_ label: String, _ v: String?) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle().lineLimit(2).fixedSize(horizontal: false, vertical: true)
            Reading(value: v, font: TGFont.numS)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// One fill-up: when, how far the tank before it went, and what it cost.
private struct FillUpRow: View {
    let fill: FillUp
    let leg: PumpMileage.Leg?
    let usual: String

    private var detail: String {
        let what: String
        if let leg {
            what = "\(Fmt.km(leg.km, digits: 0)) km " + (leg.fills > 1 ? "on \(leg.fills) fill-ups" : "since the last fill") + (fill.auto ? " · from the gauge" : "")
        } else if fill.auto {
            what = "Logged from the gauge"
        } else if !fill.fullTank {
            what = "Top-up"
        } else {
            what = fill.odoKm.map { "At \(Fmt.km($0, digits: 0)) km" } ?? "Full tank"
        }
        return (fill.fuel == usual ? "" : "\(Fuels.label(fill.fuel)) · ") + what
    }

    var body: some View {
        let litres = "\(Fmt.km(fill.litres)) L"
        let tail = [fill.costText, leg.map { "\(Fmt.km($0.kmPerLitre)) km/l" }].compactMap { $0 }.joined(separator: " · ")
        SideBySide(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text(fill.date.formatted(.dateTime.day().month(.abbreviated).year())).font(TGFont.button).foregroundStyle(Pal.tx1)
                Text(detail).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            RowEnd(top: fill.auto ? Fmt.about(litres) : litres, below: tail)
        }
        .frame(minHeight: 52)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// The right end of a row: a figure over a line about it. On the left once large text has put it under the row.
struct RowEnd: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let top: String
    var below = ""

    var body: some View {
        VStack(alignment: large ? .leading : .trailing, spacing: 2) {
            Text(top).font(TGFont.numS).foregroundStyle(Pal.tx1)
            if !below.isEmpty { Text(below).font(TGFont.caption).foregroundStyle(Pal.tx3) }
        }
        .monospacedDigit()
    }
}

/// The tank as a glass shape with the gauge level inside, marked F, half and E.
struct TankGauge: View {
    let pct: Int?

    var body: some View {
        GeometryReader { g in
            let w = min(g.size.width * 0.6, g.size.height * 1.3)
            let rect = CGRect(x: (g.size.width - w) / 2, y: 8, width: w, height: g.size.height - 16)
            let shape = TankShape()
            ZStack {
                shape.fill(Pal.bg1).frame(width: rect.width, height: rect.height).position(x: rect.midX, y: rect.midY)
                if let pct {
                    shape.fill(LinearGradient(colors: [(pct <= 15 ? Pal.amber : Pal.volt), (pct <= 15 ? Pal.amber : Pal.volt).opacity(0.7)],
                                              startPoint: .top, endPoint: .bottom))
                        .mask(alignment: .bottom) {
                            Rectangle().frame(height: rect.height * CGFloat(pct) / 100)
                        }
                        .frame(width: rect.width, height: rect.height).position(x: rect.midX, y: rect.midY)
                }
                shape.stroke(Pal.tx3, lineWidth: 1.5).frame(width: rect.width, height: rect.height).position(x: rect.midX, y: rect.midY)
                ForEach([("F", 0.0), ("½", 0.5), ("E", 1.0)], id: \.0) { m in
                    Text("— \(m.0)").font(TGFont.mono(10).fixed).foregroundStyle(Pal.tx3)
                        .position(x: rect.maxX + 22, y: rect.minY + rect.height * m.1)
                }
            }
        }
        .accessibilityElement()
        .accessibilityLabel(pct.map { "Fuel \($0) percent" } ?? "No fuel reading")
    }
}

/// A saddle tank seen from the front: rounded shoulders, a tunnel for the frame underneath.
struct TankShape: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        let w = r.width, h = r.height
        let tunnelW = w * 0.32, tunnelH = h * 0.45
        p.move(to: CGPoint(x: r.minX, y: r.maxY - h * 0.1))
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + h * 0.35))
        p.addQuadCurve(to: CGPoint(x: r.minX + w * 0.5, y: r.minY), control: CGPoint(x: r.minX, y: r.minY))
        p.addQuadCurve(to: CGPoint(x: r.maxX, y: r.minY + h * 0.35), control: CGPoint(x: r.maxX, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - h * 0.1))
        p.addQuadCurve(to: CGPoint(x: r.maxX - w * 0.1, y: r.maxY), control: CGPoint(x: r.maxX, y: r.maxY))
        p.addLine(to: CGPoint(x: r.midX + tunnelW / 2, y: r.maxY))
        p.addLine(to: CGPoint(x: r.midX + tunnelW / 2, y: r.maxY - tunnelH + tunnelW / 2))
        p.addArc(center: CGPoint(x: r.midX, y: r.maxY - tunnelH + tunnelW / 2), radius: tunnelW / 2,
                 startAngle: .degrees(0), endAngle: .degrees(180), clockwise: true)
        p.addLine(to: CGPoint(x: r.midX - tunnelW / 2, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + w * 0.1, y: r.maxY))
        p.addQuadCurve(to: CGPoint(x: r.minX, y: r.maxY - h * 0.1), control: CGPoint(x: r.minX, y: r.maxY))
        p.closeSubpath()
        return p
    }
}
