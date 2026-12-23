import Foundation

/// 5A 11 byte 2: one bit per faulty sensor. Only bit 5 is known, the side-stand sensor; the rest show as a code.
/// Mirrors `SensorFaults.kt`.
public enum SensorFaults {
    public static let sideStand = 0x20

    public static func hasSideStand(_ byte: Int) -> Bool { byte > 0 && byte & sideStand != 0 }

    /// The bits without a name, as a code; 0 when there are none.
    public static func code(_ byte: Int) -> Int { byte > 0 ? byte & ~sideStand : 0 }

    /// "side-stand sensor", "code 4", or "side-stand sensor, code 4".
    public static func words(_ byte: Int) -> String {
        [hasSideStand(byte) ? "side-stand sensor" : nil, code(byte) != 0 ? "code \(code(byte))" : nil]
            .compactMap { $0 }.joined(separator: ", ")
    }
}
