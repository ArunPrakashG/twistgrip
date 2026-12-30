import SwiftUI
import TwistgripRides

/*
 Insights' charts, Android's `insights/InsightCharts.kt`. Each is drawn on one Canvas and says nothing to VoiceOver
 itself: the tile or card around it carries the words. The room under a chart grows with the text size.
 */

/// The fonts a chart writes with, at the rider's text size.
@MainActor
struct Ink {
    let label: Font
    let number: Font
    /// Room for a line of labels under a chart.
    let foot: CGFloat

    init(_ setting: DynamicTypeSize) {
        let small = TGFont.archivo(10, width: 87, weight: 600)
        label = TGFont.font(small, at: setting)
        number = TGFont.font(TGFont.archivo(14, width: 66, weight: 700), at: setting)
        foot = small.points(at: setting) * 1.4 + 2
    }
}

/// A label under a chart, `at` a share of its width; `align` is 0 to start there, 1 to end, 0.5 to sit over it.
struct Foot {
    let at: Double
    let text: String
    var align = 0.5
}

extension GraphicsContext {
    /// `text` with its `align` point at `x`, its top at `y` or its bottom when `above`, and never outside the canvas.
    /// Returns where it went.
    @discardableResult
    func write(_ text: String, _ font: Font, _ color: Color, x: CGFloat, y: CGFloat, align: Double = 0.5, above: Bool = false, in size: CGSize, on patch: Color? = nil) -> CGRect {
        let r = resolve(Text(text).font(font).foregroundStyle(color))
        let s = r.measure(in: CGSize(width: 10_000, height: 1_000))
        let box = CGRect(x: max(0, min(x - s.width * align, size.width - s.width)), y: above ? y - s.height : y, width: s.width, height: s.height)
        if let patch { fill(Path(box.insetBy(dx: -3, dy: 0)), with: .color(patch)) }
        draw(r, in: box)
        return box
    }

    func feet(_ feet: [Foot], _ font: Font, top: CGFloat, in size: CGSize) {
        for f in feet { write(f.text, font, Pal.tx3, x: f.at * size.width, y: top, align: f.align, in: size) }
    }

    func bar(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ r: CGFloat, _ color: Color) {
        fill(Path(roundedRect: CGRect(x: x, y: y, width: w, height: h), cornerRadius: min(r, w / 2, h / 2)), with: .color(color))
    }

    func line(_ a: CGPoint, _ b: CGPoint, _ color: Color, _ width: CGFloat = 1, dash: [CGFloat] = []) {
        stroke(Path { $0.move(to: a); $0.addLine(to: b) }, with: .color(color), style: StrokeStyle(lineWidth: width, lineCap: dash.isEmpty ? .round : .butt, dash: dash))
    }

    func dot(_ at: CGPoint, _ r: CGFloat, _ color: Color) {
        fill(Path(ellipseIn: CGRect(x: at.x - r, y: at.y - r, width: r * 2, height: r * 2)), with: .color(color))
    }
}

private func polyline(_ points: [CGPoint]) -> Path { Path { $0.addLines(points) } }
private let rounded = StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round)

/// Bars that show a difference, not a share: the lowest still stands a quarter high. Values within a fifth of the highest
/// don't fill the scale, so a difference too small to matter doesn't look like one.
func spread(_ values: [Double]) -> [Double] {
    guard let low = values.min(), let high = values.max() else { return [] }
    let range = max(high - low, high / 5)
    return values.map { range > 0 ? 1 - 0.75 * (high - $0) / range : 1 }
}

/// Bars of `heights` from 0 to 1; a nil one is only a stub. `over` is written above a bar.
struct BarChart: View {
    @Environment(\.dynamicTypeSize) private var setting
    let heights: [Double?]
    var height: CGFloat = 38
    var share = 0.68
    var widest: CGFloat = 44
    var feet: [Foot] = []
    var over: [String] = []
    /// The colour of each figure over its bar, when it isn't the usual one.
    var overColor: (Int) -> Color = { _ in Pal.tx1 }
    let color: (Int) -> Color

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, size in
            let slot = size.width / CGFloat(max(1, heights.count)), w = min(slot * share, widest), r = min(w / 3, 6)
            for (i, v) in heights.enumerated() {
                let full: Double = min(max(v ?? 0, 0), 1), h: CGFloat = max(3, height * full)
                ctx.bar(CGFloat(i) * slot + (slot - w) / 2, height - h, w, h, r, v == nil ? Pal.bg3 : color(i))
                if i < over.count { ctx.write(over[i], ink.number, overColor(i), x: (CGFloat(i) + 0.5) * slot, y: height - h - 3, above: true, in: size) }
            }
            ctx.feet(feet, ink.label, top: height + 4, in: size)
        }
        .frame(height: height + (feet.isEmpty ? 0 : ink.foot + 2))
        .accessibilityHidden(true)
    }
}

