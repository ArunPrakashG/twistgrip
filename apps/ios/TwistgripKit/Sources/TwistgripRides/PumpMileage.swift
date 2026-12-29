import Foundation

/// Mileage from the pump's own litres, from one full tank to the next. The same sums as Android's `FuelMath`.
public enum PumpMileage {
    public struct Fill: Sendable {
        public let date: Date
        public let litres: Double
        public let odoKm: Double?
        public let full: Bool
        public init(date: Date, litres: Double, odoKm: Double?, full: Bool) {
            self.date = date; self.litres = litres; self.odoKm = odoKm; self.full = full
        }
    }

    /// One bike's kilometres a litre over every stretch between two full tanks with a known odometer, or nil before
    /// there is one. A full tank without an odometer can't end a stretch, but its litres count towards the next.
    public static func kmPerLitre(_ fills: [Fill]) -> Double? {
        var from: Double?
        var litres = 0.0, km = 0.0, burned = 0.0
        for f in fills.sorted(by: { $0.date < $1.date }) {
            litres += f.litres
            guard f.full, let odo = f.odoKm else { continue }
            if let from, odo > from, litres > 0 { km += odo - from; burned += litres }
            from = odo
            litres = 0
        }
        return burned > 0 ? km / burned : nil
    }
}
