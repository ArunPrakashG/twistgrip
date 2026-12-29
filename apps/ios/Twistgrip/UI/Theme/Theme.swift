import SwiftUI
import UIKit

/// One theme's colours, from the token tables in docs/DESIGN-SYSTEM.md. Only the cockpit offers Sunlight, as on
/// Android; every other screen is Night. Views that can appear in the cockpit read it from the environment (`\.pal`).
struct Palette: Equatable {
    let bg0, bg1, bg2, bg3, bg4: Color
    let tx1, tx2, tx3, tx4: Color
    /// Text, strokes and the gauge fill. On paper this is the dark ink of the accent.
    let accent: Color
    /// Solid fills under `Pal.inkOnFill`: the bright accent in both themes.
    let accentFill: Color
    let warn, danger, coolant: Color
    let hairline: Color
    /// Night lights things up with a soft glow; paper has none.
    let glows: Bool

    static let night = Palette(
        bg0: Color(hex: 0x07080B), bg1: Color(hex: 0x0F1014), bg2: Color(hex: 0x18191D), bg3: Color(hex: 0x23252A), bg4: Color(hex: 0x33353B),
        tx1: Color(hex: 0xF4F5F8), tx2: Color(hex: 0xBABEC6), tx3: Color(hex: 0x8E929B), tx4: Color(hex: 0x656971),
        accent: Color(hex: 0xD0FA40), accentFill: Color(hex: 0xD0FA40),
        warn: Color(hex: 0xFFB02B), danger: Color(hex: 0xFC4B44), coolant: Color(hex: 0x53B5F0),
        hairline: Color.white.opacity(0.07), glows: true)

    static let sunlight = Palette(
        bg0: Color(hex: 0xF7F7F3), bg1: Color(hex: 0xFFFFFF), bg2: Color(hex: 0xEBECE6), bg3: Color(hex: 0xDFE0D9), bg4: Color(hex: 0xC9CBC3),
        tx1: Color(hex: 0x101215), tx2: Color(hex: 0x4A4D54), tx3: Color(hex: 0x656970), tx4: Color(hex: 0x8A8D93),
        accent: Color(hex: 0x517700), accentFill: Color(hex: 0xD0FA40),
        warn: Color(hex: 0x9F5700), danger: Color(hex: 0xCC2827), coolant: Color(hex: 0x0A6A9C),
        hairline: Color.black.opacity(0.10), glows: false)
}

private struct PaletteKey: EnvironmentKey { static let defaultValue = Palette.night }

extension EnvironmentValues {
    var pal: Palette {
        get { self[PaletteKey.self] }
        set { self[PaletteKey.self] = newValue }
    }
}

/// The cockpit's colours, stored by the same names as Android's `CockpitTheme`. Android's Auto reads the light
/// sensor, which iOS doesn't offer to apps, so the iPhone has only these two.
enum CockpitTheme: String, CaseIterable {
    case night = "Night", sunlight = "Sunlight"
    var palette: Palette { self == .sunlight ? .sunlight : .night }
}

/// Night Circuit, the design system in docs/DESIGN-SYSTEM.md, in its Night theme. Colours and type match the Android
/// app's `PitwallTheme`. Screens outside the cockpit use these directly.
enum Pal {
    static let bg0 = Palette.night.bg0
    static let bg1 = Palette.night.bg1
    static let bg2 = Palette.night.bg2
    static let bg3 = Palette.night.bg3
    static let bg4 = Palette.night.bg4
    static let tx1 = Palette.night.tx1
    static let tx2 = Palette.night.tx2
    static let tx3 = Palette.night.tx3
    static let tx4 = Palette.night.tx4
    static let volt = Palette.night.accent
    static let amber = Palette.night.warn
    static let red = Palette.night.danger
    static let coolant = Palette.night.coolant
    static let inkOnFill = Color(hex: 0x0B0C08)
    static let hairline = Palette.night.hairline
}

enum Space {
    static let s4: CGFloat = 4, s8: CGFloat = 8, s12: CGFloat = 12, s16: CGFloat = 16, s20: CGFloat = 20
    static let s24: CGFloat = 24, s32: CGFloat = 32, s40: CGFloat = 40, s56: CGFloat = 56
    static let card: CGFloat = 16
    static let chip: CGFloat = 10
}

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255, opacity: alpha)
    }
}

