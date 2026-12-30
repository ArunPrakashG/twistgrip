import SwiftUI
import TwistgripRides

/// A fill-up the sheet is open on: one to change, or a new one.
struct FillUpDraft: Identifiable {
    let id = UUID()
    let fill: FillUp?
    /// The odometer a new one gets, when the bike is there to give it.
    var odoKm: Double?

    init(_ fill: FillUp) { self.fill = fill }
    init(odoKm: Double?) { fill = nil; self.odoKm = odoKm }
}

/// What went into the tank: which fuel, how much, and at what price. Built to the board in
/// `design/mockups/2026-12-feedback/FillUp.png`.
struct FillUpSheet: View {
    let draft: FillUpDraft
    @Environment(FuelStore.self) private var fuels
    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    @State private var fuel = Fuels.e20
    @State private var litres = ""
    @State private var price = ""
    @State private var full = true
    @State private var date = Date.now
    /// The rider has typed the litres, so they are the pump's from here on, even when the number is the same.
    @State private var typed = false
    @State private var ready = false
    @State private var confirmDelete = false
    @FocusState private var focus: Box?

    private enum Box { case litres, price }

    private static let mostLitres = 30.0

    private var fromGauge: Bool { draft.fill?.auto == true && !typed }
    private var litresNow: Double? {
        // Untouched, they are kept to the last decimal the fill-up has.
        guard typed || draft.fill == nil else { return draft.fill?.litres }
        return Double(litres.replacingOccurrences(of: ",", with: ".")).flatMap { $0 > 0 && $0 <= Self.mostLitres ? $0 : nil }
    }
    private var priceNow: Double? { FuelPrice.typed(price) }
    private var canSave: Bool { litresNow != nil && (price.isEmpty || priceNow != nil) }

