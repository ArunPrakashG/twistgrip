import CoreText
import UIKit

/// Draws the decals and the rider's picture. On the bike they come from one texture: the tank's right side, its left
/// side, then both sides of the tail. The left side is laid out so that words and pictures read the right way round
/// there too. The same drawings as Android's `BikeDecals`, with the top at 0.
enum BikeDecals {
    static let width = 1024, height = 1400
    private static let tankH: CGFloat = 436, tail = CGSize(width: 512, height: 334)

    /// The part of the bike a side of the texture covers, in metres.
    struct Side { let left, bottom, width, height: Float }
    static let tankSide = Side(left: -0.19, bottom: 0.73, width: 0.61, height: 0.26)
    static let tailSide = Side(left: -0.83, bottom: 0.66, width: 0.43, height: 0.28)

    static func texture(_ look: BikeLook, _ image: CGImage?) -> CGContext? {
        guard let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        c.translateBy(x: 0, y: CGFloat(height))
        c.scaleBy(x: 1, y: -1)
        c.interpolationQuality = .high
        let p = image == nil ? nil : look.picture, tank = CGSize(width: CGFloat(width), height: tankH)
        func within(_ x: CGFloat, _ y: CGFloat, _ size: CGSize, _ draw: () -> Void) {
            c.saveGState()
            c.translateBy(x: x, y: y)
            c.clip(to: CGRect(origin: .zero, size: size))
            draw()
            c.restoreGState()
        }
        for left in [false, true] {
            within(0, left ? tankH : 0, tank) {
                if let p, let image, p.spot == .whole { place(c, p, image, tank, left: left) }
                decal(c, look, tank, left: left)
                if let p, let image, p.spot == .sticker { place(c, p, image, tank, left: left) }
            }
            within(left ? tail.width : 0, 2 * tankH, tail) {
                if let p, let image, p.spot == .tail { place(c, p, image, tail, left: left) }
                // The tail is nearly black whatever the paint, so its number is always light. It sits between the lamp and the seat bracket.
                if look.decal == .number { text(c, look.number, look.number.count > 2 ? 52 : 64, CGPoint(x: left ? tail.width - 122 : 122, y: 68), BikePaint.pearl) }
            }
        }
        return c
    }

    /// The picture at its place on a side of this size.
    static func place(_ c: CGContext, _ p: BikePicture, _ image: CGImage, _ size: CGSize, left: Bool, alpha: CGFloat = 1) {
        let w = CGFloat(image.width), h = CGFloat(image.height)
        let k = p.spot == .whole ? max(size.width / w, size.height / h) * CGFloat(max(1, p.size)) : size.height * CGFloat(p.size) / max(w, h) * 1.25
        c.saveGState()
        c.translateBy(x: size.width * CGFloat(left ? 1 - p.x : p.x), y: size.height * CGFloat(p.y))
        c.rotate(by: CGFloat(p.turn) * .pi / 180)
        c.scaleBy(x: k, y: -k)
        c.setAlpha(alpha)
        c.draw(image, in: CGRect(x: -w / 2, y: -h / 2, width: w, height: h))
        c.restoreGState()
    }

