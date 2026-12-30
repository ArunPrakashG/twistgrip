import SwiftUI
import TwistgripRides

/// The words for the efficiency score, Android's `EfficiencyScoreCard.kt`.
private extension EfficiencyScore.Part {
    var label: String {
        switch self {
        case .eco: "Efficiency"
        case .smooth: "Smoothness"
        case .throttle: "Throttle"
        case .steady: "Steady cruising"
        case .anticipation: "Anticipation"
        case .stopSmooth: "Stop smoothness"
        case .engineBraking: "Engine braking"
        case .gearFit: "Gear choice"
        case .shifts: "Shifts"
        }
    }

    var hint: String {
        switch self {
        case .eco: "Speed, revs and throttle that suit the bike. Counts the most"
        case .smooth: "Speed eased up and down, not jerked"
        case .throttle: "A calm twist-grip from second to second"
        case .steady: "Speed held on open stretches"
        case .anticipation: "Throttle shut before the brake goes on"
        case .stopSmooth: "Brake squeezed on evenly, not grabbed"
        case .engineBraking: "Slowing in gear with the brake off. Best guess, the clutch isn't visible"
        case .gearFit: "No lugging, no screaming"
        case .shifts: "Where gear changes landed. Best guess from one reading a second"
        }
    }
}

private extension BikeEfficiency {
    /// What a bike without a score is still waiting for.
    var waits: String {
        // Past both marks and still no score: the rides are there, the readings in them aren't.
        EfficiencyScore.enoughRiding(km: km, rides: rides) ? "Too few readings recorded"
            : "\(Int(km)) of \(Int(EfficiencyScore.minKm))\u{00A0}km · " + (rides < EfficiencyScore.minRides ? "\(rides) of \(EfficiencyScore.minRides) rides" : "\(rides) rides")
    }

    @MainActor func name(_ bikes: Bikes) -> String { bikes.all.first { $0.key == bike }?.name ?? "Your bike" }
}

/// A share of a width, for a score out of 100.
private struct ScoreBar: View {
    let score: Int
    let color: Color
    var height: CGFloat = 5
    var body: some View {
        GeometryReader { g in
            Capsule().fill(Pal.bg3).overlay(alignment: .leading) { if score > 0 { Capsule().fill(color).frame(width: max(height, g.size.width * CGFloat(min(score, 100)) / 100)) } }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// One bike's 90-day efficiency on Insights, which the month doesn't change.
struct EfficiencyRow: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @Environment(BikeModel.self) private var model
    let bike: BikeEfficiency
    /// With more than one bike each row says whose it is.
    let named: Bool

    private var under: String? { named ? bike.name(model.bikes) : bike.score == nil ? bike.waits : bike.tested ? nil : "Provisional" }

    var body: some View {
        let score = bike.score?.score
        HStack(spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Efficiency · 90 days").labelStyle()
                if let under { InsightText.small(under) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if !large { ScoreBar(score: score ?? 0, color: Pal.tx2).frame(width: 110) }
            Figures(value: score.map(String.init), size: 28).frame(minWidth: 40, alignment: .trailing).fixedSize()
        }
        .card()
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Efficiency over 90 days. " + (named ? "\(bike.name(model.bikes)). " : "") + (score.map { "\($0) out of 100" } ?? "No score yet, \(bike.waits)"))
        .accessibilityAddTraits(.isButton)
    }
}

/// The score of each bike ridden in the last 90 days, and what it is made of. Never a safety rating.
struct EfficiencyPage: View {
    @Environment(BikeModel.self) private var model
    let bikes: [BikeEfficiency]

    var body: some View {
        ForEach(Array(bikes.enumerated()), id: \.offset) { i, b in card(b).id("bike-\(i)") }
        InsightText.small("How efficiently you ride, not how safely: it can't see traffic or the road. Group rides are scored the same way.")
            .padding(.top, 6)
            .accessibilityIdentifier("efficiency-info")
        Color.clear.frame(height: 1).id("end").accessibilityHidden(true)
    }

    private func card(_ b: BikeEfficiency) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline) {
                Text(b.name(model.bikes)).labelStyle().accessibilityAddTraits(.isHeader)
                Spacer(minLength: Space.s12)
                InsightText.small("\(EfficiencyScore.windowDays)\u{00A0}days").fixedSize()
            }
            Figures(value: b.score.map { "\($0.score)" }, unit: "of 100", size: 56)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(b.score.map { "Efficiency score \($0.score) out of 100" } ?? "No score yet")
            if let score = b.score {
                InsightText.small("\(b.rides) rides · \(Int(b.km).formatted())\u{00A0}km" + (b.tested ? "" : " · Provisional, this model hasn't been tested on a real bike"))
                CardLine()
                VStack(spacing: Space.s12) {
                    ForEach(EfficiencyScore.Part.allCases, id: \.self) { p in if let v = score.parts[p] { PartRow(part: p, score: v) } }
                }
            } else {
                InsightText.small(b.waits)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

private struct PartRow: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let part: EfficiencyScore.Part
    let score: Int

    private var tone: Color { score >= 70 ? Pal.volt : score >= 45 ? Pal.tx2 : Pal.amber }

    var body: some View {
        let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6)) : AnyLayout(HStackLayout(spacing: Space.s12))
        layout {
            VStack(alignment: .leading, spacing: 1) {
                Text(part.label).font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx1)
                InsightText.small(part.hint)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            HStack(spacing: Space.s12) {
                ScoreBar(score: score, color: tone).frame(width: large ? nil : 72)
                Text("\(score)").font(TGFont.archivo(15, weight: 700)).monospacedDigit().foregroundStyle(score < 45 ? Pal.amber : Pal.tx1)
                    .frame(minWidth: 28, alignment: .trailing)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(part.label) \(score) out of 100. \(part.hint)")
    }
}
