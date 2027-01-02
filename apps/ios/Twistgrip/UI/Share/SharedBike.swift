import SwiftUI
import TwistgripProtocol
import UIKit

/// The bike that goes on what a rider shares: its name, and how it is painted when there is a model of it to draw.
/// Android's `share/SharedBike.kt`; the board is `design/mockups/2026-12-shared-bike`.
struct SharedBike: Equatable {
    let name: String
    let look: BikeLook?

    /// The bike with this key, else the active one.
    @MainActor
    init(_ key: String?, of bike: BikeModel) {
        let known = bike.bikes.all.first { $0.key == key }, model = known?.model ?? bike.profile
        // A profile that covers several models is named for the picker; a picture takes its short name.
        name = [Models.apacheNewer.id, Models.ntorq.id].contains(model.id) ? model.shortName : model.name
        guard model.id == Models.rtr310.id, BikeGraphics.shared.works else { look = nil; return }
        if let known, known !== bike.bikes.active {
            look = BikeLooks.read(UserDefaults.standard.string(forKey: "\(BikeLooks.key).\(known.key)") ?? "")
        } else {
            look = BikeLooks.active
        }
    }

    /// The rider has changed it from the look every bike starts with.
    var painted: Bool { look != nil && look != .usual }
    /// What the switch for the bike says under its name.
    var says: String { painted ? "In the paint and decals you gave it" : "As it stands on the Garage" }

    enum Pose: Hashable {
        /// Side on, a little from the front, so a number or a picture on the tank can be read.
        case side
        /// As in a showroom.
        case show

        fileprivate var camera: BikeCamera {
            switch self {
            case .side: BikeCamera(yaw: 0.16, pitch: 0.05, targetZ: 0.56)
            case .show: BikeCamera(yaw: 0.62, pitch: 0.12, targetZ: 0.52)
            }
        }
    }

    /// A drawing of the bike on nothing, with its shadow. `solid` is the bike itself in it, without the shadow.
    struct Still {
        let image: UIImage
        let solid: CGRect

        /// Draws it `width` wide with its wheels on `floor` and its front ending at `right`.
        func draw(right: CGFloat, floor: CGFloat, width: CGFloat) {
            let k = width / solid.width
            image.draw(in: CGRect(x: right - solid.maxX * k, y: floor - solid.maxY * k, width: image.size.width * k, height: image.size.height * k))
        }
        func height(_ width: CGFloat) -> CGFloat { solid.height * width / solid.width }
    }

    /// Nil when there is no model of this bike, or this iPhone can't draw it. The last one of each pose is kept: a
    /// picture is drawn again at every switch.
    func still(_ pose: Pose = .side) async -> Still? {
        guard let look else { return nil }
        return await Stills.shared.of(look, pose)
    }

    private actor Stills {
        static let shared = Stills()
        /// More than any picture shows, so its edges stay clean.
        private static let size = (width: 1440, height: 900)
        private var kept: [Pose: (look: BikeLook, still: Still)] = [:]

        func of(_ look: BikeLook, _ pose: Pose) async -> Still? {
            if let k = kept[pose], k.look == look { return k.still }
            let shot = BikeShot(look: look, camera: pose.camera, rings: false)
            guard let drawn = await BikeRenderer.still(shot, width: Self.size.width, height: Self.size.height), let still = Self.cut(drawn) else { return nil }
            kept[pose] = (look, still)
            return still
        }

        /// Finds the bike in its drawing, where the shadow under it is never quite solid, and thins the shadow out to
        /// nothing at both sides: it runs wider than the drawing, and would end in a straight edge.
        private static func cut(_ drawn: CGImage) -> Still? {
            let w = drawn.width, h = drawn.height, space = CGColorSpace(name: CGColorSpace.sRGB)!
            guard let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space,
                                    bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue), let data = c.data else { return nil }
            let all = CGRect(x: 0, y: 0, width: w, height: h)
            c.draw(drawn, in: all)
            let px = data.assumingMemoryBound(to: UInt8.self)
            var left = w, right = -1, top = h, bottom = -1
            for y in 0..<h {
                let row = px + y * w * 4
                guard let first = (0..<w).first(where: { row[$0 * 4 + 3] > 250 }) else { continue }
                var last = w - 1
                while row[last * 4 + 3] <= 250 { last -= 1 }
                left = min(left, first); right = max(right, last + 1)
                top = min(top, y); bottom = y + 1
            }
            guard right > left else { return nil }
            let black = UIColor.black.cgColor, clear = UIColor.clear.cgColor
            guard let fade = CGGradient(colorsSpace: space, colors: [clear, black, black, clear] as CFArray,
                                        locations: [0, CGFloat(left) / CGFloat(w), CGFloat(right) / CGFloat(w), 1]) else { return nil }
            c.setBlendMode(.destinationIn)
            c.drawLinearGradient(fade, start: .zero, end: CGPoint(x: w, y: 0), options: [])
            return c.makeImage().map { Still(image: UIImage(cgImage: $0), solid: CGRect(x: left, y: top, width: right - left, height: bottom - top)) }
        }
    }
}

