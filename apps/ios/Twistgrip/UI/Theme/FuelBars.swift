import SwiftUI

/// A scooter's fuel as its own display shows it: so many blocks, the first `bars` of them lit. No percentage, litres or
/// range can be worked out from them.
struct FuelBars: View {
    /// At this many bars or fewer the fuel is shown as low.
    static let low = 1
    @Environment(\.pal) private var p
    let bars: Int?
    let of: Int
    var height: CGFloat = 14
    /// The lit blocks, when they aren't to say how much is left.
    var tone: Color? = nil
    var empty: Color? = nil

    var body: some View {
        let lit = tone ?? (isLow ? p.warn : p.accent)
        HStack(spacing: 5) {
            ForEach(0..<of, id: \.self) { i in
                RoundedRectangle(cornerRadius: 3).fill(i < (bars ?? 0) ? lit : empty ?? p.bg3)
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }

    private var isLow: Bool { bars.map { $0 <= Self.low } ?? false }
}
