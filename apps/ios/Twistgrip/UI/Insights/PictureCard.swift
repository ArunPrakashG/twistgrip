import CoreTransferable
import SwiftUI
import TwistgripRides
import UniformTypeIdentifiers

/// The looks a picture comes in, the same four as Android's.
enum PictureStyle: String, CaseIterable, Sendable {
    case night = "Night", heat = "Heat", volt = "Volt", paper = "Paper"

    private var hex: (bg: UInt32, ink: UInt32, ink2: UInt32, accent: UInt32) {
        switch self {
        case .night: (0x0F1014, 0xF4F5F8, 0x8E929B, 0xD0FA40)
        case .heat: (0x140D0B, 0xF4F5F8, 0x9B8E8A, 0xFFB02B)
        case .volt: (0xD0FA40, 0x07080B, 0x3C4A10, 0x07080B)
        case .paper: (0xF4F1EA, 0x07080B, 0x6B6860, 0x07080B)
        }
    }
    var bg: UIColor { Self.color(hex.bg) }
    var ink: UIColor { Self.color(hex.ink) }
    var ink2: UIColor { Self.color(hex.ink2) }
    var accent: UIColor { Self.color(hex.accent) }
    /// The two ends of a route's colour, across the picture.
    var line: [UIColor] { self == .heat ? [Self.color(0xFFB02B), Self.color(0xFC4B44)] : [accent, accent] }
    /// A dark look's line glows.
    var glows: Bool { self == .night || self == .heat }

    private static func color(_ h: UInt32) -> UIColor {
        UIColor(red: CGFloat((h >> 16) & 0xFF) / 255, green: CGFloat((h >> 8) & 0xFF) / 255, blue: CGFloat(h & 0xFF) / 255, alpha: 1)
    }
}

/// A month or a year of riding as one picture, laid out as Android's `MonthCard` and `YearCard` are. It carries no
/// route, place or time of day, so it can't show where the rider lives or when they are out; the calendar shows only
/// which days were ridden.
enum PictureCard {
    static let size = CGSize(width: 1080, height: 1350)

    /// Any smaller and it can't be told whose it is.
    private static let smallestBike: CGFloat = 180

    static func draw(_ f: PictureFigures, _ o: PictureOptions, _ style: PictureStyle, _ bike: SharedBike) async -> UIImage {
        let still = o.bike ? await bike.still() : nil
        return page(style, corner: f.month == nil ? f.covers?.uppercased() : String(f.year), foot: bike.name) { pen, _ in
            pen.text(f.name, x: Pen.edge, y: 208, pen.type(78, style.ink, width: 112, weight: 700, tracking: -0.015))
            let km = RidePicture.distance(f.km), big = pen.type(250, style.accent, width: 66, weight: 700)
            pen.text(km, x: Pen.edge - 4, y: 430, big)
            let unit = pen.type(60, style.ink, width: 100, weight: 700), unitAt = Pen.edge + pen.width(km, big) + 14
            pen.text("km", x: unitAt, y: 430, unit)
            // Parked on the calendar, in what the distance leaves free. A long one leaves less, never the other way round.
            let right = size.width - Pen.edge, room = right - (unitAt + pen.width("km", unit) + 34)
            if room >= smallestBike { still?.draw(right: right, floor: 474, width: min(room, 420)) }
            if let month = f.month { oneMonth(f, month, o, pen) } else { twelve(f, o, pen) }
        }
    }