/// The app's icon and name, as they head everything that is shared.
enum Lockup {
    static let address = "twistgrip.arunprakashg.com"

    /// `height` is the icon's.
    static func draw(_ c: CGContext, x: CGFloat, top: CGFloat, height: CGFloat, ink: UIColor) {
        icon(c, x: x, top: top, size: height)
        let size = height * 0.81, font = TGFont.variable(family: "Archivo", size: size, width: 112, weight: 700)
        ("Twistgrip" as NSString).draw(at: CGPoint(x: x + height * 1.31, y: top + height * 0.79 - font.ascender),
                                       withAttributes: [.font: font, .foregroundColor: ink, .kern: size * -0.015, .ligature: 0])
    }

    /// Drawn rather than taken from the app's own icon, so it stays sharp in a PDF. The same shapes as Android's
    /// `ic_launcher_background` and `ic_launcher_foreground`, on a square of 108.
    static func icon(_ c: CGContext, x: CGFloat, top: CGFloat, size: CGFloat) {
        func color(_ hex: UInt32, _ alpha: CGFloat = 1) -> UIColor {
            UIColor(red: CGFloat(hex >> 16 & 0xFF) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: alpha)
        }
        func blend(_ colors: [UIColor], _ at: [CGFloat]) -> CGGradient? {
            CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: colors.map(\.cgColor) as CFArray, locations: at)
        }
        let volt: UInt32 = 0xD0FA40, red: UInt32 = 0xFC4B44, middle = CGPoint(x: 54, y: 57)
        c.saveGState()
        defer { c.restoreGState() }
        c.translateBy(x: x, y: top)
        c.scaleBy(x: size / 108, y: size / 108)
        c.addPath(CGPath(roundedRect: CGRect(x: 0, y: 0, width: 108, height: 108), cornerWidth: 27, cornerHeight: 27, transform: nil))
        c.clip()
        if let ground = blend([color(0x17191E), color(0x07080B)], [0, 1]) {
            c.drawLinearGradient(ground, start: .zero, end: CGPoint(x: 0, y: 108), options: [])
        }
        if let glow = blend([color(volt, 0.2), color(volt, 0.05), color(volt, 0)], [0, 0.55, 1]) {
            c.drawRadialGradient(glow, startCenter: middle, startRadius: 0, endCenter: middle, endRadius: 48, options: [])
        }

        c.setLineCap(.round)
        func stroke(_ hex: UInt32, _ width: CGFloat) {
            c.setStrokeColor(color(hex).cgColor)
            c.setLineWidth(width)
            c.strokePath()
        }
        let ticks: [(CGFloat, CGFloat, CGFloat, CGFloat)] = [
            (40.59, 68.25, 38.30, 70.18), (35.76, 61.55, 34.11, 61.96), (36.88, 53.36, 33.95, 52.74), (39.19, 45.43, 37.85, 44.38),
            (46.33, 41.27, 45.01, 38.57), (54, 38.20, 54, 36.50), (61.67, 41.27, 62.99, 38.57), (68.81, 45.43, 70.15, 44.38),
            (71.12, 53.36, 74.05, 52.74), (72.24, 61.55, 73.89, 61.96), (67.41, 68.25, 69.70, 70.18),
        ]
        for (i, t) in ticks.enumerated() {
            c.move(to: CGPoint(x: t.0, y: t.1))
            c.addLine(to: CGPoint(x: t.2, y: t.3))
            stroke(i < 9 ? 0x5A5D64 : red, 1.8)
        }
        func arc(_ x0: CGFloat, _ y0: CGFloat, _ x1: CGFloat, _ y1: CGFloat) {
            // Down the page is up in the numbers, so what is clockwise to the eye is not to Core Graphics.
            c.addArc(center: middle, radius: 27, startAngle: atan2(y0 - middle.y, x0 - middle.x), endAngle: atan2(y1 - middle.y, x1 - middle.x), clockwise: false)
        }
        arc(33.32, 74.36, 79.82, 49.11)
        stroke(volt, 8)
        arc(80.90, 54.65, 74.68, 74.36)
        stroke(red, 8)
        c.move(to: middle)
        c.addLine(to: CGPoint(x: 66.05, y: 39.80))
        stroke(0xF4F5F8, 4.4)
        for r in [5.8, 2.2] { c.addEllipse(in: CGRect(x: middle.x - r, y: middle.y - r, width: r * 2, height: r * 2)) }
        c.setFillColor(color(0xF4F5F8).cgColor)
        c.fillPath(using: .evenOdd)
    }
}