    var body: some View {
        CareSheet(kicker: kicker, title: title, tall: true) {
            if draft.fill?.auto == true { Text(gaugeNote).font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true) }
            Text("Fuel").labelStyle().padding(.top, Space.s8)
            FuelChips(picked: fuel, pick: pick)
            SideBySide(spacing: Space.s12) {
                CareField(label: "Litres", stretch: true) {
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        EntryField(text: Binding(get: { litres }, set: { if $0 != litres { litres = $0; typed = true } }), empty: "–", name: "Litres", id: "fill-litres",
                                   font: TGFont.numM, keyboard: .decimalPad, keep: EntryField.amount(5))
                            .fixedSize().focused($focus, equals: .litres)
                        Text("L").font(TGFont.bodyS).foregroundStyle(Pal.tx3).accessibilityHidden(true)
                    }
                    Text(fromGauge ? "from the gauge" : "from the pump").font(TGFont.caption).foregroundStyle(Pal.tx3)
                        .accessibilityIdentifier("fill-litres-from")
                }
                .onTapGesture { focus = .litres }
                CareField(label: "Price", stretch: true) {
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        Text("₹").font(TGFont.numM).foregroundStyle(Pal.tx1).accessibilityHidden(true)
                        EntryField(text: $price, empty: "–", name: "Price per litre in rupees", id: "fill-price", font: TGFont.numM, keyboard: .decimalPad, keep: EntryField.amount(6))
                            .focused($focus, equals: .price)
                    }
                    Text(priceNote).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("fill-price-from")
                }
                .onTapGesture { focus = .price }
            }
            .fixedSize(horizontal: false, vertical: true)
            HStack(alignment: .firstTextBaseline) {
                Text("Paid").font(TGFont.body).foregroundStyle(Pal.tx2)
                Spacer(minLength: Space.s8)
                Reading(value: paid, font: TGFont.numM)
            }
            .frame(minHeight: 44)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("fill-paid")
            Toggle(isOn: $full) { Text("Filled to the brim").font(TGFont.body).foregroundStyle(Pal.tx1) }
                .tint(Pal.volt).frame(minHeight: 44)
                .accessibilityIdentifier("fill-full")
            if draft.fill == nil {
                DatePicker(selection: $date, in: ...Date.now) { Text("When").font(TGFont.body).foregroundStyle(Pal.tx1) }
                    .tint(Pal.volt).frame(minHeight: 44)
                CareNote(draft.odoKm.map { "Odometer \(Fmt.km($0)) km, from the bike." } ?? "The bike isn't connected, so this one is kept without its odometer.")
            }
            Button("Save", action: save)
                .buttonStyle(PrimaryButtonStyle())
                .disabled(!canSave)
                .opacity(canSave ? 1 : 0.4)
                .accessibilityIdentifier("fill-save")
            if let fill = draft.fill { removal(fill) }
        }
        .onAppear(perform: fillIn)
    }

    /// One the app read off the gauge goes with a tap: it was never the rider's. One they typed in asks first.
    private func removal(_ fill: FillUp) -> some View {
        Button(role: fill.auto ? nil : .destructive) { if fill.auto { remove(fill) } else { confirmDelete = true } } label: {
            Group {
                if fill.auto { Text("Not a fill-up, remove it").font(TGFont.body).underline().foregroundStyle(Pal.tx2) }
                else { Text("Delete fill-up").font(TGFont.button).foregroundStyle(Pal.red) }
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("fill-remove")
        .confirmationDialog("Delete this fill-up?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete fill-up", role: .destructive) { remove(fill) }
        }
    }

    private var kicker: String? {
        draft.fill.map { "Fill-up · \($0.date.formatted(.dateTime.day().month(.abbreviated))), \($0.date.formatted(date: .omitted, time: .shortened))" }
    }

    private var title: String {
        guard draft.fill != nil else { return "Add a fill-up" }
        return litresNow.map { (fromGauge ? "About " : "") + FuelText.litres($0) + " L went in" } ?? "How much went in?"
    }

    private var gaugeNote: String {
        let read = draft.fill.flatMap { f in f.fromPct.flatMap { from in f.toPct.map { "The gauge went from \(from)% to \($0)%. " } } } ?? "Logged from the gauge. "
        return read + "It reads in steps, so type the pump's litres if you have them. Until then it isn't counted as paid."
    }

    private var priceNote: String {
        if price.isEmpty { return "per litre, type it" }
        guard let priceNow else { return "\(Fmt.money(FuelPrice.believable.lowerBound)) to \(Fmt.money(FuelPrice.believable.upperBound)) a litre" }
        guard let known = fuels.price(of: fuel, besides: draft.fill), known.perLitre == priceNow else { return "per litre" }
        return known.source == .fillUp ? "per litre, your last \(Fuels.label(fuel))" : "per litre, your price"
    }

    private var paid: String? {
        guard let litresNow, let priceNow else { return nil }
        let rupees = Fmt.money(litresNow * priceNow)
        return fromGauge ? Fmt.about(rupees) : rupees
    }

    private func fillIn() {
        guard !ready else { return }
        ready = true
        if let f = draft.fill {
            litres = FuelText.litres(f.litres)
            full = f.fullTank
            pick(f.fuel)
        } else {
            pick(fuels.usual)
        }
    }

    /// Another fuel brings its own price; going back to the one it had brings back what was paid.
    private func pick(_ next: String) {
        fuel = next
        let own = draft.fill.flatMap { $0.fuel == next ? $0.price : nil }
        price = (own ?? fuels.price(of: next, besides: draft.fill)?.perLitre).map { String(format: "%.2f", $0) } ?? ""
    }

    private func save() {
        guard canSave, let litresNow else { return }
        if let f = draft.fill {
            (f.litres, f.fuel, f.pricePerLitre, f.fullTank) = (litresNow, fuel, priceNow ?? 0, full)
            if typed { f.auto = false }
            fuels.save()
        } else {
            let f = FillUp(date: date, litres: litresNow, pricePerLitre: priceNow ?? 0, odoKm: draft.odoKm, fullTank: full)
            f.fuel = fuel
            f.bikeKey = bike.bikes.active?.key
            fuels.log(f)
        }
        dismiss()
    }

    private func remove(_ fill: FillUp) {
        // Gone from the screen first: a deleted fill-up can't be read.
        dismiss()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { fuels.remove(fill) }
    }
}

/// The rider's fuels to pick from, and a place to name another.
struct FuelChips: View {
    @Environment(FuelStore.self) private var fuels
    let picked: String
    let pick: (String) -> Void
    @State private var naming = false

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            FlowLayout {
                ForEach(fuels.all, id: \.self) { f in
                    PickChip(text: Text(Fuels.label(f) + (f == fuels.usual ? " · usual" : "")), picked: f == picked) { pick(f) }
                        .accessibilityIdentifier("fuel-\(f)")
                }
                Button { naming.toggle() } label: {
                    Text("+ Other").font(TGFont.bodyS).foregroundStyle(Pal.tx1)
                        .padding(.horizontal, Space.s16).padding(.vertical, Space.s8).frame(minHeight: 44)
                        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(Pal.tx4, style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Another fuel")
                .accessibilityIdentifier("fuel-other")
            }
            if naming { FuelNameField(hint: "Name it") { naming = false; pick($0) } }
        }
    }
}

/// Names a fuel that isn't in the list, and hands it back once added.
struct FuelNameField: View {
    @Environment(FuelStore.self) private var fuels
    let hint: String
    let added: (String) -> Void
    @State private var name = ""
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: Space.s8) {
            GroupField(hint: hint, text: $name, max: Fuels.maxName, id: "fuel-name")
                .focused($focused).submitLabel(.done).onSubmit(add)
            Button("Add", action: add)
                .font(TGFont.button).foregroundStyle(Pal.volt).frame(minWidth: 56, minHeight: 44)
                .buttonStyle(.plain)
                .accessibilityIdentifier("fuel-add")
        }
        .onAppear { focused = true }
    }

    private func add() {
        if let fuel = fuels.add(named: name) { added(fuel) }
    }
}
