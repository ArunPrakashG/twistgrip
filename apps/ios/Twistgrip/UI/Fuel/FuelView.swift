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
    @AppStorage(Prefs.fuelPrice) private var fuelPrice = 0.0
    @State private var adding = false
    @State private var editingPrice = false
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
                    costCard
                    VStack(spacing: Space.s8) {
                        Button { openCosts = true } label: { RunningCostsRow() }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("open-costs")
                        RowDivider()
                        Button { editingPrice = true } label: {
                            ListRow(title: "Fuel price", detail: bike.scooter == nil ? "Used to price each ride from the fuel it burned" : "Used to work out what riding costs") {
                                Text(fuelPrice > 0 ? Fmt.paise(fuelPrice) : "Set").font(TGFont.button).foregroundStyle(Pal.tx1)
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    .card(padding: Space.s16)
                    Button("Add a fill-up") { adding = true }.buttonStyle(PrimaryButtonStyle())
                    if !fills.isEmpty {
                        Text("Fill-ups").labelStyle()
                        ForEach(fills) { f in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(f.date.formatted(.dateTime.day().month(.abbreviated).year())).font(TGFont.button).foregroundStyle(Pal.tx1)
                                    Text(String(format: "%.2f L at ₹ %.2f", f.litres, f.pricePerLitre) + (f.fullTank ? " · full tank" : ""))
                                        .font(TGFont.caption).foregroundStyle(Pal.tx3)
                                }
                                Spacer()
                                Text(Fmt.money(f.cost)).font(TGFont.numS).foregroundStyle(Pal.tx1)
                            }
                            .card()
                        }
                    }
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
        }
        .background(Pal.bg0)
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(isPresented: $openCosts) { RunningCostsView() }
        .sheet(isPresented: $adding) { FillUpSheet(defaultPrice: fuelPrice, odoKm: bike.source == .bike ? bike.telemetry.odoKm : nil) }
        .sheet(isPresented: $editingPrice) { PriceSheet(price: $fuelPrice) }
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
        PumpMileage.kmPerLitre(fills.map { .init(date: $0.date, litres: $0.litres, odoKm: $0.odoKm, full: $0.fullTank) })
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
        let paid = fills.filter { month.contains($0.date) }.reduce(0) { $0 + $1.cost }
        let real = rides.filter { month.contains($0.start) && !$0.demo && $0 !== recorder.current && bike.bikes.own($0.bikeKey) }
        let ridden = real.reduce(0) { $0 + $1.distanceKm }
        let used = bike.scooter == nil ? burned : pumpKmPerLitre.map { (litres: ridden / $0, km: ridden) }
        let cost = used.flatMap { fuelPrice > 0 && $0.litres > 0 ? $0.litres * fuelPrice : nil }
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
            Text(fuelPrice > 0
                 ? "≈\u{00A0}is an estimate: \(bike.scooter == nil ? "the litres the gauge says you burned on your own rides" : "litres from the distance you rode and your fill-ups"), at your fuel price. Demo rides don't count."
                 : "Set your fuel price to see what riding costs.")
                .font(TGFont.caption).foregroundStyle(Pal.tx3)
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

struct FillUpSheet: View {
    let defaultPrice: Double
    let odoKm: Double?
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @Environment(BikeModel.self) private var bike
    @State private var litres = ""
    @State private var price = ""
    @State private var full = true
    @State private var date = Date()

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Litres", text: $litres).keyboardType(.decimalPad)
                    TextField("Price per litre (₹)", text: $price).keyboardType(.decimalPad)
                    Toggle("Filled to the brim", isOn: $full)
                    DatePicker("When", selection: $date, in: ...Date())
                } footer: {
                    if let odoKm { Text("Odometer \(Fmt.km(odoKm)) km, from the bike.") }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Pal.bg0)
            .navigationTitle("Fill-up")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        guard let l = Double(litres.replacingOccurrences(of: ",", with: ".")), l > 0,
                              let p = Double(price.replacingOccurrences(of: ",", with: ".")), p > 0 else { return }
                        let fill = FillUp(date: date, litres: l, pricePerLitre: p, odoKm: odoKm, fullTank: full)
                        fill.bikeKey = bike.bikes.active?.key
                        context.insert(fill)
                        try? context.save()
                        UserDefaults.standard.set(p, forKey: Prefs.fuelPrice)
                        dismiss()
                    }
                    .disabled(Double(litres.replacingOccurrences(of: ",", with: ".")) == nil || Double(price.replacingOccurrences(of: ",", with: ".")) == nil)
                }
            }
            .onAppear { if defaultPrice > 0 { price = String(format: "%.2f", defaultPrice) } }
        }
        .presentationDetents([.medium])
    }
}

struct PriceSheet: View {
    @Binding var price: Double
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Price per litre (₹)", text: $text).keyboardType(.decimalPad)
                } footer: {
                    Text("Saving a fill-up updates this too.")
                }
            }
            .scrollContentBackground(.hidden)
            .background(Pal.bg0)
            .navigationTitle("Fuel price")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if let v = Double(text.replacingOccurrences(of: ",", with: ".")), v > 0 { price = v }
                        dismiss()
                    }
                }
            }
            .onAppear { if price > 0 { text = String(format: "%.2f", price) } }
        }
        .presentationDetents([.height(240)])
    }
}