    /// One of our own decals over a side of this size. Drawings face the same way as the bike; words read left to right on both sides.
    static func decal(_ c: CGContext, _ look: BikeLook, _ size: CGSize, left: Bool) {
        let w = size.width, h = size.height
        switch look.decal {
        case .none: return
        case .number: return text(c, look.number, h * 0.62, CGPoint(x: w * (left ? 0.60 : 0.40), y: h * 0.56), look.decalRgb, most: w * 0.62)
        case .name: return text(c, look.words, h * 0.40, CGPoint(x: w * (left ? 0.60 : 0.40), y: h * 0.60), look.decalRgb, most: w * 0.62)
        default: break
        }
        c.saveGState()
        defer { c.restoreGState() }
        if left { c.translateBy(x: w, y: 0); c.scaleBy(x: -1, y: 1) }
        c.setFillColor(color(look.decalRgb))
        c.setStrokeColor(color(look.decalRgb))
        func points(_ p: [(CGFloat, CGFloat)]) -> [CGPoint] { p.map { CGPoint(x: w * $0.0, y: h * $0.1) } }
        switch look.decal {
        case .slashes:
            for i in 0..<7 {
                let a = 0.14 + CGFloat(i) * 0.085, t = 0.050 - CGFloat(i) * 0.0055
                c.addLines(between: points([(a + 0.20, 0.10), (a + 0.20 + t, 0.10), (a + t, 0.86), (a, 0.86)]))
                c.closePath()
            }
            c.fillPath()
        case .peaks:
            let ridge: [(CGFloat, CGFloat)] = [(0, 0.95), (0.10, 0.74), (0.17, 0.80), (0.30, 0.44), (0.36, 0.55), (0.42, 0.47), (0.56, 0.72), (0.64, 0.62), (0.82, 0.86), (1, 0.90)]
            c.addLines(between: points(ridge + [(1, 1), (0, 1)]))
            c.closePath()
            c.fillPath()
            c.setLineWidth(h * 0.022)
            c.addLines(between: points(ridge.map { ($0.0, $0.1 - 0.10) }))
            c.strokePath()
        case .contours:
            c.setLineWidth(h * 0.013)
            for k in 1...10 {
                let n = CGFloat(k)
                c.addLines(between: points((0..<120).map { i in
                    let t = CGFloat(i) / 120 * 2 * .pi
                    let r = n * 0.062 * (1 + 0.20 * sin(2 * t + 0.6) + 0.10 * sin(3 * t + n * 0.22) + 0.05 * sin(5 * t))
                    return (0.42 + r * cos(t) * 0.72, 0.52 + r * sin(t) * 1.15)
                }))
                c.closePath()
            }
            c.strokePath()
        case .route:
            func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: w * x, y: h * y) }
            c.setLineWidth(h * 0.045)
            c.setLineCap(.round)
            c.setLineJoin(.round)
            c.move(to: at(0.14, 0.72))
            c.addCurve(to: at(0.40, 0.60), control1: at(0.24, 0.30), control2: at(0.30, 0.95))
            c.addCurve(to: at(0.55, 0.58), control1: at(0.47, 0.30), control2: at(0.52, 0.42))
            c.addCurve(to: at(0.74, 0.42), control1: at(0.6, 0.8), control2: at(0.68, 0.55))
            c.strokePath()
            for p in [at(0.14, 0.72), at(0.74, 0.42)] { c.fillEllipse(in: CGRect(x: p.x - h * 0.075, y: p.y - h * 0.075, width: h * 0.15, height: h * 0.15)) }
        default: break
        }
    }

    static func color(_ rgb: UInt32) -> CGColor {
        CGColor(srgbRed: CGFloat(rgb >> 16 & 255) / 255, green: CGFloat(rgb >> 8 & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }

    /// `text` with its middle at `at`, smaller when it would be wider than `most`.
    private static func text(_ c: CGContext, _ text: String, _ size: CGFloat, _ at: CGPoint, _ rgb: UInt32, most: CGFloat = .greatestFiniteMagnitude) {
        guard !text.isEmpty else { return }
        func line(_ size: CGFloat) -> (CTLine, width: CGFloat, middle: CGFloat) {
            let font = TGFont.variable(family: "Archivo", size: size, width: 100, weight: 800)
            let l = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.font: font, NSAttributedString.Key(kCTForegroundColorAttributeName as String): color(rgb)]))
            return (l, CGFloat(CTLineGetTypographicBounds(l, nil, nil, nil)), (font.ascender + font.descender) / 2)
        }
        var l = line(size)
        if l.width > most { l = line(size * most / l.width) }
        c.saveGState()
        c.textMatrix = CGAffineTransform(a: 1, b: 0, c: 0.22, d: -1, tx: 0, ty: 0)   // leaning forward, and the right way up
        c.textPosition = CGPoint(x: at.x - l.width / 2, y: at.y + l.middle)
        CTLineDraw(l.0, c)
        c.restoreGState()
    }
}