/// Shares of a whole, side by side.
struct SharesBar: View {
    let parts: [(share: Int, color: Color)]
    var height: CGFloat = 14

    var body: some View {
        Canvas { ctx, size in
            let shown = parts.filter { $0.share > 0 }
            let room = size.width - 3 * CGFloat(shown.count - 1), total = CGFloat(max(1, shown.reduce(0) { $0 + $1.share }))
            var x: CGFloat = 0
            for p in shown {
                let w = max(2, room * CGFloat(p.share) / total)
                ctx.bar(x, 0, w, size.height, 5, p.color)
                x += w + 3
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// A bar from 0 to 1, with a tick where it stood before.
struct Meter: View {
    let share: Double
    var color = Pal.tx2
    var tick: Double? = nil

    var body: some View {
        Canvas { ctx, size in
            let y = (size.height - 8) / 2
            ctx.bar(0, y, size.width, 8, 4, Pal.bg3)
            if share > 0 { ctx.bar(0, y, max(8, size.width * min(share, 1)), 8, 4, color) }
            if let tick {
                let x = min(max(size.width * tick, 1), size.width - 1)
                ctx.line(CGPoint(x: x, y: 1), CGPoint(x: x, y: size.height - 1), Pal.tx1, 2)
            }
        }
        .frame(height: 16)
        .accessibilityHidden(true)
    }
}

/// What a hard stop needs, filled, against what the rider takes, marked.
struct StopBar: View {
    let hardM, youM, mostM: Double
    var height: CGFloat = 26

    var body: some View {
        Canvas { ctx, size in
            let room = size.width - 3, you = room * youM / mostM, y = (size.height - 12) / 2
            ctx.bar(0, y, you, 12, 6, Pal.bg3)
            ctx.bar(0, y, min(room * hardM / mostM, size.width), 12, 6, Pal.tx2)
            ctx.line(CGPoint(x: you, y: 2), CGPoint(x: you, y: size.height - 2), Pal.volt, 3)
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// Heights along a ride, with its highest point marked.
struct HeightChart: View {
    @Environment(\.dynamicTypeSize) private var setting
    let heights: [Double]
    var height: CGFloat = 38
    var foot: String? = nil

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, size in
            if heights.count >= 2, let low = heights.min(), let high = heights.max() {
                let r: CGFloat = 4, range = max(high - low, 20)
                let points = heights.enumerated().map { i, v in
                    CGPoint(x: size.width * CGFloat(i) / CGFloat(heights.count - 1), y: height - r - (v - low) / range * (height - r * 2))
                }
                var ground = polyline(points)
                ground.addLine(to: CGPoint(x: size.width, y: height))
                ground.addLine(to: CGPoint(x: 0, y: height))
                ctx.fill(ground, with: .color(Pal.bg4))
                ctx.stroke(polyline(points), with: .color(Pal.tx2), style: StrokeStyle(lineWidth: 2, lineJoin: .round))
                if let top = points.min(by: { $0.y < $1.y }) { ctx.dot(CGPoint(x: min(max(top.x, r), size.width - r), y: top.y), r, Pal.volt) }
            }
            if let foot { ctx.write(foot, ink.label, Pal.tx3, x: 0, y: height + 4, align: 0, in: size) }
        }
        .frame(height: height + (foot == nil ? 0 : ink.foot + 2))
        .accessibilityHidden(true)
    }
}

/// A ride's line, north up, with the roads that were new to the rider in the accent.
struct RoadLine: View {
    let sketch: RoadMap.Sketch
    var height: CGFloat = 52

    var body: some View {
        Canvas { ctx, size in
            let scale = min((size.width - 8) / max(sketch.widthM, 1), (size.height - 8) / max(sketch.heightM, 1))
            let left = (size.width - sketch.widthM * scale) / 2, top = (size.height - sketch.heightM * scale) / 2
            // The new parts go on top, so a known road that crosses one doesn't cut it.
            for new in [false, true] {
                for part in sketch.parts where part.new == new {
                    ctx.stroke(polyline(part.points.map { CGPoint(x: left + $0.x * scale, y: top + $0.y * scale) }), with: .color(new ? Pal.volt : Pal.bg4),
                               style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
                }
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// Riding by hour of the day, with the hours the sun is down shaded.
struct DayBars: View {
    @Environment(\.dynamicTypeSize) private var setting
    let hourS: [Double]
    let daylight: (rise: Double, set: Double)?
    var height: CGFloat = 38

    var body: some View {
        let ink = Ink(setting)
        let names = [0, 6, 12, 18].map { Hour.short($0) }
        Canvas { ctx, size in
            let slot = size.width / 24, most = max(hourS.max() ?? 0, 1), pad: CGFloat = 3
            if let daylight {
                ctx.bar(0, 0, slot * daylight.rise, height, 6, Pal.bg2)
                ctx.bar(slot * daylight.set, 0, size.width - slot * daylight.set, height, 6, Pal.bg2)
            }
            for (h, s) in hourS.enumerated() {
                let tall = s > 0 ? 6 + (height - pad * 2 - 6) * s / most : 3, w = slot * 0.76
                ctx.bar(CGFloat(h) * slot + (slot - w) / 2, height - pad - tall, w, tall, min(w / 3, 3), s == 0 ? Pal.bg3 : s == most ? Pal.volt : Pal.tx2)
            }
            for (i, name) in names.enumerated() {
                ctx.write(name, ink.label, Pal.tx3, x: i == 0 ? 0 : slot * (CGFloat(i * 6) + 0.5), y: height + 4, align: i == 0 ? 0 : 0.5, in: size)
            }
        }
        .frame(height: height + ink.foot + 2)
        .accessibilityHidden(true)
    }
}

/// Months in a line against the usual, dashed. The last one is the month shown.
struct MonthLine: View {
    @Environment(\.dynamicTypeSize) private var setting
    let values: [Double?]
    let labels: [String]
    let usual: Double
    let usualText, nowText: String

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, size in
            let shown = values.compactMap { $0 } + [usual]
            guard let least = shown.min(), let most = shown.max() else { return }
            // Months much alike stay a level line in the middle, not a jagged one.
            let range = max(most - least, most / 5 + 0.1), low = least - (range - (most - least)) / 2
            let bottom: CGFloat = 76, top = 10 + ink.foot, edge: CGFloat = 16
            func x(_ i: Int) -> CGFloat { edge + (size.width - edge * 2) * CGFloat(i) / CGFloat(max(1, values.count - 1)) }
            func y(_ v: Double) -> CGFloat { bottom - (v - low) / range * (bottom - top) }
            ctx.line(CGPoint(x: 0, y: y(usual)), CGPoint(x: size.width, y: y(usual)), Pal.tx4, dash: [4, 4])
            // Away from this month's number, which stands above its dot.
            if (values.last ?? nil) ?? usual >= usual { ctx.write(usualText, ink.label, Pal.tx3, x: size.width, y: y(usual) + 8, align: 1, in: size) }
            else { ctx.write(usualText, ink.label, Pal.tx3, x: 0, y: y(usual) - 3, align: 0, above: true, in: size) }
            var from: CGPoint?
            for (i, v) in values.enumerated() {
                guard let v else { continue }
                let at = CGPoint(x: x(i), y: y(v))
                if let from { ctx.line(from, at, Pal.tx2, 2.5) }
                from = at
            }
            for (i, v) in values.enumerated() {
                let last = i == values.count - 1
                if let v {
                    let at = CGPoint(x: x(i), y: y(v))
                    ctx.dot(at, last ? 8 : 6, Pal.bg1)
                    ctx.dot(at, last ? 6 : 4, last ? Pal.volt : Pal.tx2)
                    // On its own patch, or the usual's line would run through it.
                    if last { ctx.write(nowText, ink.number, Pal.tx1, x: at.x, y: at.y - 9, above: true, in: size, on: Pal.bg1) }
                }
                ctx.write(labels[i], ink.label, last ? Pal.tx1 : Pal.tx3, x: x(i), y: 96, in: size)
            }
        }
        .frame(height: 96 + ink.foot)
        .accessibilityHidden(true)
    }
}

/// An engine warming up, from where it started to where it settles, and a ride that ended before it got there.
struct WarmChart: View {
    @Environment(\.dynamicTypeSize) private var setting
    let warmed, gaveUp: [(minutes: Double, share: Double)]

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, size in
            let bottom: CGFloat = 122, left: CGFloat = 6, warmY = 8 + ink.foot
            let most = max(4, ((warmed + gaveUp).map(\.minutes).max() ?? 1) + 1)
            func at(_ minutes: Double, _ share: Double) -> CGPoint {
                CGPoint(x: left + (size.width - left) * minutes / most, y: bottom - 4 - (bottom - 4 - warmY) * min(max(share, 0), 1))
            }
            if let done = warmed.first(where: { $0.share >= 1 }) { ctx.bar(left, 0, at(done.minutes, 1).x - left, bottom, 8, Pal.bg2) }
            ctx.line(CGPoint(x: left, y: warmY), CGPoint(x: size.width, y: warmY), Pal.tx4, dash: [4, 4])
            ctx.write("WARM", ink.label, Pal.tx3, x: size.width, y: warmY - 3, align: 1, above: true, in: size)
            for (points, tone) in [(warmed, Pal.tx2), (gaveUp, Pal.amber)] where points.count > 1 {
                ctx.stroke(polyline(points.map { at($0.minutes, $0.share) }), with: .color(tone), style: rounded)
            }
            if let end = gaveUp.last {
                let o = at(end.minutes, end.share)
                ctx.dot(o, 5, Pal.amber)
                ctx.write("ENDED COLD", ink.label, Pal.amber, x: o.x + 10, y: o.y, align: 0, in: size)
            }
            for m in stride(from: 0, through: Int(most), by: most > 24 ? 5 : most > 10 ? 2 : 1) {
                ctx.write("\(m)", ink.label, Pal.tx3, x: at(Double(m), 0).x, y: bottom + 4, align: m == 0 ? 0 : 0.5, in: size)
            }
        }
        .frame(height: 124 + ink.foot)
        .accessibilityHidden(true)
    }
}

/// The rider score on the rev gauge's own arc. `last` is last month's, as a notch named `lastName`.
struct ScoreArc: View {
    @Environment(\.dynamicTypeSize) private var setting
    let score, last: Int?
    let lastName: String

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, size in
            // Drawn for 300 by 196 and scaled to what there is, a little smaller when large text needs the room beside it.
            let name = ctx.resolve(Text(lastName).font(ink.label)).measure(in: CGSize(width: 1_000, height: 1_000))
            let u = min(size.width / 300, (size.width / 2 - name.width) / 130)
            let mid = CGPoint(x: size.width / 2, y: ink.foot + 128 * size.width / 300), r = 112 * u
            func on(_ radius: CGFloat, _ v: Double) -> CGPoint {
                let a = Angle.degrees(150 + 240 * v / 100).radians
                return CGPoint(x: mid.x + radius * cos(a), y: mid.y + radius * sin(a))
            }
            func arc(to v: Double, _ color: Color) {
                let p = Path { $0.addArc(center: mid, radius: r, startAngle: .degrees(150), endAngle: .degrees(150 + 240 * v / 100), clockwise: false) }
                ctx.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: 16 * u, lineCap: .round))
            }
            arc(to: 100, Pal.bg3)
            if let score, score > 0 { arc(to: Double(score), Pal.volt) }
            for v in stride(from: 0, through: 100, by: 10) {
                ctx.line(on(r - 16 * u, Double(v)), on(r - (v % 50 == 0 ? 25 : 21) * u, Double(v)), v % 50 == 0 ? Pal.tx4 : Pal.bg4, 2 * u)
            }
            guard let last else { return }
            let a = on(r - 11 * u, Double(last)), b = on(r + 13 * u, Double(last))
            ctx.line(a, b, Pal.bg1, 7 * u)
            ctx.line(a, b, Pal.tx1, 3 * u)
            // Just past the notch, whichever way it points, and clear of the figures underneath.
            let turn = Angle.degrees(150 + 240 * Double(last) / 100).radians
            let at = on(r + 18 * u + (name.width * abs(cos(turn)) + name.height * abs(sin(turn))) / 2, Double(last))
            ctx.write(lastName, ink.label, Pal.tx3, x: at.x, y: min(at.y - name.height / 2, size.height - ink.foot), in: size)
        }
        .padding(.top, -ink.foot) // for the name at the top of the arc
        .accessibilityHidden(true)
    }
}

/// Half a dial, filled to `pct`.
struct HalfDial: View {
    let pct: Int

    var body: some View {
        Canvas { ctx, size in
            let r = min(size.width / 2, size.height) - 12, mid = CGPoint(x: size.width / 2, y: size.height - 6)
            for (to, color) in [(100, Pal.bg3), (min(pct, 100), Pal.tx2)] where to > 0 {
                let p = Path { $0.addArc(center: mid, radius: r, startAngle: .degrees(180), endAngle: .degrees(180 + 1.8 * Double(to)), clockwise: false) }
                ctx.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: 12, lineCap: .round))
            }
        }
        .accessibilityHidden(true)
    }
}

