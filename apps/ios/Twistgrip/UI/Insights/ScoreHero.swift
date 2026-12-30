import SwiftUI
import TwistgripRides

/// One of the seven scores the overall is made of: its name under a bar, its full name, what raises it, and the one
/// thing to do about it. Android's `insights/RiderScoreCard.kt`, in the same words.
private enum Part: String, CaseIterable, Identifiable {
    case smooth = "Smooth", throttle = "Throttle", gear = "Gear", steady = "Steady", eco = "Fuel", stops = "Braking", anticipation = "Roll-off"
    var id: String { rawValue }

    var words: (label: String, advice: String, line: String) {
        switch self {
        case .smooth: ("Smoothness", "Ease the speed on and off", "Open and close the throttle over a moment, not in a snap.")
        case .throttle: ("Throttle", "Hold the grip steadier", "A steady wrist holds the same speed on less fuel.")
        case .gear: ("Gear choice", "Match the gear to the speed", "Drop a gear to pull, go up one to cruise.")
        case .steady: ("Steady cruising", "Hold your cruising speed", "On an open stretch, pick a speed and stay on it.")
        case .eco: ("Economy", "Ride in the fuel-friendly zone", "Cruise at a moderate speed in a high gear.")
        case .stops: ("Stop smoothness", "Squeeze the brake on", "Build the brake up over a moment, don't grab it.")
        case .anticipation: ("Anticipation", "Roll off earlier", "Shut the throttle a moment before you brake.")
        }
    }

    func of(_ m: RiderMetrics?) -> Int? {
        switch self {
        case .smooth: m?.smooth
        case .throttle: m?.throttle
        case .gear: m?.gearFit
        case .steady: m?.steady
        case .eco: m?.eco
        case .stops: m?.stopSmooth
        case .anticipation: m?.anticipation
        }
    }

    static let good = 75
    /// Below this a score is drawn as a warning.
    static let low = 45

    /// Where to get to. Every other brake press after a shut throttle is already good going.
    func aim(_ score: Int) -> Int { self == .anticipation ? (score < 50 ? 50 : 80) : Self.good }
    func text(_ v: Int) -> String { self == .anticipation ? Self.oneIn(v) : "\(v)" }

    /// "1 in 4" for how often the throttle was shut before the brake.
    private static func oneIn(_ pct: Int) -> String {
        pct <= 0 ? "Never" : pct <= 50 ? "1 in \(Int((100 / Double(pct)).rounded()))" : "\(Int((Double(pct) / 10).rounded())) in 10"
    }
}

private func tone(_ score: Int, _ usual: Color) -> Color { score < Part.low ? Pal.amber : usual }

/// The month's score on the rev gauge's arc with last month's marked, what was ridden, the seven parts, and the one to
/// work on.
struct ScoreHero: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let data: Insights
    let previous: RiderMetrics?
    let last: Date
    @State private var open = LaunchArgs.has("-openScore")

    private var scores: [(part: Part, score: Int)] { Part.allCases.compactMap { p in p.of(data.rider).map { (part: p, score: $0) } } }

    var body: some View {
        let overall = data.rider?.overall, before = overall == nil ? nil : previous?.overall
        let weakest = scores.min { $0.score < $1.score }.flatMap { $0.score < Part.good ? $0 : nil }
        VStack(spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text("Rider score").labelStyle()
                Spacer()
                if let overall, let before, overall != before {
                    Text("\(overall > before ? "▲" : "▼") \(abs(overall - before))")
                        .font(TGFont.archivo(13, weight: 500)).foregroundStyle(overall > before ? Pal.volt : Pal.amber)
                        .accessibilityLabel("\(overall > before ? "Up" : "Down") \(abs(overall - before)) since \(InsightText.month(last))")
                }
            }
            ZStack(alignment: .bottom) {
                ScoreArc(score: overall, last: before, lastName: InsightText.shortMonth(last).uppercased())
                // It belongs to the drawing around it, so it keeps its size when text grows.
                Text(overall.map { "\($0)" } ?? "–").font(TGFont.archivo(92, width: 66, weight: 700).fixed).monospacedDigit()
                    .foregroundStyle(overall == nil ? Pal.tx4 : Pal.tx1).padding(.bottom, 14)
            }
            .aspectRatio(300 / 196, contentMode: .fit)
            .frame(maxWidth: 300)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(overall.map { "Rider score \($0) out of 100" + (before.map { ", \($0) in \(InsightText.month(last))" } ?? "") } ?? "No rider score yet")
            Facts(facts: [
                Fact(label: "km", value: InsightText.km(data.km)), Fact(label: data.rides == 1 ? "ride" : "rides", value: data.rides.formatted()),
                Fact(label: "hours", value: data.ridingS < 36_000 ? Fmt.km(data.ridingS / 3600) : Int((data.ridingS / 3600).rounded()).formatted()),
            ], numberFirst: true)
            .padding(.top, 4)
            Button { open = true } label: { lights.contentShape(Rectangle()) }
                .buttonStyle(.plain).disabled(scores.isEmpty).padding(.top, 18)
                .accessibilityHint("Shows all seven parts of the score")
            if let weakest { workOn(weakest.part, weakest.score).padding(.top, 14) }
        }
        .card()
        .sheet(isPresented: $open) { ScoreSheet(scores: scores, weakest: weakest, previous: previous, last: last) }
    }

    private func workOn(_ p: Part, _ s: Int) -> some View {
        Button { open = true } label: {
            HStack(spacing: 6) {
                Text(p.words.advice).font(TGFont.archivo(15, weight: 600)).foregroundStyle(Pal.tx1).multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Figures(value: p.text(s), size: 20, color: tone(s, Pal.tx1)).fixedSize()
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Pal.tx3)
                Figures(value: p.text(p.aim(s)), size: 20).fixedSize()
            }
            .padding(.horizontal, 14).padding(.vertical, 8)
            .frame(minHeight: 56)
            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 14))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Work on \(p.words.label). \(p.words.advice). Now \(p.text(s)), aim for \(p.text(p.aim(s)))")
    }

    /// Seven bars of ten lights. At a large text size, seven rows.
    @ViewBuilder private var lights: some View {
        if large {
            VStack(spacing: Space.s8) {
                ForEach(Part.allCases) { p in
                    let v = p.of(data.rider)
                    HStack {
                        InsightText.small(p.rawValue, Pal.tx2)
                        Spacer(minLength: 8)
                        Meter(share: Double(v ?? 0) / 100, color: tone(v ?? 100, Pal.tx2)).frame(width: 72)
                        number(v).frame(minWidth: 48, alignment: .trailing)
                    }
                    .modifier(Said(part: p, score: v))
                }
            }
        } else {
            HStack(spacing: 0) {
                ForEach(Part.allCases) { p in
                    let v = p.of(data.rider), on = Int((Double(v ?? 0) / 10).rounded())
                    VStack(spacing: 0) {
                        VStack(spacing: 3) {
                            ForEach(0..<10, id: \.self) { i in
                                RoundedRectangle(cornerRadius: 1.5).fill(9 - i < on ? tone(v ?? 100, Pal.tx2) : Pal.bg3).frame(width: 26, height: 5)
                            }
                        }
                        number(v).padding(.top, 6)
                        Text(p.rawValue).font(TGFont.archivo(11, weight: 500)).foregroundStyle(Pal.tx3).lineLimit(1).minimumScaleFactor(0.7)
                    }
                    .frame(maxWidth: .infinity)
                    .modifier(Said(part: p, score: v))
                }
            }
        }
    }

    private func number(_ v: Int?) -> some View {
        Text(v.map { "\($0)" } ?? "–").font(TGFont.archivo(17, width: 66, weight: 700)).monospacedDigit().foregroundStyle(v.map { tone($0, Pal.tx1) } ?? Pal.tx4).lineLimit(1)
    }

    private struct Said: ViewModifier {
        let part: Part
        let score: Int?
        func body(content: Content) -> some View {
            content.accessibilityElement(children: .ignore).accessibilityLabel(score.map { "\(part.words.label) \($0) out of 100" } ?? "\(part.words.label), no score yet")
        }
    }
}

