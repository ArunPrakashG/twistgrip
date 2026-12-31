import Foundation
import Observation
import SwiftData
import TwistgripProtocol

/// The rider's bikes. One of them is active: the one connected, else the last one connected or picked. Every screen
/// shows the active bike's rides, fill-ups, alerts and settings. The same rules as Android's `Bikes`.
@MainActor
@Observable
final class Bikes {
    /// The bike the app moved to by itself, until the Garage has said so.
    struct Switched: Equatable { let name: String, at: Date }

    /// Oldest first.
    private(set) var all: [Bike] = []
    private(set) var active: Bike?
    private(set) var switched: Switched?

    private let context: ModelContext
    private let defaults = UserDefaults.standard
    private static let activeKey = "activeBike"
    /// Kept for each bike by itself. The active bike's sit under these plain names, where the screens and rules read
    /// them; the others' wait under the name and the bike's key.
    private static let ownSettings = [EngineTemp.prefKey, AlertPrefs.tyreLowPsi, AlertPrefs.lowFuelPct, AlertPrefs.lowFuelBars, AlertPrefs.clusterLimit, TyreMemory.key,
                                       UpkeepStore.key, UpkeepStore.odoKey, FuelStore.baselineKey, LaunchStore.key, BikeLooks.key]

    init(context: ModelContext) {
        self.context = context
        load()
        if all.isEmpty { fromBeforeBikes() }
        let kept = defaults.string(forKey: Self.activeKey)
        active = all.first { $0.key == kept } ?? all.last { $0.paired } ?? all.last
        if let active { defaults.set(active.key, forKey: Self.activeKey) }
        claim()
    }

    var paired: [Bike] { all.filter(\.paired) }
    /// The bikes to pick from: the paired ones, and the active one, which stays in view when it's the last.
    var shown: [Bike] { all.filter { $0.paired || $0 === active } }

    /// What Bluetooth needs to know about each bike it has met.
    var profiles: [UUID: ModelProfile] {
        Dictionary(all.compactMap { b in b.peripheral.map { ($0, b.model) } }, uniquingKeysWith: { _, last in last })
    }
    var pairedIDs: Set<UUID> { Set(paired.compactMap(\.peripheral)) }

    static func defaultName(_ model: ModelProfile) -> String { "My \(model.shortName)" }

    /// A ride, fill-up or alert of the active bike. One with no bike (the demo's) belongs to all.
    func own(_ key: String?) -> Bool { key == nil || key == active?.key }

    func model(of key: String?) -> ModelProfile { (all.first { $0.key == key } ?? active)?.model ?? Models.default }

    // MARK: Changes

    /// The link reached the bike with this Bluetooth identifier. `new` is what the rider typed when adding one;
    /// `fresh` says they had just asked to pair.
    func reached(_ id: UUID, fresh: Bool, new: (name: String, model: ModelProfile)?, model: ModelProfile) {
        let known = all.first { $0.peripheral == id }
        let bike: Bike
        if let known {
            bike = known
        } else if fresh, new == nil, let a = active, !a.paired {
            bike = a                        // the bike they forgot, or its rides from before any pairing
            bike.peripheral = id
        } else {
            bike = Bike(name: Self.defaultName(new?.model ?? model), modelID: (new?.model ?? model).id, peripheral: id)
            context.insert(bike)
        }
        if let new {
            bike.modelID = new.model.id
            bike.name = new.name.isEmpty ? Self.defaultName(new.model) : new.name
        }
        bike.paired = true
        bike.lastOn = .now
        load()
        let moved = active != nil && active !== bike
        activate(bike)
        if moved, !fresh { switched = Switched(name: bike.name, at: .now) }
    }

    /// The connected bike went off just now.
    func wentOff() {
        active?.lastOn = .now
        try? context.save()
    }

    func pick(_ bike: Bike) {
        switched = nil
        activate(bike)
    }

    func rename(_ bike: Bike, _ name: String) {
        let n = name.trimmingCharacters(in: .whitespaces)
        bike.name = n.isEmpty ? Self.defaultName(bike.model) : n
        try? context.save()
    }

    func setModel(_ model: ModelProfile) {
        guard let active, active.modelID != model.id else { return }
        if active.name == Self.defaultName(active.model) { active.name = Self.defaultName(model) }
        active.modelID = model.id
        try? context.save()
    }

    /// Stops pairing with the active bike. Its rides stay; with another paired bike to move to, they're out of sight
    /// until it is paired again.
    func forgetActive() {
        guard let bike = active else { return }
        bike.paired = false
        try? context.save()
        if let next = nextAfterForgetting { activate(next) }
    }

