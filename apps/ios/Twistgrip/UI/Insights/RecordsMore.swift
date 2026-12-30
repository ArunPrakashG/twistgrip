import SwiftData
import SwiftUI
import TwistgripRides

/// What the end of the records page needs from the rides' samples. The newest rides are read first; the bests need every one.
struct RecordExtras: Sendable {
    struct Best: Sendable { let value: Double; let start: Date }

    var weeks: ScoreWeeks?
    var gears = GearTime()
    var revs: Best?
    var perLitre: Best?
    /// Every ride has been looked at.
    var done = false

    /// As many rides as Android reads for the weeks.
    private static let recent = 60
    /// Shorter than this, the gauge's steps are too coarse for a best.
    private static let economyMinKm = 5.0

    /// The weeks and gears of `rides`, one bike's own, oldest first.
    static func lately(_ rides: [InsightRide], now: Date = .now) -> RecordExtras {
        var out = RecordExtras(), scored: [(start: Date, parts: [RiderMetrics])] = []
        for r in rides.suffix(recent) where now.timeIntervalSince(r.start) < Double(ScoreWeeks.count) * 7 * 86_400 {
            if Task.isCancelled { break }
            let s = InsightStore.summary(r)
            scored.append((r.start, s.rider))
            if now.timeIntervalSince(r.start) <= 30 * 86_400 { out.gears = out.gears + s.gears }
        }
        out.weeks = ScoreWeeks(scored, now: now)
        return out
    }

    func withBests(_ rides: [InsightRide]) -> RecordExtras {
        var out = self
        for r in rides {
            if Task.isCancelled { return out }
            let s = InsightStore.summary(r)
            // A ride from before the app kept its highest revs has only those of its samples.
            let rpm = Double(max(r.maxRpm ?? 0, s.maxRpm))
            if rpm > out.revs?.value ?? 0 { out.revs = Best(value: rpm, start: r.start) }
            if r.km >= Self.economyMinKm, let used = s.fuelUsedPct, used >= 3 {
                let perLitre = r.km / (Tank.litres * Double(used) / 100)
                if perLitre > out.perLitre?.value ?? 0 { out.perLitre = Best(value: perLitre, start: r.start) }
            }
        }
        out.done = true
        return out
    }
}

/// More bests, the rider score week by week, and where the time went in each gear. Android's `records/RecordsScreen.kt`.
struct RecordsMore: View {
    let extras: RecordExtras?
    let saddle: Ride?
    let launch: LaunchBest?
    /// The bike sends its gears, and a gauge fine enough for a mileage.
    let geared: Bool, gauged: Bool

    var body: some View {
        section("More bests") {
            VStack(spacing: Space.s12) {
                if let saddle { fact("Longest time in the saddle", "\(Fmt.duration(saddle.duration)) · \(RecordText.date(saddle.start))") }
                best("Highest revs", extras?.revs) { "\(Int($0).formatted())\u{00A0}rpm" }
                if gauged { best("Best economy", extras?.perLitre) { String(format: "%.1f\u{00A0}km/l", $0) } }
                fact("Best \(LaunchTarget.zeroTo100.label) km/h", launch.map { "\(LaunchTimer.seconds($0.ms))\u{00A0}s" } ?? "–")
            }
        }
        .id("bests")
        section("Rider score by week") { weeks }.id("weeks")
        if geared { section("Gears, last 30 days") { gears }.id("gears") }
    }

    @ViewBuilder private var weeks: some View {
        if let w = extras?.weeks {
            if w.scores.allSatisfy({ $0 == nil }) {
                quiet("Scores appear after a few longer rides.")
            } else {
                VStack(alignment: .leading, spacing: Space.s12) {
                    BarChart(heights: w.scores.map { $0.map { Double($0) / 100 * 0.8 } }, height: 104, share: 0.8,
                             feet: [Foot(at: 0, text: "8 WEEKS AGO", align: 0), Foot(at: 1, text: "LAST 7 DAYS", align: 1)],
                             over: w.scores.map { $0.map(String.init) ?? "" }) { _ in Pal.volt }
                    if let t = w.trend { Text(t).font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx1).accessibilityIdentifier("score-trend") }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Rider score by week, oldest first: \(w.scores.map { $0.map(String.init) ?? "none" }.joined(separator: ", ")). \(w.trend ?? "")")
            }
        } else {
            quiet("Working it out…")
        }
    }

    @ViewBuilder private var gears: some View {
        if let g = extras?.gears, extras?.weeks != nil {
            if g.movingS < 60 {
                quiet("Needs a little riding time first.")
            } else {
                VStack(alignment: .leading, spacing: Space.s12) {
                    VStack(spacing: Space.s8) {
                        ForEach(g.shares, id: \.gear) { s in
                            HStack(spacing: Space.s12) {
                                Text("\(s.gear)").font(TGFont.numS).foregroundStyle(Pal.tx2).frame(minWidth: 16, alignment: .leading)
                                Meter(share: max(0.03, Double(s.pct) / 100), color: Pal.volt).frame(height: 12)
                                Text("\(s.pct)%").font(TGFont.caption).monospacedDigit().foregroundStyle(Pal.tx1).frame(minWidth: 40, alignment: .trailing)
                            }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel("Gear \(s.gear), \(s.pct) percent")
                        }
                    }
                    RowDivider()
                    fact("Lugging, under 2,000\u{00A0}rpm in gear", g.lugS < 1 ? "none" : Fmt.brief(g.lugS))
                    fact("Near the limiter, over 10,000\u{00A0}rpm", g.limiterS < 1 ? "none" : Fmt.brief(g.limiterS))
                }
            }
        } else {
            quiet("Working it out…")
        }
    }

    private func section(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle().accessibilityAddTraits(.isHeader)
            content().frame(maxWidth: .infinity, alignment: .leading).card(padding: Space.s16)
        }
    }

    private func best(_ label: String, _ b: RecordExtras.Best?, _ text: (Double) -> String) -> some View {
        fact(label, b.map { "\(text($0.value)) · \(RecordText.date($0.start))" } ?? (extras?.done == true ? "–" : "…"))
    }

    private func quiet(_ text: String) -> some View { Text(text).font(TGFont.bodyS).foregroundStyle(Pal.tx2) }

    /// Side by side while there is room, else the value under its label.
    private func fact(_ label: String, _ value: String) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Space.s12) { name(label).lineLimit(1); Spacer(minLength: 0); figure(value).lineLimit(1) }
            VStack(alignment: .leading, spacing: Space.s4) { name(label); figure(value) }.frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
    }
    private func name(_ s: String) -> some View { Text(s).font(TGFont.bodyS).foregroundStyle(Pal.tx2) }
    private func figure(_ s: String) -> some View { Text(s).font(TGFont.caption).foregroundStyle(Pal.tx1) }
}