/// Each ride as a dot, average speed while moving across and km/L up. The one picked is in the accent.
struct RideScatter: View {
    @Environment(\.dynamicTypeSize) private var setting
    let rides: [MonthEconomy.Each]
    let picked: Date

    var body: some View {
        let ink = Ink(setting)
        Canvas { ctx, full in
            let size = CGSize(width: full.width, height: full.height - ink.foot - 4), left = ink.foot + 12
            let speeds = rides.map(\.movingKmh), eco = rides.map(\.kmPerLitre)
            guard let slow = speeds.min(), let fast = speeds.max(), let least = eco.min(), let best = eco.max() else { return }
            let minX = (slow / 10).rounded(.down) * 10, maxX = max(minX + 10, (fast / 10).rounded(.up) * 10)
            // Round steps, few enough to read.
            let low = least - 0.5, high = best + 0.5
            let step = [1.0, 2, 5, 10, 20, 50].first { (high / $0).rounded(.up) - (low / $0).rounded(.down) <= 4 } ?? 100
            let minY = (low / step).rounded(.down) * step, maxY = (high / step).rounded(.up) * step
            func at(_ e: MonthEconomy.Each) -> CGPoint {
                CGPoint(x: left + (e.movingKmh - minX) / (maxX - minX) * (size.width - left), y: (1 - (e.kmPerLitre - minY) / (maxY - minY)) * size.height)
            }
            let lines = Int(((maxY - minY) / step).rounded())
            for k in 0...lines {
                let y = size.height * CGFloat(k) / CGFloat(lines)
                ctx.line(CGPoint(x: left, y: y), CGPoint(x: size.width, y: y), Pal.tx1.opacity(0.05))
                ctx.write("\(Int((maxY - step * Double(k)).rounded()))", ink.label, Pal.tx3, x: 0, y: min(max(y - ink.foot / 2, 0), size.height - ink.foot), align: 0, in: full)
            }
            for e in rides { ctx.dot(at(e), min(9, 3 + e.km / 14), Pal.tx4) }
            if let e = rides.first(where: { $0.id == picked }) {
                let o = at(e)
                ctx.line(CGPoint(x: left, y: o.y), o, Pal.volt.opacity(0.5))
                ctx.line(o, CGPoint(x: o.x, y: size.height), Pal.volt.opacity(0.5))
                ctx.dot(o, 14, Pal.volt.opacity(0.25))
                ctx.dot(o, 9, Pal.volt)
            }
            ctx.write("\(Int(minX))", ink.label, Pal.tx3, x: left, y: size.height + 4, align: 0, in: full)
            ctx.write("AVERAGE SPEED, KM/H", ink.label, Pal.tx3, x: (left + size.width) / 2, y: size.height + 4, in: full)
            ctx.write("\(Int(maxX))", ink.label, Pal.tx3, x: size.width, y: size.height + 4, align: 1, in: full)
        }
        .frame(height: 204 + ink.foot)
        .accessibilityLabel("Economy by average speed while moving, \(rides.count) rides")
    }
}

