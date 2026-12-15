import Foundation

/// Display frames the phone may send besides the keep-alive (docs/RTR310-BLE-PROTOCOL.md §5). Mirrors part of
/// `ClusterFrames.kt`. Twistgrip writes only the 5B 4A keep-alive and display frames: frames that change the bike's
/// stored settings (5A F1, 5B 73, 9A F1) are deliberately absent, and must stay absent.
public enum ClusterFrames {
    public static let idRiderName: UInt8 = 0x52

    /// Longest text the cluster takes in one frame.
    public static let textMax = 17

    /// 5B 52: the name under WELCOME at switch-on. TVS sends it five times, 400 ms apart, after linking.
    public static func riderName(_ text: String) -> [UInt8] { textFrame(idRiderName, text.uppercased()) }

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
