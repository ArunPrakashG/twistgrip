import SwiftData
import SwiftUI
import TwistgripRides

/// What the bike costs a kilometre, fuel and everything else apart, and the expenses behind it. Android's
/// `costs/RunningCostsScreen.kt`; the board is `design/mockups/2026-12-running-costs`.
struct RunningCostsView: View {
    @Environment(BikeModel.self) private var bike
    @Query private var everyFill: [FillUp]
    @Query(sort: \Expense.paidDay, order: .reverse) private var everyExpense: [Expense]
    /// The bike is read when the sheet opens: another one may turn on meanwhile.
    @State private var editing: ExpenseDraft?

    var body: some View {
        WithRunningCost { cost, expenses in
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    ScreenHeader(title: "Running costs", subtitle: subtitle(cost))
                    VStack(alignment: .leading, spacing: Space.s12) {
                        figure(cost)
                        if let cost, cost.ready, let spent = cost.spent {
                            TileGrid(columns: 2) {
                                MetricTile(label: "Spent", value: CostText.marked(cost, Fmt.money(spent))).accessibilityIdentifier("cost-spent")
                                MetricTile(label: "Ridden", value: Fmt.int(Int(cost.riddenKm.rounded())), unit: "km").accessibilityIdentifier("cost-ridden")
                            }
                        }
                    }
                    GroupSection(title: "Expenses") {
                        if expenses.isEmpty { ListRow(title: "Nothing yet", detail: "Services, tyres, insurance and repairs go here") }
                        ForEach(Array(expenses.enumerated()), id: \.element.persistentModelID) { i, e in
                            if i > 0 { RowDivider() }
                            Button { editing = ExpenseDraft(e) } label: { ExpenseRow(spend: e.spend, since: cost?.since) }
                                .buttonStyle(.plain)
                                .accessibilityHint("Opens it to change or delete")
                                .accessibilityIdentifier("expense-\(i)")
                        }
                    }
                    Button("Add an expense") { editing = ExpenseDraft(bikeKey: bike.bikes.active?.key) }
                        .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("expense-add")
                    CareNote(note(cost))
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
            .sheet(item: $editing) { ExpenseSheet(draft: $0, since: cost?.since) }
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !everyFill.isEmpty || !everyExpense.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    ShareLink(item: SpendingCSV(fills: everyFill, expenses: everyExpense, bikes: bike.bikes), preview: SharePreview("Fill-ups and expenses")) {
                        Image(systemName: "square.and.arrow.up").foregroundStyle(Pal.tx1)
                    }
                    .accessibilityLabel("Share your fill-ups and expenses as a spreadsheet")
                    .accessibilityIdentifier("cost-share")
                }
            }
        }
        // What was being typed was for the other bike.
        .onChange(of: bike.bikes.active?.key) { editing = nil }
        #if DEBUG
        .onAppear {
            guard let kind = LaunchArgs.value("-openExpense").flatMap(ExpenseKind.init(rawValue:)) else { return }
            editing = everyExpense.first { $0.kind == kind.rawValue }.map(ExpenseDraft.init) ?? ExpenseDraft(kind, bikeKey: bike.bikes.active?.key)
        }
        #endif
    }

    private func subtitle(_ cost: RunningCost?) -> String? {
        let parts = [bike.bikes.active?.name, cost.map { "since \($0.since.short(today: CalendarDay(.now)))" }].compactMap { $0 }
        let line = parts.joined(separator: " · ")
        return line.isEmpty ? nil : line.prefix(1).uppercased() + line.dropFirst()
    }

    private func note(_ cost: RunningCost?) -> String {
        if let cost, cost.riddenKm < RunningCost.minKm { return "One tank over a few kilometres gives a wild figure, so it waits." }
        return "Fuel comes from the fill-ups, up to the last full tank. Since then it's worked out from the bike's usual economy. "
            + "The distance comes from the bike's odometer, so rides without the phone count too. What the bike cost to buy is left out."
    }

    private func figure(_ cost: RunningCost?) -> some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            VStack(alignment: .leading, spacing: Space.s4) {
                Text("Cost per km").labelStyle()
                Reading(value: CostText.perKm(cost), font: TGFont.numL)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("cost-per-km")
            if let cost, cost.ready, let fuel = cost.fuel {
                SharesBar(parts: [(Int(fuel.rounded()), Pal.volt), (Int(cost.other.rounded()), Pal.tx1)])
                part("Fuel", Pal.volt, CostText.marked(cost, Fmt.paise(cost.perKm(fuel))), "cost-fuel")
                part("Everything else", Pal.tx1, Fmt.paise(cost.perKm(cost.other)), "cost-other")
            } else {
                Text(waits(cost)).font(TGFont.bodyS).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("cost-waits")
            }
        }
        .card()
    }

    private func waits(_ cost: RunningCost?) -> String {
        guard let cost else { return "Log a full tank with the bike connected, and the count starts there." }
        if cost.riddenKm < RunningCost.minKm {
            return "Shows after \(Upkeep.km(RunningCost.minKm)). You've ridden \(Upkeep.km(cost.riddenKm)) since the first \(cost.fromFirstFill ? "fill-up" : "full tank") you logged."
        }
        return "Fill the tank once more and log it, and Twistgrip knows what the fuel cost."
    }

    private func part(_ name: String, _ dot: Color, _ value: String, _ id: String) -> some View {
        HStack(spacing: Space.s8) {
            Circle().fill(dot).frame(width: 10, height: 10)
            Text(name).font(TGFont.body).foregroundStyle(Pal.tx1)
            Spacer(minLength: Space.s8)
            Text(value).font(TGFont.numS).monospacedDigit().foregroundStyle(Pal.tx1)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(id)
    }
}