/// A type style: a face at a size, which grows with the text size set in iPhone Settings. Use it with `.font(_:)`.
struct TGType: Hashable {
    let family: String
    let size: CGFloat
    let width: CGFloat
    let weight: CGFloat
    /// Off for text drawn inside something of a set size, such as the rev gauge or a day in the calendar.
    var grows = true

    var fixed: TGType { var t = self; t.grows = false; return t }

    /// About twice the usual size, the most Android offers too. Beyond it a word no longer fits across the screen.
    static let largest = DynamicTypeSize.accessibility2
    /// Figures from this size up can be read from afar already, and fill their space.
    private static let big: CGFloat = 40

    func points(at setting: DynamicTypeSize) -> CGFloat {
        guard grows, size < Self.big else { return size }
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(min(setting, Self.largest)))
        return UIFontMetrics(forTextStyle: size < 19 ? .body : .title1).scaledValue(for: size, compatibleWith: traits)
    }
}

/// Archivo and Martian Mono are variable fonts: width and weight are set through their axes, the same values the
/// Android app passes to `FontVariation`.
enum TGFont {
    private static let wght = 0x7767_6874   // 'wght'
    private static let wdth = 0x7764_7468   // 'wdth'
    /// Made once each: the cockpit asks for the same few many times a second.
    @MainActor private static var made: [TGType: [CGFloat: Font]] = [:]

    static func archivo(_ size: CGFloat, width: CGFloat = 100, weight: CGFloat = 400) -> TGType {
        TGType(family: "Archivo", size: size, width: width, weight: weight)
    }

    static func mono(_ size: CGFloat, weight: CGFloat = 400) -> TGType {
        TGType(family: "Martian Mono", size: size, width: 100, weight: weight)
    }

    @MainActor static func font(_ type: TGType, at setting: DynamicTypeSize) -> Font {
        let points = type.points(at: setting)
        if let f = made[type]?[points] { return f }
        let f = Font(variable(family: type.family, size: points, width: type.width, weight: type.weight))
        made[type, default: [:]][points] = f
        return f
    }

    static func variable(family: String, size: CGFloat, width: CGFloat, weight: CGFloat) -> UIFont {
        guard let name = UIFont.fontNames(forFamilyName: family).first,
              let base = UIFont(name: name, size: size) else {
            return .systemFont(ofSize: size, weight: weight >= 700 ? .bold : weight >= 600 ? .semibold : .regular)
        }
        let key = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
        let d = base.fontDescriptor.addingAttributes([key: [wght: weight, wdth: width]])
        return UIFont(descriptor: d, size: size)
    }

    // Type roles from the design system.
    static let display = archivo(32, width: 125, weight: 800)
    static let titleM = archivo(22, width: 112, weight: 700)
    static let heading = archivo(31, width: 112, weight: 700)
    static let body = archivo(16)
    static let bodyS = archivo(14)
    static let caption = archivo(12, weight: 500)
    static let label = archivo(11, width: 87, weight: 600)
    static let button = archivo(16, weight: 600)
    static let numXL = archivo(112, width: 66, weight: 700)
    static let numL = archivo(56, width: 66, weight: 700)
    static let numM = archivo(28, width: 66, weight: 700)
    static let numS = archivo(20, width: 66, weight: 700)
}

private struct TypeStyle: ViewModifier {
    @Environment(\.dynamicTypeSize) private var setting
    let type: TGType
    func body(content: Content) -> some View { content.font(TGFont.font(type, at: setting)) }
}

extension View {
    /// One of the app's own type styles, at the text size the rider chose.
    func font(_ type: TGType) -> some View { modifier(TypeStyle(type: type)) }
}

extension View {
    /// The uppercase, tracked label style ("BATTERY", "THIS RIDE"), in `tx3` unless a colour is given.
    func labelStyle(_ color: Color? = nil) -> some View { modifier(LabelStyle(color: color)) }

    func card(padding: CGFloat = Space.s16) -> some View { modifier(Card(padding: padding)) }
}

private struct LabelStyle: ViewModifier {
    @Environment(\.pal) private var p
    let color: Color?
    func body(content: Content) -> some View {
        content.font(TGFont.label).tracking(1.1).textCase(.uppercase).foregroundStyle(color ?? p.tx3)
    }
}

private struct Card: ViewModifier {
    @Environment(\.pal) private var p
    let padding: CGFloat
    func body(content: Content) -> some View {
        content.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(p.bg1, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: Space.card, style: .continuous).stroke(p.hairline))
    }
}
