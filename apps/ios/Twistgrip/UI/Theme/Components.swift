import SwiftUI

/// A number with its unit, or a dash when the bike hasn't sent it (honest UI: never a made-up zero).
struct Reading: View {
    @Environment(\.pal) private var p
    let value: String?
    var unit: String = ""
    var font: TGType = TGFont.numM
    var color: Color? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(value ?? "–").font(font).monospacedDigit().foregroundStyle(value == nil ? p.tx4 : color ?? p.tx1)
            if !unit.isEmpty, value != nil { Text(unit).font(TGFont.bodyS).foregroundStyle(p.tx3) }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.6)
    }
}

/// A labelled reading in a tile.
struct MetricTile: View {
    @Environment(\.pal) private var p
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let label: String
    let value: String?
    var unit: String = ""
    var detail: String? = nil
    var color: Color? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Reading(value: value, unit: unit, color: color)
            if let detail { Text(detail).font(TGFont.caption).foregroundStyle(p.tx3).lineLimit(large ? 3 : 1) }
        }
        // Fill the grid row, so a tile without a detail line is as tall as its neighbour.
        .frame(maxHeight: .infinity, alignment: .top)
        .card(padding: Space.s12)
    }
}

/// Parts next to each other, or under each other once large text leaves no room for that.
struct SideBySide<Content: View>: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    var alignment: VerticalAlignment = .top
    var spacing: CGFloat? = nil
    @ViewBuilder var content: () -> Content

    var body: some View {
        let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s12))
                           : AnyLayout(HStackLayout(alignment: alignment, spacing: spacing))
        layout { content() }
    }
}

/// Tiles in equal columns, with one column fewer for large text.
struct TileGrid<Content: View>: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let columns: Int
    @ViewBuilder var content: () -> Content

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: Space.s12), count: max(1, large ? columns - 1 : columns)),
                  spacing: Space.s12) { content() }
    }
}

struct ScreenHeader: View {
    let title: String
    var subtitle: String? = nil
    var kicker: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            if let kicker { Text(kicker).labelStyle() }
            Text(title).font(TGFont.heading).foregroundStyle(Pal.tx1).lineLimit(2).minimumScaleFactor(0.7)
            if let subtitle { Text(subtitle).font(TGFont.bodyS).foregroundStyle(Pal.tx2) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    var fill: Color = Pal.volt
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TGFont.button)
            .foregroundStyle(Pal.inkOnFill)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(fill.opacity(configuration.isPressed ? 0.8 : 1), in: Capsule())
    }
}

struct SecondaryButtonStyle: ButtonStyle {
    /// Red for what can't be undone.
    var color: Color? = nil
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TGFont.button)
            .foregroundStyle(color ?? Pal.tx1)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Pal.bg2.opacity(configuration.isPressed ? 0.7 : 1), in: Capsule())
            .overlay(Capsule().stroke(Pal.hairline))
    }
}

struct Chip: View {
    @Environment(\.pal) private var p
    let text: String
    var color: Color? = nil
    var body: some View {
        let c = color ?? p.tx2
        Text(text)
            .font(TGFont.label).tracking(0.8).textCase(.uppercase)
            .foregroundStyle(c)
            .padding(.horizontal, Space.s8).padding(.vertical, 5)
            .overlay(RoundedRectangle(cornerRadius: Space.chip).stroke(c.opacity(0.5)))
    }
}

struct StatusDot: View {
    var color: Color
    var body: some View {
        Circle().fill(color).frame(width: 8, height: 8)
            .overlay(Circle().stroke(color.opacity(0.35), lineWidth: 4))
    }
}

/// A row in a settings-style list.
struct ListRow<Trailing: View>: View {
    let title: String
    var detail: String? = nil
    var systemImage: String? = nil
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(spacing: Space.s12) {
            if let systemImage {
                Image(systemName: systemImage).foregroundStyle(Pal.tx2).dynamicTypeSize(...DynamicTypeSize.xLarge).frame(width: 24)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(TGFont.body).foregroundStyle(Pal.tx1).multilineTextAlignment(.leading)
                if let detail { Text(detail).font(TGFont.caption).foregroundStyle(Pal.tx3).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true) }
            }
            Spacer(minLength: Space.s8)
            trailing()
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}

extension ListRow where Trailing == EmptyView {
    init(title: String, detail: String? = nil, systemImage: String? = nil) {
        self.init(title: title, detail: detail, systemImage: systemImage) { EmptyView() }
    }
}

enum Fmt {
    static func km(_ v: Double, digits: Int = 1) -> String { v.formatted(.number.precision(.fractionLength(digits))) }
    static func int(_ v: Int?) -> String? { v.map { $0.formatted(.number.grouping(.automatic)) } }
    static func duration(_ s: TimeInterval) -> String {
        let m = Int(s / 60)
        return m >= 60 ? "\(m / 60) h \(m % 60) min" : "\(m) min"
    }
    /// For a time that can be shorter than a minute.
    static func brief(_ s: TimeInterval) -> String { s < 60 ? "under 1 min" : duration(s) }
    static func clock(_ s: TimeInterval) -> String {
        let t = Int(s)
        return t >= 3600 ? String(format: "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60) : String(format: "%d:%02d", t / 60, t % 60)
    }
    static func money(_ v: Double) -> String { "₹\u{00A0}" + v.formatted(.number.precision(.fractionLength(0))) }
    /// To the paisa, for what a kilometre or a litre costs: "₹ 4.48".
    static func paise(_ v: Double) -> String { "₹\u{00A0}" + v.formatted(.number.precision(.fractionLength(2))) }
    /// Worked out from the gauge, not known to be right: "≈ ₹ 45", "≈ 0.44".
    static func about(_ v: String) -> String { "≈\u{00A0}" + v }
}
