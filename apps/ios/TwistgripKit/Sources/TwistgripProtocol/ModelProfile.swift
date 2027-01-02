import Foundation

/// What differs between bikes that share the cluster's Bluetooth service (docs/MODELS.md). Mirrors `ModelProfile.kt`.
public struct ModelProfile: Hashable, Sendable, Identifiable {
    public enum StatusLayout: Sendable {
        case callStateAt15, noCallState, callStateAt18
        /// No call state, with the outside temperature in byte 4 (Jupiter and Ntorq).
        case scooter
        /// The same with the Zest's own overspeed limit.
        case zest

        var overspeed: UInt8 { self == .zest ? 70 : 120 }
    }

    public enum Support: Sendable {
        /// Ridden with the app.
        case verified
        /// Follows TVS's own app for the bike; nobody has ridden it with Twistgrip.
        case untested
        /// Differs from the verified frame layout; waiting on a capture from the bike.
        case needsCapture

        public var label: String {
            switch self {
            case .verified: return "Tested on a real bike"
            case .untested: return "Not tested on a real bike yet"
            case .needsCapture: return "Needs a capture"
            }
        }
    }

    public let id: String
    public let name: String
    public let shortName: String
    /// XOR key for bytes 2..18 on the wire.
    public let key: UInt8
    public let support: Support
    /// Whether the phone may send anything beyond the keep-alive: the rider's name and turns. Those frames are only
    /// known to be right for the bike they were captured on.
    public var clusterFeatures = false
    /// The RTR 310's tyre-pressure word is 0.1 psi; the other Apaches send kPa.
    public var tpmsKPa = false
    public var premiumRideModes = true
    public var gears = 6
    public var statusLayout: StatusLayout = .callStateAt15
    /// The bits of 5A 10 byte 11 that are all set when the voice button is pressed.
    public var voiceMask = 0x04
    public var frames: Frames = .apache
    /// How many bars a full tank is, on a scooter that sends fuel as bars. 0 when the fuel is a percentage.
    public var fuelBars = 0
    /// 5A 11 byte 6 is the battery in 0.1 V, on the scooters that have it there as well as in 5A 18.
    public var batteryInStatus = false

    /// Sends fuel as bars: no percentage, litres or range can be worked out from it.
    public var sendsBars: Bool { fuelBars > 0 }
    /// Has a gearbox the rider shifts.
    public var hasGears: Bool { gears > 0 }

    public enum Frames: Sendable {
        /// Battery, indicators and engine temperature in 5A 11.
        case apache
        /// The Ronin's: indicators among the tell-tales, battery and engine temperature in 5A 18, throttle in half percents.
        case ronin
        /// The scooters': fuel as bars, revs over the checksum's place, battery in 5A 18.
        case scooter
    }
}

public enum Models {
    public static let rtr310 = ModelProfile(id: "rtr310", name: "Apache RTR 310", shortName: "RTR 310", key: 0xEA, support: .verified, clusterFeatures: true, voiceMask: 0x05)
    public static let rr310 = ModelProfile(id: "rr310", name: "Apache RR 310", shortName: "RR 310", key: 0xEA, support: .untested, voiceMask: 0x05)
    public static let rtr160180 = ModelProfile(id: "rtr160-180", name: "Apache RTR 160 and RTR 180", shortName: "RTR 160/180",
                                               key: 0xEB, support: .untested, tpmsKPa: true, premiumRideModes: false,
                                               statusLayout: .noCallState)
    public static let apacheNewer = ModelProfile(id: "apache-newer", name: "Newer Apache models", shortName: "Apache",
                                                 key: 0xEA, support: .untested, tpmsKPa: true, premiumRideModes: false,
                                                 gears: 5, statusLayout: .callStateAt18)
    public static let apacheN597 = ModelProfile(id: "apache-n597", name: "Apache N597", shortName: "N597",
                                                key: 0xEA, support: .untested, tpmsKPa: true, premiumRideModes: false,
                                                gears: 6, statusLayout: .callStateAt18)

    /// Nearly the Apache frames with key 0xEB. It sends no tyre pressure.
    public static let ronin = ModelProfile(id: "ronin", name: "Ronin", shortName: "Ronin", key: 0xEB, support: .untested,
                                           premiumRideModes: false, gears: 5, statusLayout: .noCallState, frames: .ronin)

    // The scooters send in the clear, so their key is 0.
    public static let jupiter = ModelProfile(id: "jupiter", name: "Jupiter", shortName: "Jupiter", key: 0, support: .untested,
                                             premiumRideModes: false, gears: 0, statusLayout: .scooter, frames: .scooter, fuelBars: 6)
    public static let zest = ModelProfile(id: "zest", name: "Zest", shortName: "Zest", key: 0, support: .untested,
                                          premiumRideModes: false, gears: 0, statusLayout: .zest, frames: .scooter, fuelBars: 6)
    /// The Ntorqs with the newer cluster. The first ones use other Bluetooth and aren't covered.
    public static let ntorq = ModelProfile(id: "ntorq", name: "Newer Ntorq 125", shortName: "Ntorq", key: 0, support: .untested,
                                           premiumRideModes: false, gears: 0, statusLayout: .scooter, frames: .scooter, fuelBars: 6,
                                           batteryInStatus: true)

    public static let `default` = rtr310
    public static let all = [rtr310, rr310, rtr160180, apacheNewer, apacheN597, ronin, jupiter, zest, ntorq]

    /// The profile for a saved id; an unknown or missing id means the RTR 310.
    public static func byID(_ id: String?) -> ModelProfile { all.first { $0.id == id } ?? rtr310 }
}
