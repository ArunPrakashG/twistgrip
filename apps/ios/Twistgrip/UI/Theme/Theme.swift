import SwiftUI
import UIKit

/// Night Circuit, the design system in docs/DESIGN-SYSTEM.md. Colours and type match the Android app's `PitwallTheme`.
enum Pal {
    static let bg0 = Color(hex: 0x07080B)
    static let bg1 = Color(hex: 0x0F1014)
    static let bg2 = Color(hex: 0x18191D)
    static let bg3 = Color(hex: 0x23252A)
    static let bg4 = Color(hex: 0x33353B)
    static let tx1 = Color(hex: 0xF4F5F8)
    static let tx2 = Color(hex: 0xBABEC6)
    static let tx3 = Color(hex: 0x8E929B)
    static let tx4 = Color(hex: 0x656971)
    static let volt = Color(hex: 0xD0FA40)
    static let amber = Color(hex: 0xFFB02B)
    static let red = Color(hex: 0xFC4B44)
    static let coolant = Color(hex: 0x53B5F0)
    static let inkOnFill = Color(hex: 0x0B0C08)
    static let hairline = Color.white.opacity(0.07)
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

/// Archivo and Martian Mono are variable fonts: width and weight are set through their axes, the same values the
/// Android app passes to `FontVariation`.
enum TGFont {
    private static let wght = 0x7767_6874   // 'wght'
    private static let wdth = 0x7764_7468   // 'wdth'

    static func archivo(_ size: CGFloat, width: CGFloat = 100, weight: CGFloat = 400) -> Font {
        Font(variable(family: "Archivo", size: size, width: width, weight: weight))
    }

    static func mono(_ size: CGFloat, weight: CGFloat = 400) -> Font {
        Font(variable(family: "Martian Mono", size: size, width: 100, weight: weight))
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

extension View {
    /// The uppercase, tracked label style ("BATTERY", "THIS RIDE").
    func labelStyle(_ color: Color = Pal.tx3) -> some View {
        font(TGFont.label).tracking(1.1).textCase(.uppercase).foregroundStyle(color)
    }

    func card(padding: CGFloat = Space.s16) -> some View {
        self.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Pal.bg1, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: Space.card, style: .continuous).stroke(Pal.hairline))
    }
}
