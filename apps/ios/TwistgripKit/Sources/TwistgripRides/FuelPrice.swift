import Foundation

/// The fuels a rider picks from: the pump's three, and any they named themselves. Kept as Android keeps them.
public enum Fuels {
    public static let e20 = "E20"
    public static let builtIn = [e20, "XP95", "XP100"]
    public static let maxName = 16

    public static func label(_ fuel: String) -> String { fuel == e20 ? "E20 petrol" : fuel }

    /// The fuel meant by a name the rider typed: one of `all` when it is there already, else the new name. Nil when blank.
    public static func named(_ typed: String, in all: [String]) -> String? {
        let name = String(typed.replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces).prefix(maxName))
            .trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return nil }
        return all.first { $0.lowercased() == name.lowercased() || label($0).lowercased() == name.lowercased() } ?? name
    }
}

/// What a litre of a fuel costs, and who said so. Rides are costed at the usual fuel's, so one tank of a premium fuel
/// doesn't reprice the logbook. The same rules as Android's `FuelPrice`.
public struct FuelPrice: Equatable, Sendable {
    public enum Source: Sendable { case fillUp, rider, standard }

    public let perLitre: Double
    public let at: Date
    public let source: Source

    public init(perLitre: Double, at: Date, source: Source) {
        self.perLitre = perLitre; self.at = at; self.source = source
    }

    /// Bengaluru's, until the rider gives one: India has no free fuel price feed, and the pump price differs by city.
    public static let standard = FuelPrice(perLitre: 111.68, at: Date(timeIntervalSince1970: 1_792_348_200), source: .standard)
    public static let standardPlace = "Bengaluru"
    /// Anything outside this is a slip of the finger.
    public static let believable = 40.0...250.0

    /// A price as typed, or nil when it can't be one.
    public static func typed(_ text: String) -> Double? {
        Double(text.replacingOccurrences(of: ",", with: ".")).flatMap { believable.contains($0) ? $0 : nil }
    }

    /// The newer of the price the rider set for a fuel and what its last fill-up cost. Nil with neither.
    public static func last(set: FuelPrice?, paid: FuelPrice?) -> FuelPrice? {
        guard let set, let paid else { return set ?? paid }
        return paid.at > set.at ? paid : set
    }
}