enum CostText {
    /// "≈" when much of it is worked out.
    static func marked(_ cost: RunningCost, _ text: String) -> String { cost.estimated ? Fmt.about(text) : text }

    /// "₹ 4.48"; nil until there is enough to go by.
    static func perKm(_ cost: RunningCost?) -> String? {
        guard let cost, cost.ready, let spent = cost.spent else { return nil }
        return marked(cost, Fmt.paise(cost.perKm(spent)))
    }
}

/// The row on the Fuel page that opens the running costs.
struct RunningCostsRow: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    var body: some View {
        WithRunningCost { cost, _ in
            ListRow(title: "Running costs", detail: "Fuel, services, tyres and the rest") {
                let value = CostText.perKm(cost)
                HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                    Text(value ?? "–").font(TGFont.numS).monospacedDigit().foregroundStyle(value == nil ? Pal.tx4 : Pal.tx1)
                    if value != nil, !large { Text("/ km").font(TGFont.caption).foregroundStyle(Pal.tx3) }
                }
                .fixedSize()
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(value.map { "\($0) a kilometre" } ?? "No figure yet")
                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
            }
        }
    }
}

private struct ExpenseRow: View {
    let spend: Spend
    let since: CalendarDay?

    var body: some View {
        let today = CalendarDay(.now), insurance = spend.kind == .insurance
        // One paid before the count starts is kept and shown in full, and says that it isn't in the figure.
        let early = !insurance && since.map { spend.paid < $0 } ?? false
        let months = spend.months ?? Spend.usualMonths
        let detail = [spend.paid.short(today: today),
                      insurance ? "\(Fmt.money(spend.rupees)) for \(months) \(months == 1 ? "month" : "months")" : nil,
                      spend.note,
                      early ? since.map { "not counted, before \($0.short(today: today))" } : nil].compactMap { $0 }.joined(separator: " · ")
        ListRow(title: spend.kind.label, detail: detail) {
            Text(Fmt.money(insurance ? spend.counted(since: since, today: today).rupees : spend.rupees))
                .font(TGFont.numS).monospacedDigit().foregroundStyle(early ? Pal.tx3 : Pal.tx1).fixedSize()
        }
    }
}
