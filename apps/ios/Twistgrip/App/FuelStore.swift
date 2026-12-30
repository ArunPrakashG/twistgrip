import Foundation
import Observation
import SwiftData
import TwistgripRides

/// Which fuels the rider buys, what each costs, and the fill-ups. Every change to a fill-up goes through here, so the
/// price the rides are costed at stays in step. Prices are the rider's, whichever bike the fuel went into.
@MainActor
@Observable
final class FuelStore {
    private static let usualKey = "usualFuel", customKey = "customFuels", pricesKey = "fuelPrices"
    /// The one price there was before each fuel had its own.
    private static let onePriceKey = "fuelPrice"
    /// The active bike's own; see `Bikes.ownSettings`.
    static let baselineKey = "fuelBaseline"

    /// A fill-up typed in this long after one read off the gauge is the same one.
    private static let supersedes: TimeInterval = 2 * 3600
    /// One typed in this long before the gauge settled is the one it shows.
    private static let typedBefore: TimeInterval = 30 * 60

    private(set) var usual: String
    private(set) var custom: [String]
    /// The prices the rider set, and when.
    private var set: [String: [Double]]
    /// What a litre of the usual fuel costs, which is what rides are costed at.
    private(set) var now = FuelPrice.standard
    /// Goes up with every change to a fill-up, so a page that shows prices works them out again.
    private var revision = 0

    private let context: ModelContext
    private let defaults: UserDefaults

    init(context: ModelContext) {
        self.context = context
        var defaults = UserDefaults.standard
        if LaunchArgs.has("-uiPreview"), let apart = UserDefaults(suiteName: "preview") {
            apart.removePersistentDomain(forName: "preview")
            defaults = apart
        }
        self.defaults = defaults
        usual = defaults.string(forKey: Self.usualKey) ?? Fuels.e20
        custom = defaults.stringArray(forKey: Self.customKey) ?? []
        set = defaults.dictionary(forKey: Self.pricesKey) as? [String: [Double]] ?? [:]
        keepOnePrice()
        refresh()
    }

    var all: [String] { Fuels.builtIn + custom }

    // MARK: Prices