/// The one thing to do, where it stands and where to get to, then every part against last month.
private struct ScoreSheet: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let scores: [(part: Part, score: Int)]
    let weakest: (part: Part, score: Int)?
    let previous: RiderMetrics?
    let last: Date

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(weakest?.part.words.advice ?? "Little to fix").font(TGFont.archivo(26, width: 112, weight: 700)).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
                Text(weakest?.part.words.line ?? "Every part of your score is good.").font(TGFont.archivo(15)).foregroundStyle(Pal.tx2).padding(.top, 4)
                if let (p, s) = weakest {
                    HStack(alignment: .top, spacing: Space.s12) {
                        goal("Now", p.text(s), s, tone(s, Pal.tx1), tone(s, Pal.tx2))
                        goal("Aim", p.text(p.aim(s)), p.aim(s), Pal.tx1, Pal.tx2)
                    }
                    .padding(.top, 18)
                }
                CardLine(gap: 18)
                HStack {
                    Text(scores.count == Part.allCases.count ? "All seven" : "Every part").labelStyle()
                    Spacer()
                    if previous != nil {
                        Rectangle().fill(Pal.tx1).frame(width: 2, height: 12).accessibilityHidden(true)
                        Text(InsightText.shortMonth(last)).labelStyle()
                    }
                }
                .padding(.bottom, 6)
                ForEach(scores.sorted { $0.score > $1.score }, id: \.part) { row($0.part, $0.score) }
                InsightText.small("A guide, not a measurement of the bike. Hard stops, 0.5\u{00A0}g and over, take up to 15 points off.").padding(.top, 14)
            }
            .padding(.horizontal, Space.s20).padding(.top, 28).padding(.bottom, Space.s24)
        }
        .background(Pal.bg1)
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func goal(_ label: String, _ value: String, _ score: Int, _ color: Color, _ bar: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Stat(label: label, value: value, size: 36, color: color)
            Meter(share: Double(score) / 100, color: bar)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func row(_ p: Part, _ s: Int) -> some View {
        let was = p.of(previous), change = was.map { s - $0 } ?? 0
        return HStack(spacing: 0) {
            Text(p.rawValue).font(TGFont.archivo(14, weight: 500)).foregroundStyle(Pal.tx1).lineLimit(1).frame(width: large ? nil : 72, alignment: .leading)
            if large { Spacer(minLength: 8) }
            Meter(share: Double(s) / 100, color: tone(s, Pal.tx2), tick: was.map { Double($0) / 100 }).frame(width: large ? 64 : nil)
            Text("\(s)").font(TGFont.archivo(18, width: 66, weight: 700)).monospacedDigit().foregroundStyle(tone(s, Pal.tx1)).frame(width: large ? 52 : 40, alignment: .trailing)
            if previous != nil {
                InsightText.small(change == 0 ? "" : change > 0 ? "+\(change)" : "−\(-change)").lineLimit(1).frame(width: large ? 60 : 40, alignment: .trailing)
            }
        }
        .frame(minHeight: 36)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(p.words.label) \(s) out of 100" + (change == 0 ? "" : ", \(change > 0 ? "up" : "down") \(abs(change)) since \(InsightText.month(last))"))
    }
}