    var nextAfterForgetting: Bike? {
        paired.filter { $0 !== active }.max { ($0.lastOn ?? $0.addedAt) < ($1.lastOn ?? $1.addedAt) }
    }

    func saidSwitched() { switched = nil }

    // MARK: Inside

    private func activate(_ bike: Bike) {
        if let old = active, old !== bike {
            for k in Self.ownSettings {
                defaults.set(defaults.object(forKey: k), forKey: "\(k).\(old.key)")
                defaults.set(defaults.object(forKey: "\(k).\(bike.key)"), forKey: k)
            }
        }
        let first = active == nil
        active = bike
        defaults.set(bike.key, forKey: Self.activeKey)
        if first { claim() }
        try? context.save()
    }

    private func load() {
        all = (try? context.fetch(FetchDescriptor<Bike>(sortBy: [SortDescriptor(\.addedAt)]))) ?? []
    }

    /// A rider from before bikes were kept gets theirs made from the pairing, or from the rides they have.
    private func fromBeforeBikes() {
        guard !LaunchArgs.has("-uiPreview") else { return }
        let id = defaults.string(forKey: "bikeID").flatMap(UUID.init(uuidString:))
        var first = FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo }, sortBy: [SortDescriptor(\.start)])
        first.fetchLimit = 1
        let ride = try? context.fetch(first).first
        guard id != nil || ride != nil || ((try? context.fetchCount(FetchDescriptor<FillUp>())) ?? 0) > 0 else { return }
        let model = Models.byID(defaults.string(forKey: Prefs.modelID))
        let bike = Bike(name: Self.defaultName(model), modelID: model.id, peripheral: id)
        bike.paired = id != nil
        bike.addedAt = ride?.start ?? .now
        context.insert(bike)
        guard (try? context.save()) != nil else { return }
        defaults.removeObject(forKey: "bikeID")
        load()
    }

    /// What was kept before there was a bike is the first bike's.
    private func claim() {
        guard let key = active?.key else { return }
        for r in (try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.bikeKey == nil && !$0.demo }))) ?? [] { r.bikeKey = key }
        for a in (try? context.fetch(FetchDescriptor<AlertEvent>(predicate: #Predicate { $0.bikeKey == nil && !$0.demo }))) ?? [] { a.bikeKey = key }
        for f in (try? context.fetch(FetchDescriptor<FillUp>(predicate: #Predicate { $0.bikeKey == nil }))) ?? [] { f.bikeKey = key }
        for e in (try? context.fetch(FetchDescriptor<Expense>(predicate: #Predicate { $0.bikeKey == nil }))) ?? [] { e.bikeKey = key }
        for t in (try? context.fetch(FetchDescriptor<LongTrip>(predicate: #Predicate { $0.bikeKey == nil }))) ?? [] { t.bikeKey = key }
        if context.hasChanges { try? context.save() }
    }

    #if DEBUG
    /// Three bikes to look at in the simulator, which has no Bluetooth to pair one with: `-previewBikes`. The first is a
    /// scooter with `-previewScooter`.
    func preview(switched: Bool, scooter: Bool) {
        let cal = Calendar.current, now = Date()
        let rows: [(String, ModelProfile, Date?)] = [
            scooter ? ("My Jupiter", Models.jupiter, now) : ("My RTR 310", Models.rtr310, cal.date(bySettingHour: 0, minute: 5, second: 0, of: now)),
            ("Amma's Ronin", Models.ronin, cal.date(byAdding: .day, value: -3, to: now)),
            ("Old RTR 180", Models.rtr160180, cal.date(byAdding: .day, value: -56, to: now)),
        ]
        for (i, (name, model, on)) in rows.enumerated() {
            let b = Bike(name: name, modelID: model.id, peripheral: nil)
            b.addedAt = now.addingTimeInterval(Double(i - 100))
            b.lastOn = on
            context.insert(b)
        }
        try? context.save()
        load()
        active = all.first
        if switched { self.switched = Switched(name: all[0].name, at: now) }
    }
    #endif
}

extension Bike {
    var model: ModelProfile { Models.byID(modelID) }

    /// "last on today 8:12 AM", "last on Sunday", "last on 3 Nov".
    var lastOnText: String {
        guard let at = lastOn else { return paired ? "not connected yet" : "not paired" }
        let cal = Calendar.current
        if cal.isDateInToday(at) { return "last on today \(at.formatted(date: .omitted, time: .shortened))" }
        if cal.isDateInYesterday(at) { return "last on yesterday" }
        if Date().timeIntervalSince(at) < 6 * 86_400 { return "last on \(at.formatted(.dateTime.weekday(.wide)))" }
        return "last on \(at.formatted(.dateTime.day().month(.abbreviated)))"
    }
}