/// Each upshift by its speed and revs, over a line for each gear.
struct ShiftChart: View {
    @Environment(\.dynamicTypeSize) private var setting
    let shifts: [RideCounts.Shift]
    let ratios: [Int: Double]
    /// The rpm the shift light is set to.
    let light: Int
    /// A busy month has thousands of shifts: an even spread of them is drawn.
    private static let most = 300

    var body: some View {
        let ink = Ink(setting)
        let dots = shifts.count <= Self.most ? shifts : (0..<Self.most).map { shifts[$0 * shifts.count / Self.most] }
        let top = Double((max(10_000, light + 1_000, (shifts.map(\.rpm).max() ?? 0) + 500) + 999) / 1000 * 1000)
        Canvas { ctx, full in
            let size = CGSize(width: full.width, height: full.height - ink.foot - 4), left = ink.foot + 12, bottom = size.height - 2
            func at(_ kmh: Double, _ rpm: Double) -> CGPoint { CGPoint(x: left + kmh / 120 * (size.width - left), y: bottom - rpm / top * bottom) }
            let step = top > 10_000 ? 3_000 : 2_000
            for rpm in stride(from: step, to: Int(top), by: step) {
                let y = at(0, Double(rpm)).y
                ctx.line(CGPoint(x: left, y: y), CGPoint(x: size.width, y: y), Pal.tx1.opacity(0.05))
                ctx.write("\(rpm / 1000)K", ink.label, Pal.tx3, x: 0, y: y - ink.foot / 2, align: 0, in: full)
            }
            for ratio in ratios.values {
                let end = min(120, top * ratio / 1000)
                ctx.line(at(0, 0), at(end, end * 1000 / ratio), Pal.tx1.opacity(0.18))
            }
            var mark = Path()
            mark.move(to: at(0, Double(light)))
            mark.addLine(to: CGPoint(x: size.width, y: at(0, Double(light)).y))
            ctx.stroke(mark, with: .color(Pal.amber), style: StrokeStyle(lineWidth: 1, dash: [5, 4]))
            for s in dots { ctx.dot(at(min(Double(s.kmh), 120), Double(s.rpm)), 2.5, Pal.volt.opacity(0.7)) }
            ctx.line(CGPoint(x: left, y: bottom), CGPoint(x: size.width, y: bottom), Pal.tx1.opacity(0.15))
            for v in [0, 40, 80, 120] {
                ctx.write(v == 120 ? "120 KM/H" : "\(v)", ink.label, Pal.tx3, x: at(Double(v), 0).x, y: size.height + 4, align: v == 0 ? 0 : v == 120 ? 1 : 0.5, in: full)
            }
        }
        .aspectRatio(1.5, contentMode: .fit)
        .accessibilityLabel("Upshifts by speed and rpm")
    }
}

