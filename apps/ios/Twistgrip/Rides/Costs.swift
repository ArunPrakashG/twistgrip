import CoreTransferable
import SwiftData
import SwiftUI
import TwistgripRides

/// Gives a page the active bike's running cost and its expenses, the newest first, and keeps them up to date.
struct WithRunningCost<Content: View>: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @Query(sort: \FillUp.date, order: .reverse) private var fills: [FillUp]
    @Query(sort: \Expense.paidDay, order: .reverse) private var expenses: [Expense]
    @Environment(FuelStore.self) private var fuels
    /// What the gauge says the bike returns, for one whose fill-ups don't.
    @State private var gauge: Double?
    @ViewBuilder let content: (RunningCost?, [Expense]) -> Content

    var body: some View {
        let mine = fills.filter { bike.bikes.own($0.bikeKey) }, paid = expenses.filter { bike.bikes.own($0.bikeKey) }
        let pump = PumpMileage.kmPerLitre(mine.map(\.pumped))
        let cost = RunningCost(fills: mine.map(\.burn), spends: paid.map(\.spend), odoKm: bike.upkeep.odo?.km, kmPerLitre: pump ?? gauge,
                               perLitre: fuels.now.perLitre, today: CalendarDay(.now))
        content(cost, paid)
            .task(id: "\(recorder.current == nil)-\(bike.bikes.active?.key ?? "")-\(pump == nil)-\(mine.isEmpty)") {
                // Reads the samples of every ride not read before, so only when the figure hangs on it. No query for the
                // rides here: one would redraw this ten times a second while a ride records.
                guard pump == nil, !mine.isEmpty else { return }
                let store = context.container, recording = recorder.current?.persistentModelID, key = bike.bikes.active?.key
                let read = await Task.detached { RideFuel.kmPerLitre(bike: key, except: recording, store: store) }.value
                if !Task.isCancelled { gauge = read }
            }
    }
}

extension RideFuel {
    /// No road bike gets near this; a figure above it is the gauge lagging behind the ride.
    private static let believable = 70.0

    /// The bike's economy by the gauge over its whole logbook, or nil until the gauge has dropped enough to say.
    nonisolated static func kmPerLitre(bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> Double? {
        let used = used(bike: bike, except: recording, store: store), points = used.values.reduce(0, +)
        guard points >= 3 else { return nil }
        let context = ModelContext(store)
        let km = used.keys.reduce(0.0) { $0 + ((context.model(for: $1) as? Ride)?.distanceKm ?? 0) }
        let each = km / (Tank.litres * Double(points) / 100)
        return each > 0 && each <= believable ? each : nil
    }
}

/// Every fill-up and expense on the phone as CSV, the same columns as Android's.
struct SpendingCSV: Transferable {
    let text: String

    @MainActor
    init(fills: [FillUp], expenses: [Expense], bikes: Bikes) {
        let names = Dictionary(bikes.all.map { ($0.key, $0.name) }, uniquingKeysWith: { first, _ in first })
        func name(_ key: String?) -> String { key.flatMap { names[$0] } ?? "" }
        text = SpendingFile.csv(fills: fills.map { (name($0.bikeKey), $0.burn) }, spends: expenses.reversed().map { (name($0.bikeKey), $0.spend) })
    }

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .commaSeparatedText) { try RideRows.file(SpendingFile.name, $0.text) }
    }
}

#if DEBUG
/// Three months of invented fill-ups and expenses to look at in the simulator: `-uiPreview -previewCosts`, or
/// `-previewCosts early` for a bike that hasn't gone far enough yet, or `long` for sixty repairs more. The newest fill-up is `DemoHistory`'s.
enum DemoCosts {
    static func seed(into context: ModelContext, now: Date = .now) {
        guard LaunchArgs.has("-previewCosts") else { return }
        let today = CalendarDay(now)
        func fill(_ daysAgo: Int, _ odo: Double, _ litres: Double) {
            context.insert(FillUp(date: today.adding(-daysAgo).at(hour: 9), litres: litres, pricePerLitre: 103.1, odoKm: odo, fullTank: true))
        }
        if LaunchArgs.value("-previewCosts") == "early" { fill(10, 12_081, 8.2) } else {
            for i in 0..<13 { fill(86 - i * 6, 7_991 + Double(i) * 320, i % 2 == 0 ? 9.8 : 10.3) }
            for s in [Spend(kind: .service, rupees: 2_350, paid: today.adding(-17), note: "First service"),
                      Spend(kind: .insurance, rupees: 3_650, paid: today.adding(-57), starts: today.adding(-86), months: 12),
                      Spend(kind: .other, rupees: 640, paid: today.adding(-72), note: "Chain cleaner and lube"),
                      Spend(kind: .tyres, rupees: 9_000, paid: today.adding(-120))] { context.insert(Expense(s, bikeKey: nil)) }
        }
        if LaunchArgs.value("-previewCosts") == "long" {
            for i in 0..<60 {
                context.insert(Expense(Spend(kind: .repairs, rupees: 100 + Double(i), paid: today.adding(-i),
                                             note: "Repair \(i + 1), with a note that is far too long to fit on its line of the page"), bikeKey: nil))
            }
        }
        try? context.save()
    }

    /// `-previewFillUp` for one just noticed in the gauge, `-previewFuels` for a few tanks of another fuel.
    @MainActor
    static func seedFuels(_ fuels: FuelStore, bike: String?, now: Date = .now) {
        if LaunchArgs.has("-previewFuels") {
            let today = CalendarDay(now)
            for i in 0..<4 {
                let f = FillUp(date: today.adding(i - 4).at(hour: 9), litres: 9.4, pricePerLitre: 118.5, odoKm: 12_501 + Double(i) * 312, fullTank: true)
                f.fuel = "XP95"
                fuels.log(f)
            }
            if let own = fuels.add(named: "Power 99") { fuels.setPrice(121, of: own) }
        }
        if LaunchArgs.has("-previewFillUp") {
            fuels.noticed(.init(fromPct: 29, toPct: 83, atMs: Int64(now.timeIntervalSince1970 - 20 * 60) * 1000), odoKm: 12_410, bikeKey: bike)
        }
    }
}
#endif
