import Foundation

/// Display frames the phone may send besides the keep-alive (docs/RTR310-BLE-PROTOCOL.md §5). Mirrors part of
/// `ClusterFrames.kt`. Twistgrip writes only the 5B 4A keep-alive and display frames: frames that change the bike's
/// stored settings (5A F1, 5B 73, 9A F1) are deliberately absent, and must stay absent.
public enum ClusterFrames {
    public static let idRiderName: UInt8 = 0x52
    public static let idNav: UInt8 = 0x4E

    /// The only frames the iPhone app may write: the keep-alive, the rider's name and the next turn.
    public static func mayWrite(_ plain: [UInt8]) -> Bool {
        guard plain.count == Frame.size else { return false }
        return plain[0] == Frame.startCluster && (plain[1] == Frame.idPhoneStatus || plain[1] == idRiderName)
            || plain[0] == Frame.startBike && plain[1] == idNav
    }

    /// Longest text the cluster takes in one frame.
    public static let textMax = 17

    /// 5B 52: the name under WELCOME at switch-on. TVS sends it five times, 400 ms apart, after linking.
    public static func riderName(_ text: String) -> [UInt8] { textFrame(idRiderName, text.uppercased()) }

    /// 5A 4E: the next turn. Distances in metres, time in seconds. `pictogram` is a cluster arrow code and `prefix` one of
    /// `Nav`. Byte for byte what Android's `ClusterFrames.nav` builds. Read from TVS's app: nobody has seen it on a bike yet.
    public static func nav(distanceToTurnM: Int, remainingS: Int, remainingM: Int, pictogram: UInt8, prefix: UInt8, navigating: Bool = true) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: Frame.size)
        func put(_ v: Int, at i: Int, bytes n: Int) {
            let c = min(max(v, 0), 1 << (8 * n) - 1)
            for b in 0..<n { out[i + b] = UInt8(truncatingIfNeeded: c >> (8 * (n - 1 - b))) }
        }
        out[0] = Frame.startBike
        out[1] = idNav
        put(distanceToTurnM, at: 2, bytes: 2)
        put(remainingS / 60, at: 4, bytes: 2)
        put(remainingM, at: 6, bytes: 3)
        out[9] = pictogram
        out[10] = 1                         // one line of text follows (none is sent)
        out[11] = navigating ? 0xFF : 0
        out[14] = prefix
        out[19] = 0xFF
        // Bytes 0..18 sum to 0xFF, as in the bike's own frames.
        out[18] = 0xFF &- out[0..<18].reduce(0, &+)
        return out
    }

    /// 5A 4E with nothing to show: the route ended, or has no turn to give.
    public static let navOff = nav(distanceToTurnM: 0, remainingS: 0, remainingM: 0, pictogram: Nav.unknown, prefix: Nav.prefixNone, navigating: false)

    /// Text the cluster font can draw: A-Z, a-z, 0-9 and space. Anything else is dropped.
    public static func clusterText(_ text: String) -> String {
        let kept = text.unicodeScalars.filter {
            ("A"..."Z").contains($0) || ("a"..."z").contains($0) || ("0"..."9").contains($0) || $0 == " "
        }
        let squeezed = String(String.UnicodeScalarView(kept))
            .split(separator: " ", omittingEmptySubsequences: true).joined(separator: " ")
        return String(squeezed.prefix(textMax))
    }

    private static func textFrame(_ id: UInt8, _ text: String) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: Frame.size)
        out[0] = Frame.startCluster
        out[1] = id
        for (i, c) in clusterText(text).utf8.enumerated() { out[2 + i] = c }
        out[19] = 0xFF
        return out
    }
}

/// 5A 4E's prefixes, the pictograms that aren't a turn, and how TVS's app uses them.
public enum Nav {
    public static let prefixNone: UInt8 = 0, prefixTurn: UInt8 = 1, prefixLeft: UInt8 = 3, prefixRight: UInt8 = 4, prefixStraight: UInt8 = 5
    public static let unknown: UInt8 = 100, destination: UInt8 = 87, arrived: UInt8 = 0x22

    /// How often the current step is sent again. There is no stop frame, so the cluster must time out.
    public static let repeatInterval: TimeInterval = 0.4

    /// The flag comes up this close to the destination, and guidance is over this close to it.
    public static let arrivingM = 75, arrivedM = 20

    public enum Side: Sendable { case left, right, none }

    /// Far off, the cluster is told "straight on"; at the turn itself, which side it is on.
    public static func prefix(distanceM: Int, side: Side) -> UInt8 {
        if distanceM >= 1000 { return prefixStraight }
        if distanceM >= 65 { return prefixTurn }
        switch side {
        case .left: return prefixLeft
        case .right: return prefixRight
        case .none: return prefixNone
        }
    }
}