    /// What `fuel` cost last: the newer of its last fill-up with a price and the price set for it. Nil with neither.
    /// `fill` is left out, for the sheet that is changing it.
    func price(of fuel: String, besides fill: FillUp? = nil) -> FuelPrice? {
        _ = revision
        var priced = FetchDescriptor<FillUp>(predicate: #Predicate { $0.fuel == fuel && $0.pricePerLitre > 0 }, sortBy: [SortDescriptor(\.date, order: .reverse)])
        priced.fetchLimit = 2
        let paid = ((try? context.fetch(priced)) ?? []).first { $0 !== fill }
        let typed = set[fuel].flatMap { $0.count == 2 ? FuelPrice(perLitre: $0[0], at: Date(timeIntervalSince1970: $0[1]), source: .rider) : nil }
        return FuelPrice.last(set: typed, paid: paid.map { FuelPrice(perLitre: $0.pricePerLitre, at: $0.date, source: .fillUp) })
    }

    func setPrice(_ perLitre: Double, of fuel: String) {
        guard price(of: fuel)?.perLitre != perLitre else { return }
        set[fuel] = [perLitre, Date.now.timeIntervalSince1970]
        defaults.set(set, forKey: Self.pricesKey)
        refresh()
    }

    func setUsual(_ fuel: String) {
        usual = fuel
        defaults.set(fuel, forKey: Self.usualKey)
        refresh()
    }

    /// The fuel a typed name means, added to the list if it's new. Nil when it was blank.
    func add(named typed: String) -> String? {
        guard let fuel = Fuels.named(typed, in: all) else { return nil }
        if !all.contains(fuel) {
            custom.append(fuel)
            defaults.set(custom, forKey: Self.customKey)
        }
        return fuel
    }

    /// Works the price out again. Call it after fill-ups change anywhere but here.
    func refresh() {
        revision += 1
        let last = price(of: usual) ?? .standard
        if last != now { now = last }
    }

    private func keepOnePrice() {
        let old = defaults.double(forKey: Self.onePriceKey)
        guard old > 0 else { return }
        // A fill-up wrote it too. Only one that differs from the last fill-up's was set by hand.
        if set[Fuels.e20] == nil, FuelPrice.believable.contains(old), price(of: Fuels.e20)?.perLitre != old {
            set[Fuels.e20] = [old, Date.now.timeIntervalSince1970]
            defaults.set(set, forKey: Self.pricesKey)
        }
        defaults.removeObject(forKey: Self.onePriceKey)
    }

    // MARK: Fill-ups

    /// Logs a fill-up the rider typed in. It replaces one read off the gauge a moment ago, and keeps what the gauge
    /// read. With two of those, nobody knows which the litres are for.
    func log(_ fill: FillUp) {
        let from = fill.date.addingTimeInterval(-Self.supersedes), to = fill.date
        let seen = near(from, to, bike: fill.bikeKey).filter(\.auto)
        if seen.count == 1 { (fill.fromPct, fill.toPct) = (seen[0].fromPct, seen[0].toPct) }
        for s in seen { context.delete(s) }
        context.insert(fill)
        save()
    }

    func remove(_ fill: FillUp) {
        context.delete(fill)
        save()
    }

    func save() {
        try? context.save()
        refresh()
    }

    /// The gauge of the active bike jumped: a fill-up nobody has logged, unless the rider just did.
    func noticed(_ j: FuelBaseline.Jump, odoKm: Double?, bikeKey: String?) {
        let at = Date(timeIntervalSince1970: Double(j.atMs) / 1000)
        if let typed = near(at.addingTimeInterval(-Self.typedBefore), at, bike: bikeKey).last(where: { !$0.auto }) {
            if typed.fromPct == nil { (typed.fromPct, typed.toPct) = (j.fromPct, j.toPct) }
        } else {
            // A price nobody paid is no price.
            let fill = FillUp(date: at, litres: j.litres(perPoint: Tank.litres / 100), pricePerLitre: now.source == .standard ? 0 : now.perLitre,
                              odoKm: odoKm, fullTank: j.full)
            fill.auto = true
            fill.fuel = usual
            (fill.fromPct, fill.toPct) = (j.fromPct, j.toPct)
            fill.bikeKey = bikeKey
            context.insert(fill)
        }
        save()
    }

    /// Takes a level the gauge has held, and keeps it to compare the next one with.
    func settled(_ s: FuelJump.Settled, odoKm: Double?, bikeKey: String?) {
        var kept = defaults.data(forKey: Self.baselineKey).flatMap { try? JSONDecoder().decode(FuelBaseline.self, from: $0) } ?? FuelBaseline()
        let jump = kept.take(s)
        if let d = try? JSONEncoder().encode(kept) { defaults.set(d, forKey: Self.baselineKey) }
        if let jump { noticed(jump, odoKm: odoKm, bikeKey: bikeKey) }
    }

    /// One bike's fill-ups between two moments, oldest first.
    private func near(_ from: Date, _ to: Date, bike: String?) -> [FillUp] {
        let found = try? context.fetch(FetchDescriptor<FillUp>(predicate: #Predicate { $0.date >= from && $0.date <= to }, sortBy: [SortDescriptor(\.date)]))
        return (found ?? []).filter { $0.bikeKey == nil || $0.bikeKey == bike }
    }
}

enum FuelText {
    static func day(_ d: Date) -> String { d.formatted(.dateTime.day().month(.abbreviated)) }

    /// Finishes "at ₹ 103.10 a litre, …".
    static func source(_ p: FuelPrice) -> String {
        switch p.source {
        case .fillUp: "your fill-up on \(day(p.at))"
        case .rider: "your price from \(day(p.at))"
        case .standard: "\(FuelPrice.standardPlace)'s on \(day(p.at)); set yours in Fuel prices"
        }
    }

    /// Under a figure for what riding cost.
    static func costedAt(_ p: FuelPrice) -> String { "Fuel costed at \(Fmt.paise(p.perLitre)) a litre, \(source(p))." }

    /// "6.0", "6.72": to the hundredth, without a last nought.
    static func litres(_ v: Double) -> String {
        let s = String(format: "%.2f", v)
        return s.hasSuffix("0") ? String(s.dropLast()) : s
    }
}