/// The hours of the day ridden in, midnight at the top.
struct HourDial: View {
    @Environment(\.dynamicTypeSize) private var setting
    let hourS: [Double]

    var body: some View {
        let ink = Ink(setting)
        ZStack {
            Canvas { ctx, size in
                let mid = CGPoint(x: size.width / 2, y: size.height / 2), inner = size.width * 0.27, outer = size.width * 0.44
                let most = max(hourS.max() ?? 0, 1)
                for (h, s) in hourS.enumerated() {
                    let a = Double(h) / 24 * 2 * .pi - .pi / 2
                    func on(_ r: CGFloat) -> CGPoint { CGPoint(x: mid.x + r * cos(a), y: mid.y + r * sin(a)) }
                    if s > 0 { ctx.line(on(inner), on(inner + (outer - inner) * (0.25 + 0.75 * s / most)), Pal.volt, 5) } else { ctx.dot(on(inner + 4), 2, Pal.bg3) }
                }
            }
            .padding(max(0, ink.foot - Ink(.large).foot)) // the hours around it grow with the text
            VStack { hour("00", ink.label); Spacer(); hour("12", ink.label) }
            HStack { hour("18", ink.label); Spacer(); hour("06", ink.label) }
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Riding by hour of day")
    }

    private func hour(_ text: String, _ font: Font) -> some View { Text(text).font(font).foregroundStyle(Pal.tx3) }
}

/// Hours of the day, in the clock the rider's phone is set to.
enum Hour {
    static let twentyFour = !(DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current) ?? "").contains("a")

    static func name(_ h: Int) -> String {
        let h = (h + 24) % 24
        return twentyFour ? String(format: "%02d", h) : "\(h % 12 == 0 ? 12 : h % 12) \(h < 12 ? "AM" : "PM")"
    }

    /// Under a chart: "6 AM", "NOON" or "06".
    static func short(_ h: Int) -> String { h == 12 && !twentyFour ? "NOON" : name(h) }

    /// "7–8 AM", "11 AM–12 PM" or "07–08".
    static func span(_ h: Int) -> String {
        let from = name(h), to = name(h + 1)
        return !twentyFour && from.suffix(2) == to.suffix(2) ? "\(from.dropLast(3))–\(to)" : "\(from)–\(to)"
    }

    /// "7:30 AM" or "07:30".
    static func minute(_ m: Int) -> String {
        let h = m / 60 % 24
        return twentyFour ? String(format: "%02d:%02d", h, m % 60) : String(format: "%d:%02d %@", h % 12 == 0 ? 12 : h % 12, m % 60, h < 12 ? "AM" : "PM")
    }
}
