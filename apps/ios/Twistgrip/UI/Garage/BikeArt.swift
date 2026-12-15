import SwiftUI

/// The Apache in line art, a 360 × 214 drawing traced from the bike model's side view. Mirrors `BikeArt.kt`:
/// each part a dark shape with a thin edge, far side first, the outer edge on top, the tank drawn as glass with
/// the fuel level inside.
enum BikeArt {
    static let size = CGSize(width: 360, height: 214)
    static let floorY: CGFloat = 205.5
    static let line = Color(hex: 0x8E929B)
    static let tones: [(fill: Color, edge: Color, width: CGFloat)] = [
        (Color(hex: 0x0B0C0F), Color(hex: 0x2C2F35), 0.6),
        (Color(hex: 0x0E0F12), Color(hex: 0x43464D), 0.7),
        (Color(hex: 0x111317), Color(hex: 0x565A62), 0.75),
        (Color(hex: 0x111317), line, 1.3),
    ]
    static let parts: [Path] = BikeArtData.parts.map(SVGPath.parse)
    static let outline: [Path] = BikeArtData.outline.map(SVGPath.parse)
    static let tank: Path = SVGPath.parse(BikeArtData.tank)
}

struct BikeArtView: View {
    /// Fuel to show in the tank; nil leaves it empty glass.
    var fuelPct: Int?
    var highlight: Bool = true

    var body: some View {
        Canvas { ctx, size in
            let s = min(size.width / BikeArt.size.width, size.height / BikeArt.size.height)
            let dx = (size.width - BikeArt.size.width * s) / 2
            let dy = (size.height - BikeArt.size.height * s) / 2
            ctx.translateBy(x: dx, y: dy)
            ctx.scaleBy(x: s, y: s)

            var floor = Path()
            floor.move(to: CGPoint(x: 8, y: BikeArt.floorY))
            floor.addLine(to: CGPoint(x: 352, y: BikeArt.floorY))
            ctx.stroke(floor, with: .color(Pal.bg3), lineWidth: 1.3)

            for (i, path) in BikeArt.parts.enumerated() {
                if i == BikeArtData.tankIndex { drawTank(&ctx); continue }
                let tone = BikeArt.tones[BikeArtData.tones[i]]
                ctx.fill(path, with: .color(tone.fill), style: FillStyle(eoFill: true))
                ctx.stroke(path, with: .color(tone.edge), style: StrokeStyle(lineWidth: tone.width, lineCap: .round, lineJoin: .round))
            }
            for path in BikeArt.outline {
                ctx.stroke(path, with: .color(BikeArt.line), style: StrokeStyle(lineWidth: 1.3, lineCap: .round, lineJoin: .round))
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

/// Parses the absolute M, L, C and Z commands the traced drawing uses.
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
