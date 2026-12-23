import Foundation
import TwistgripProtocol

/// Fuel and range as last read with the bike upright. On the side stand the sender reads several points high, so those
/// readings are left out. The same rule as Android's `Live.uprightFuelPct`.
public struct UprightFuel: Equatable, Sendable {
    public private(set) var pct: Int?
    public private(set) var rangeKm: Int?
    /// False while the reading came before the bike had said whether its stand is down.
    private var sure = false

    public init() {}

    public mutating func push(_ t: Telemetry) {
        let stand = t.value(Field.sideStandDown)
        if stand != 1 {
            sure = stand != nil
            if let p = t.value(Field.fuelPct) { pct = p }
            if let r = t.value(Field.rangeKm) { rangeKm = r }
        } else if !sure {
            // The bike was on its stand all along: what came before it said so was a stand reading.
            pct = nil
            rangeKm = nil
            sure = true
        }
    }
}
