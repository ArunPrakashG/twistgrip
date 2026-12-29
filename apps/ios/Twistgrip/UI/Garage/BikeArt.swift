import SwiftUI

/// The bike (the RTR 310), a 360 × 214 drawing, side on, facing right. Mirrors `BikeArt.kt`: flat panels, far side
/// first, in the Garage's greys and the accent, with the tank drawn as glass and the fuel level inside.
enum BikeArt {
    static let size = CGSize(width: 360, height: 214)
    /// The tank's edge.
    static let line = Color(hex: 0x8E929B)
    /// Fill and edge for each tone in `BikeArtData.tones`.
    static let tones: [(fill: Color?, edge: Color)] = [
        (Color(hex: 0x0A0A0C), Color(hex: 0x3A3B41)),
        (Color(hex: 0x17181B), Color(hex: 0x6A6D76)),
        (Color(hex: 0x26272C), Color(hex: 0x85888F)),
        (Color(hex: 0x3B3D44), Color(hex: 0x9A9DA6)),
        (Color(hex: 0x73767F), Color(hex: 0xC9CCD3)),
        (Color(hex: 0xD4D6DB), .white),
        (Color(hex: 0x1B1C20), Color(hex: 0x7E818A)),
        (nil, Color(hex: 0x8B8E98)),
        (nil, Pal.volt),
        (Pal.volt, Pal.volt),
        (Color(hex: 0x565A62), Color(hex: 0x9A9DA6)),   // the tail light stays grey: red means a warning
        (Color(hex: 0xF2F4FF), .white),
    ]
    static let accentLine = 8
    static let parts: [Path] = BikeArtData.parts.map(SVGPath.parse)
    static let tank: Path = parts[BikeArtData.tankIndex]
    static let scooter: [Path] = ScooterArtData.parts.map(SVGPath.parse)
}

struct BikeArtView: View {
    /// How tall the Garage draws it.
    static let height: CGFloat = 200
    /// Fuel to show in the tank; nil leaves it empty glass.
    var fuelPct: Int?
    var highlight: Bool = true
    /// Draws a scooter in the bike's place. It has no tank to show a level in.
    var scooter = false

    var body: some View {
        Canvas { ctx, size in
            let s = min(size.width / BikeArt.size.width, size.height / BikeArt.size.height)
            let dx = (size.width - BikeArt.size.width * s) / 2
            let dy = (size.height - BikeArt.size.height * s) / 2
            ctx.translateBy(x: dx, y: dy)
            ctx.scaleBy(x: s, y: s)

            var floor = Path()
            floor.move(to: CGPoint(x: 8, y: BikeArtData.floor))
            floor.addLine(to: CGPoint(x: 352, y: BikeArtData.floor))
            ctx.stroke(floor, with: .color(Pal.bg3), lineWidth: 1.3)

            for (i, path) in (scooter ? BikeArt.scooter : BikeArt.parts).enumerated() {
                if !scooter, i == BikeArtData.tankIndex { drawTank(&ctx); continue }
                let tone = scooter ? ScooterArtData.tones[i] : BikeArtData.tones[i], (fill, edge) = BikeArt.tones[tone]
                if let fill { ctx.fill(path, with: .color(fill), style: FillStyle(eoFill: true)) }
                ctx.stroke(path, with: .color(edge),
                           style: StrokeStyle(lineWidth: tone == BikeArt.accentLine ? 1.3 : 0.4, lineCap: .round, lineJoin: .round))
            }
        }
        .accessibilityHidden(true)
    }

    private func drawTank(_ ctx: inout GraphicsContext) {
        let tank = BikeArt.tank
        ctx.fill(tank, with: .color(Color(hex: 0x111317)), style: FillStyle(eoFill: true))
        if let pct = fuelPct {
            let top = BikeArtData.tankTop, bottom = BikeArtData.tankBottom
            let level = bottom - (bottom - top) * CGFloat(min(100, max(0, pct))) / 100
            var inner = ctx
            inner.clip(to: tank, style: FillStyle(eoFill: true))
            let rect = CGRect(x: BikeArtData.tankLeft - 2, y: level, width: BikeArtData.tankRight - BikeArtData.tankLeft + 4,
                              height: BikeArt.size.height - level)
            let fill = pct <= 15 ? Pal.amber : Pal.volt
            inner.fill(Path(rect), with: .linearGradient(Gradient(colors: [fill.opacity(highlight ? 0.85 : 0.5), fill.opacity(0.25)]),
                                                         startPoint: CGPoint(x: 0, y: level), endPoint: CGPoint(x: 0, y: bottom + 20)))
        }
        ctx.stroke(tank, with: .color(BikeArt.line), style: StrokeStyle(lineWidth: 1.3, lineCap: .round, lineJoin: .round))
    }
}

/// Parses the absolute M, L, C and Z commands the drawing uses.
enum SVGPath {
    static func parse(_ d: String) -> Path {
        var path = Path()
        var nums: [CGFloat] = []
        var cmd: Character = "M"
        var tokens: [String] = []
        var cur = ""
        for ch in d {
            if ch.isLetter && ch != "e" {
                if !cur.isEmpty { tokens.append(cur); cur = "" }
                tokens.append(String(ch))
            } else if ch == " " || ch == "," {
                if !cur.isEmpty { tokens.append(cur); cur = "" }
            } else if ch == "-" && !cur.isEmpty && cur.last != "e" {
                tokens.append(cur); cur = "-"
            } else {
                cur.append(ch)
            }
        }
        if !cur.isEmpty { tokens.append(cur) }

        func flush() {
            switch cmd {
            case "M":
                var i = 0
                while i + 1 < nums.count {
                    let p = CGPoint(x: nums[i], y: nums[i + 1])
                    if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
                    i += 2
                }
            case "L":
                var i = 0
                while i + 1 < nums.count { path.addLine(to: CGPoint(x: nums[i], y: nums[i + 1])); i += 2 }
            case "C":
                var i = 0
                while i + 5 < nums.count {
                    path.addCurve(to: CGPoint(x: nums[i + 4], y: nums[i + 5]),
                                  control1: CGPoint(x: nums[i], y: nums[i + 1]),
                                  control2: CGPoint(x: nums[i + 2], y: nums[i + 3]))
                    i += 6
                }
            case "Z", "z":
                path.closeSubpath()
            default: break
            }
            nums.removeAll()
        }

        for t in tokens {
            if let c = t.first, t.count == 1, c.isLetter {
                flush()
                cmd = c
                if c == "Z" || c == "z" { flush() }
            } else if let v = Double(t) {
                nums.append(CGFloat(v))
            }
        }
        flush()
        return path
    }
}