    /// An empty picture in one look, with the app's name at the top, its address at the bottom, `corner` at the
    /// top right and `foot`, the bike's name, at the bottom right.
    static func page(_ style: PictureStyle, corner: String?, foot: String, _ fill: (Pen, CGContext) -> Void) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        return UIGraphicsImageRenderer(size: size, format: format).image { c in
            let pen = Pen(style: style)
            style.bg.setFill()
            UIRectFill(CGRect(origin: .zero, size: size))
            Lockup.draw(c.cgContext, x: Pen.edge, top: 58, height: 52, ink: style.ink)
            if let corner { pen.text(corner, right: size.width - Pen.edge, y: 104, pen.label(style.ink2)) }
            fill(pen, c.cgContext)
            let address = Lockup.address.uppercased()
            pen.text(address, x: Pen.edge, y: 1308, pen.label(style.ink2))
            // The longest of the names is a little too long beside the address at its usual size.
            let name = foot.uppercased(), room = Pen.inner - pen.width(address, pen.label(style.ink2)) - 30
            let wide = pen.width(name, pen.label(style.ink2))
            pen.text(name, right: size.width - Pen.edge, y: 1308, pen.label(style.ink2, wide > room ? 26 * room / wide : 26))
        }
    }

    private static func oneMonth(_ f: PictureFigures, _ month: Int, _ o: PictureOptions, _ pen: Pen) {
        let gap: CGFloat = 12
        let cell = CGSize(width: (Pen.inner - gap * 6) / 7, height: 66)
        let bottom = pen.calendar(f, month, at: CGPoint(x: Pen.edge, y: 496), cell: cell, gap: gap, corner: 16)
        pen.tiles(RidePicture.tiles(f, o), top: bottom + 38, rowStep: 140, size: 66, labelSize: 26)
    }

    private static func twelve(_ f: PictureFigures, _ o: PictureOptions, _ pen: Pen) {
        let between: CGFloat = 36, gap: CGFloat = 5
        let monthWidth = (Pen.inner - between * 3) / 4
        let cell = CGSize(width: (monthWidth - gap * 6) / 7, height: 17)
        for m in 1...12 {
            let left = Pen.edge + CGFloat((m - 1) % 4) * (monthWidth + between)
            let top = 480 + CGFloat((m - 1) / 4) * 184
            pen.text(RidePicture.shortMonth(m).uppercased(), x: left, y: top + 21, pen.label(pen.style.ink2, 22))
            pen.calendar(f, m, at: CGPoint(x: left, y: top + 34), cell: cell, gap: gap, corner: 5)
        }
        pen.tiles(RidePicture.tiles(f, o), top: 1034, rowStep: 118, size: 60, labelSize: 23)
    }

    /// Draws the parts of a picture in one style, with the app's font. Text goes on its baseline, as on Android.
    struct Pen {
        static let edge: CGFloat = 80
        /// Between the two edges.
        static let inner = PictureCard.size.width - edge * 2
        let style: PictureStyle

        typealias TextType = [NSAttributedString.Key: Any]

        func type(_ size: CGFloat, _ color: UIColor, width: CGFloat, weight: CGFloat, tracking: CGFloat = 0) -> TextType {
            [.font: TGFont.variable(family: "Archivo", size: size, width: width, weight: weight), .foregroundColor: color, .kern: size * tracking]
        }
        func label(_ color: UIColor, _ size: CGFloat = 26) -> TextType { type(size, color, width: 87, weight: 600, tracking: 0.1) }

        func width(_ s: String, _ t: TextType) -> CGFloat { (s as NSString).size(withAttributes: t).width }

        func text(_ s: String, x: CGFloat, y: CGFloat, _ t: TextType) {
            (s as NSString).draw(at: CGPoint(x: x, y: y - (t[.font] as! UIFont).ascender), withAttributes: t)
        }
        /// The kerning after the last letter hangs over the edge, so the letter itself ends on it.
        func text(_ s: String, right: CGFloat, y: CGFloat, _ t: TextType) {
            text(s, x: right - width(s, t) + (t[.kern] as? CGFloat ?? 0), y: y, t)
        }

        /// A month of day cells, Monday first, with the ridden ones filled. Returns where it ends.
        @discardableResult
        func calendar(_ f: PictureFigures, _ month: Int, at origin: CGPoint, cell: CGSize, gap: CGFloat, corner: CGFloat) -> CGFloat {
            var bottom = origin.y
            for (i, at) in RidePicture.cells(year: f.year, month: month).enumerated() {
                let box = CGRect(x: origin.x + CGFloat(at % 7) * (cell.width + gap), y: origin.y + CGFloat(at / 7) * (cell.height + gap),
                                 width: cell.width, height: cell.height)
                (f.days.contains(month * 100 + i + 1) ? style.accent : style.ink.withAlphaComponent(0.09)).setFill()
                UIBezierPath(roundedRect: box, cornerRadius: corner).fill()
                bottom = box.maxY
            }
            return bottom
        }

        /// Figures in rows of `across`, each over its label.
        func tiles(_ tiles: [PictureTile], across: Int = 4, top: CGFloat, rowStep: CGFloat, size: CGFloat, labelSize: CGFloat) {
            let gap: CGFloat = 12
            let column = (Self.inner - gap * CGFloat(across - 1)) / CGFloat(across)
            for (i, tile) in tiles.enumerated() {
                let x = Self.edge + CGFloat(i % across) * (column + gap), y = top + CGFloat(i / across) * rowStep
                // The last figure of a row may run on over the empty columns beside it; the others shrink to their own.
                let room = i == tiles.count - 1 ? PictureCard.size.width - Self.edge - x : column
                func numerals(_ s: CGFloat) -> TextType { type(s, style.ink, width: 66, weight: 700) }
                let wide = width(tile.value, numerals(size))
                text(tile.value, x: x, y: y + size * 0.88, numerals(wide > room ? size * room / wide : size))
                text(tile.label, x: x, y: y + size * 0.88 + labelSize * 1.54, label(style.ink2, labelSize))
            }
        }
    }
}

/// The picture as a PNG, written when the rider shares it.
struct PictureFile: Transferable {
    let name: String
    let image: UIImage

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .png) { p in
            guard let png = p.image.pngData() else { throw CocoaError(.fileWriteUnknown) }
            return try RideRows.file(p.name + ".png", png)
        }
    }
}
