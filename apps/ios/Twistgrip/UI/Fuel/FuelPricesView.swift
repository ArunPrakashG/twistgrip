import SwiftData
import SwiftUI
import TwistgripRides

/// Each fuel's price a litre, which one is usual, and how far each takes the bike once there are tanks to compare. Built
/// to the board in `design/mockups/2026-12-feedback/FuelPrices.png`.
struct FuelPricesView: View {
    @Environment(FuelStore.self) private var fuels
    @Environment(BikeModel.self) private var bike
    @Query(sort: \FillUp.date) private var everyFill: [FillUp]
    @State private var pricing: String?
    @State private var naming = false
    @State private var choosing = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s24) {
                ScreenHeader(title: "Fuel prices", subtitle: "Each fuel keeps the last price you paid. Fill-ups the app spots for you use your usual fuel until you change them.")
                GroupSection(title: "Your fuels") {
                    ForEach(fuels.all, id: \.self) { f in
                        PriceRow(fuel: f, used: everyFill.contains { $0.fuel == f }, open: pricing == f) { pricing = pricing == f ? nil : f }
                        RowDivider()
                    }
                    if naming {
                        FuelNameField(hint: "Name it, such as Power 100") { naming = false; pricing = $0 }
                    } else {
                        Button { naming = true } label: {
                            Text("+ Add a fuel").font(TGFont.body).foregroundStyle(Pal.tx2).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Add a fuel")
                        .accessibilityIdentifier("prices-add")
                    }
                }
                GroupSection(title: "Usual fuel") {
                    Button { choosing.toggle() } label: {
                        ListRow(title: Fuels.label(fuels.usual)) { Text(choosing ? "Done" : "Change").font(TGFont.body).foregroundStyle(Pal.tx3) }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("usual-change")
                    if choosing {
                        FlowLayout {
                            ForEach(fuels.all, id: \.self) { f in
                                PickChip(text: Text(Fuels.label(f)), picked: f == fuels.usual) { fuels.setUsual(f) }.accessibilityIdentifier("usual-\(f)")
                            }
                        }
                    }
                }
                economy
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder
    private var economy: some View {
        let known = PumpMileage.byFuel(PumpMileage.legs(everyFill.filter { bike.bikes.own($0.bikeKey) }.map(\.pumped)))
        if known.count >= 2 {
            GroupSection(title: "Economy by fuel") {
                ForEach(known, id: \.fuel) { f in
                    if f != known.first { RowDivider() }
                    SideBySide(alignment: .center) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(Fuels.label(f.fuel)).font(TGFont.body).foregroundStyle(Pal.tx1)
                            Text("\(f.tanks) tanks · \(Fmt.km(f.km, digits: 0)) km").font(TGFont.caption).foregroundStyle(Pal.tx3)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        RowEnd(top: "\(Fmt.km(f.kmPerLitre)) km/l")
                    }
                    .frame(minHeight: 48)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("economy-\(f.fuel)")
                }
            }
        } else {
            let others = fuels.all.filter { $0 != fuels.usual }
            let next = others.first { f in !known.contains { $0.fuel == f } } ?? others[0]
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("Economy by fuel").labelStyle()
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text("Fill up with \(Fuels.label(next)) a few times to compare").font(TGFont.button).foregroundStyle(Pal.tx1)
                    Text("Twistgrip will show km per litre on each fuel, so you can see if the premium is worth it. Fill to the brim each time.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx3)
                }
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(Space.s16)
                .overlay(RoundedRectangle(cornerRadius: Space.card, style: .continuous).stroke(Pal.tx4, style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
            }
            .accessibilityIdentifier("economy-waits")
        }
    }
}

/// A fuel and its price. Open, the price can be typed, and is kept as soon as it could be one.
private struct PriceRow: View {
    @Environment(FuelStore.self) private var fuels
    let fuel: String
    let used: Bool
    let open: Bool
    let toggle: () -> Void
    @State private var text = ""
    @FocusState private var focused: Bool

    /// The usual fuel always has a price, since rides are costed at it.
    private var price: FuelPrice? { fuels.price(of: fuel) ?? (fuel == fuels.usual ? fuels.now : nil) }

    private var detail: String {
        let from: String
        switch price?.source {
        case .fillUp: from = "last paid \(FuelText.day(price!.at))"
        case .rider: from = "your price, set \(FuelText.day(price!.at))"
        case .standard: from = "\(FuelPrice.standardPlace)'s, set yours"
        case nil: from = used ? "no price yet" : "not used yet"
        }
        let line = fuel == fuels.usual ? "Usual · \(from)" : from
        return line.prefix(1).uppercased() + line.dropFirst()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Button(action: toggle) {
                ListRow(title: Fuels.label(fuel), detail: detail) {
                    Text(price.map { Fmt.paise($0.perLitre) } ?? "Set price")
                        .font(price == nil ? TGFont.body : TGFont.numS).monospacedDigit().foregroundStyle(price == nil ? Pal.tx3 : Pal.tx1).fixedSize()
                }
            }
            .buttonStyle(.plain)
            .accessibilityHint(open ? "Closes the price" : "Changes the price")
            .accessibilityIdentifier("price-\(fuel)")
            if open {
                CareField(label: "Price per litre") {
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        Text("₹").font(TGFont.numM).foregroundStyle(Pal.tx1).accessibilityHidden(true)
                        EntryField(text: $text, empty: "–", name: "Price per litre in rupees", id: "price-field", font: TGFont.numM, keyboard: .decimalPad, keep: EntryField.amount(6))
                            .focused($focused)
                    }
                }
                .onAppear {
                    text = price.map { $0.source == .standard ? "" : String(format: "%.2f", $0.perLitre) } ?? ""
                    focused = true
                }
                .onChange(of: text) { _, t in
                    if let v = FuelPrice.typed(t) { fuels.setPrice(v, of: fuel) }
                }
            }
        }
    }
}
