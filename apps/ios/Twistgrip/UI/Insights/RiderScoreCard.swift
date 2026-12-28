import SwiftUI
import TwistgripRides

/// The month's rider score: the overall, one thing to work on, then every part and which way it moved. Android's
/// `insights/RiderScoreCard.kt`, in the same words.
struct RiderScoreCard: View {
    let now: RiderMetrics
    let before: RiderMetrics?
    let beforeName: String

    /// A score past this needs no work; the lowest one under it is the one to work on.
    private static let good = 75

    private enum Part: String, CaseIterable {
        case smooth = "Smoothness", throttle = "Throttle", gear = "Gear choice", steady = "Steady cruising"
        case eco = "Economy", stops = "Stop smoothness", anticipation = "Anticipation"

        var hint: String {
            switch self {
            case .smooth: return "Speed eased up and down, not jerked"
            case .throttle: return "A calm twist-grip from second to second"
            case .gear: return "No lugging, no screaming"
            case .steady: return "Speed held on open stretches"
            case .eco: return "Time spent in the fuel-friendly zone"
            case .stops: return "Brake squeezed on evenly, not grabbed"
            case .anticipation: return "Throttle shut before the brake goes on"
            }
        }

        func of(_ m: RiderMetrics) -> Int? {
            switch self {
            case .smooth: return m.smooth
            case .throttle: return m.throttle
            case .gear: return m.gearFit
            case .steady: return m.steady
            case .eco: return m.eco
            case .stops: return m.stopSmooth
            case .anticipation: return m.anticipation
            }
        }

        /// What to change, in words that only restate what the score measures.
        func advice(_ score: Int) -> (title: String, body: String) {
            switch self {
            case .smooth: return ("Ease the speed on and off", "Your speed changes in jolts more than it needs to. Open and close the throttle over a moment, not in a snap.")
            case .throttle: return ("Hold the grip steadier", "The throttle moves a lot from second to second. A steadier wrist holds the same speed with less fuel.")
            case .steady: return ("Hold your cruising speed", "On open stretches your speed drifts up and down. Pick a speed and hold it, and the engine works less.")
            case .gear: return ("Match the gear to the speed", "Some of your riding is at low revs with the throttle open, or high in the rev range. Drop a gear to pull, go up one to cruise.")
            case .eco: return ("Ride in the fuel-friendly zone", "Cruise at a steady, moderate speed in a high gear and the engine burns less for the same road.")
            case .stops: return ("Squeeze the brake on", "Your ordinary stops start with a grab. Squeeze the lever on over a moment and the stop is smoother for you and the bike.")
            case .anticipation:
                let share = score <= 0 ? "None" : score <= 50 ? "Only 1 in \(Int((100 / Double(score)).rounded()))" : "Only \(Int((Double(score) / 10).rounded())) in 10"
                return ("Roll off earlier", "\(share) of your brake presses came after the throttle was already shut. Roll off a moment sooner and the engine does more of the slowing.")
            }
        }
    }

    var body: some View {
        if let overall = now.overall {
            let parts = Part.allCases.compactMap { p in p.of(now).map { (part: p, score: $0) } }
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("Rider score").labelStyle()
                VStack(alignment: .leading, spacing: Space.s16) {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: Space.s16) { ring(overall); summary(overall).frame(minWidth: 150, alignment: .leading) }
                        VStack(alignment: .leading, spacing: Space.s12) { ring(overall); summary(overall) }
                    }
                    if let w = parts.min(by: { $0.score < $1.score }), w.score < Self.good { workOn(w.part, w.score) }
                    VStack(spacing: Space.s12) {
                        ForEach(parts.sorted { $0.score > $1.score }, id: \.part) { partRow($0.part, $0.score) }
                    }
                    Text("The overall weighs these together and takes up to 15 points off for hard stops, 0.5\u{00A0}g and over. Worked out from speed, throttle, gear, revs and the brake. Each score is a guide, not a measurement of the bike.")
                        .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card(padding: Space.s16)
            }
        }
    }

    private func ring(_ score: Int) -> some View {
        ZStack {
            Circle().stroke(Pal.bg3, lineWidth: 11)
            Circle().trim(from: 0, to: Double(score) / 100).stroke(Pal.volt, style: StrokeStyle(lineWidth: 11, lineCap: .round)).rotationEffect(.degrees(-90))
            Text("\(score)").font(TGFont.archivo(40, width: 66, weight: 700)).foregroundStyle(Pal.tx1)
        }
        .padding(5.5)
        .frame(width: 104, height: 104)
        .dynamicTypeSize(...DynamicTypeSize.large)       // the ring keeps its size
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Rider score \(score) out of 100")
    }

    private func summary(_ score: Int) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            if let was = before?.overall {
                let d = score - was
                Text(d > 0 ? "↑ \(d) since \(beforeName)" : d < 0 ? "↓ \(-d) since \(beforeName)" : "Same as \(beforeName)")
                    .font(TGFont.caption).foregroundStyle(d >= 0 ? Pal.volt : Pal.amber)
                    .padding(.horizontal, 10).padding(.vertical, Space.s4)
                    .background(Pal.bg2, in: Capsule())
                    .accessibilityLabel(d == 0 ? "Same as \(beforeName)" : "\(d > 0 ? "Up" : "Down") \(abs(d)) since \(beforeName)")
            }
            Text(score >= 80 ? "Smooth and easy on the bike. Little to fix."
                 : score >= 60 ? "Mostly smooth, with a few habits worth tidying."
                 : "Plenty of room to ride smoother and spend less.")
                .font(TGFont.button).foregroundStyle(Pal.tx1).fixedSize(horizontal: false, vertical: true)
        }
    }

    private func workOn(_ p: Part, _ score: Int) -> some View {
        let a = p.advice(score)
        return VStack(alignment: .leading, spacing: Space.s8) {
            Text("Work on this · \(p.rawValue) \(score)").labelStyle()
            Text(a.title).font(TGFont.archivo(20, width: 112, weight: 700)).foregroundStyle(Pal.tx1).fixedSize(horizontal: false, vertical: true)
            Text(a.body).font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(Space.s16)
        .overlay(RoundedRectangle(cornerRadius: Space.card).stroke(Pal.tx1.opacity(0.16)))
        .accessibilityElement(children: .combine)
    }

    private func partRow(_ p: Part, _ score: Int) -> some View {
        let moved = before.flatMap { p.of($0) }.map { score - $0 } ?? 0
        return VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .firstTextBaseline, spacing: Space.s8) {
                Text(p.rawValue).font(TGFont.bodyS).foregroundStyle(Pal.tx1)
                Spacer(minLength: Space.s8)
                // A point or two is noise.
                if abs(moved) >= 2 { Text(moved > 0 ? "+\(moved)" : "−\(-moved)").font(TGFont.caption).foregroundStyle(moved > 0 ? Pal.volt : Pal.amber) }
                Text("\(score)").font(TGFont.button).foregroundStyle(score < 45 ? Pal.amber : Pal.tx1).monospacedDigit()
            }
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(Pal.bg3)
                    Capsule().fill(score >= 70 ? Pal.volt : score >= 45 ? Pal.tx2 : Pal.amber).frame(width: max(5, g.size.width * Double(score) / 100))
                }
            }
            .frame(height: 5)
            Text(p.hint).font(TGFont.caption).foregroundStyle(Pal.tx3)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(p.rawValue) \(score) out of 100. \(p.hint)" + (abs(moved) >= 2 ? ". \(moved > 0 ? "Up" : "Down") \(abs(moved)) since \(beforeName)" : ""))
    }
}
