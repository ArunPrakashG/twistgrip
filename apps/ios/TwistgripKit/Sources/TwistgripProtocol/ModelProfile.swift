import Foundation

/// What differs between bikes that share the cluster's Bluetooth service (docs/MODELS.md). Mirrors `ModelProfile.kt`.
public struct ModelProfile: Hashable, Sendable, Identifiable {
    public enum StatusLayout: Sendable { case callStateAt15, noCallState, callStateAt18 }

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
    /// The RTR 310's tyre-pressure word is 0.1 psi; the other Apaches send kPa.
    public var tpmsKPa = false
    public var premiumRideModes = true
    public var gears = 6
    public var statusLayout: StatusLayout = .callStateAt15
    /// The bits of 5A 10 byte 11 that are all set when the voice button is pressed.
    public var voiceMask = 0x04
    public var frames: Frames = .apache

    public enum Frames: Sendable {
        /// Battery, indicators and engine temperature in 5A 11.
        case apache
        /// The Ronin's: indicators among the tell-tales, battery and engine temperature in 5A 18, throttle in half percents.
        case ronin
    }
}

public enum Models {
    public static let rtr310 = ModelProfile(id: "rtr310", name: "Apache RTR 310", shortName: "RTR 310", key: 0xEA, support: .verified, voiceMask: 0x05)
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

    public static let `default` = rtr310
    public static let all = [rtr310, rr310, rtr160180, apacheNewer, apacheN597, ronin]

    /// The profile for a saved id; an unknown or missing id means the RTR 310.
    public static func byID(_ id: String?) -> ModelProfile { all.first { $0.id == id } ?? rtr310 }
}
