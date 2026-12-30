import Foundation

/// Mileage from the pump's own litres, from one full tank to the next. The same sums as Android's `FuelMath`.
public enum PumpMileage {
    public struct Fill: Sendable {
        public let date: Date
        public let litres: Double
        public let odoKm: Double?
        public let full: Bool
        public let fuel: String
        /// The litres were read off the gauge, not the pump.
        public let auto: Bool
        public init(date: Date, litres: Double, odoKm: Double?, full: Bool, fuel: String = Fuels.e20, auto: Bool = false) {
            self.date = date; self.litres = litres; self.odoKm = odoKm; self.full = full; self.fuel = fuel; self.auto = auto
        }
    }

    /// From one full tank to the next, both with a known odometer: `km` on every litre that went in after the first.
    public struct Leg: Equatable, Sendable {
        /// The fill-up it ends at, and how many it took.
        public let end: Date
        public let fills: Int
        public let km: Double
        public let kmPerLitre: Double
        /// What those kilometres burned, or nil when more than one fuel went in.
        public let fuel: String?
        /// Every litre came from a pump, and none was read off the gauge.
        public let measured: Bool
    }

    /// Every leg in one bike's fill-ups. A full tank without an odometer can't end a leg, but its litres were burned all
    /// the same, so they count towards the next that can.
    public static func legs(_ fills: [Fill]) -> [Leg] {
        var out: [Leg] = []
        var from: Double?
        var litres = 0.0, count = 0, measured = true
        var burned: Set<String> = []
        for f in fills.sorted(by: { $0.date < $1.date }) {
            litres += f.litres
            count += 1
            if f.auto { measured = false }
            if f.full, let odo = f.odoKm {
                if let from, odo > from, litres > 0 {
                    out.append(Leg(end: f.date, fills: count, km: odo - from, kmPerLitre: (odo - from) / litres,
                                   fuel: burned.count == 1 ? burned.first : nil, measured: measured))
                }
                from = odo
                litres = 0
                count = 0
                measured = true
                burned = []
            }
            // What went in now is burned from here on.
            burned.insert(f.fuel)
        }
        return out
    }

    public static func average(_ legs: [Leg]) -> Double? {
        legs.isEmpty ? nil : legs.reduce(0) { $0 + $1.km } / legs.reduce(0) { $0 + $1.km / $1.kmPerLitre }
    }

    /// One bike's kilometres a litre over every leg the pump measured, or nil before there is one.
    public static func kmPerLitre(_ fills: [Fill]) -> Double? { average(legs(fills).filter(\.measured)) }

    /// How far each fuel took the bike on tanks of nothing else, for the ones with `minTanks` or more. In the order the
    /// fuels were first burned.
    public struct ByFuel: Equatable, Sendable {
        public let fuel: String
        public let tanks: Int
        public let km: Double
        public let kmPerLitre: Double
    }

    static let minTanks = 2

    public static func byFuel(_ legs: [Leg]) -> [ByFuel] {
        var order: [String] = [], each: [String: [Leg]] = [:]
        for l in legs {
            guard let fuel = l.fuel else { continue }
            if each[fuel] == nil { order.append(fuel) }
            each[fuel, default: []].append(l)
        }
        return order.compactMap { fuel in
            guard let own = each[fuel], own.count >= minTanks, let kmpl = average(own) else { return nil }
            return ByFuel(fuel: fuel, tanks: own.count, km: own.reduce(0) { $0 + $1.km }, kmPerLitre: kmpl)
        }
    }
}
