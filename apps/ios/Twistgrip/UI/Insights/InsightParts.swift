import SwiftData
import SwiftUI
import TwistgripRides

/* What Insights and the pages behind its tiles are built from, Android's `insights/InsightParts.kt`. */

enum InsightText {
    /// Why there is no cheapest speed when the gauge has been read at several.
    static let level = "Much the same at any speed"

    static func small(_ s: String, _ color: Color = Pal.tx3) -> some View { Text(s).font(TGFont.caption).foregroundStyle(color) }

    /// "31 min", "2 h 10 min".
    static func time(_ s: Double) -> String { s < 3600 ? "\(Int(s) / 60)\u{00A0}min" : "\(Int(s) / 3600)\u{00A0}h \(Int(s) % 3600 / 60)\u{00A0}min" }

    /// The same for a big number: "31" with "min", or "2 h 10" alone.
    static func big(_ s: Double) -> (value: String, unit: String) {
        s < 3600 ? ("\(Int(s) / 60)", "min") : (String(format: "%d\u{00A0}h\u{00A0}%02d", Int(s) / 3600, Int(s) % 3600 / 60), "")
    }

    /// Whole once it is long enough for a decimal not to matter.
    static func km(_ v: Double) -> String { v < 100 ? Fmt.km(v) : Int(v.rounded()).formatted() }

    static func day(_ d: Date) -> String { d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)) }

    static func month(_ d: Date) -> String { d.formatted(.dateTime.month(.wide)) }
    static func shortMonth(_ d: Date) -> String { d.formatted(.dateTime.month(.abbreviated)) }

    static func ordinal(_ n: Int) -> String { ["1st", "2nd", "3rd"].indices.contains(n - 1) ? ["1st", "2nd", "3rd"][n - 1] : "\(n)th" }

    static func stop(_ range: String, _ distanceM: Double, _ idealM: Double) -> String {
        "From \(range) kilometres an hour you typically stop in \(Int(distanceM.rounded())) metres; a hard stop needs \(Int(idealM.rounded()))"
    }
}

extension Figure {
    /// What a figure waits for, in a few words under its dash; nil once it is known.
    var waits: String? {
        guard case .notYet(let need, let have, let of) = self else { return nil }
        let left = of - have
        switch need {
        case .minutes, .minutesPlaced: return "After an hour of riding"
        case .longRides: return "After \(left) longer \(left == 1 ? "ride" : "rides")"
        case .coldStarts: return "\(have) of \(of) cold starts"
        case .kmWithHeight: return "After a longer ride with GPS"
        case .ridesPastAnHour: return "After \(left) more \(left == 1 ? "ride" : "rides") past an hour"
        case .gaugePoints: return "After more riding"
        case .fuelModel: return "Can't be split on this bike"
        case .earlierKm: return "\(have) of \(of)\u{00A0}km first"
        case .earlierMonths: return "After \(of) months"
        case .thisMonth: return "Not enough this month"
        }
    }
}

/// This month against the usual one, beside a tile's label.
struct Delta {
    let text: String
    let up: Bool
    /// The way that is better, for a figure that has one.
    var good = false
    let said: String

    /// Nil when it is as usual. `goodUp` says which way is better, or nil for neither.
    init?(_ t: Trend?, goodUp: Bool?, unit: String = "", _ text: (Double) -> String) {
        guard let t, t.change != .asUsual else { return nil }
        up = t.change == .higher
        good = goodUp == up
        self.text = text(abs(t.now - t.usual.middle))
        said = "\(self.text)\(unit.isEmpty ? "" : " \(unit)") \(up ? "over" : "under") your usual"
    }

    var arrow: String { "\(up ? "▲" : "▼") \(text)" }
}

/// A number with its unit small beside it, on one baseline.
struct Figures: View {
    let value: String?
    var unit = ""
    var size: CGFloat = 32
    var color = Pal.tx1

    var body: some View { Reading(value: value, unit: unit, font: TGFont.archivo(size, width: 66, weight: 700), color: color) }
}

/// A labelled number, the way each page opens. `said` is what VoiceOver says for the number.
struct Stat: View {
    let label: String
    let value: String?
    var unit = ""
    var size: CGFloat = 40
    var color = Pal.tx1
    var said: String? = nil
    var end = false

    var body: some View {
        VStack(alignment: end ? .trailing : .leading, spacing: 2) {
            Text(label).labelStyle().multilineTextAlignment(end ? .trailing : .leading)
            Figures(value: value, unit: unit, size: size, color: color)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label). \(said ?? value.map { "\($0) \(unit)" } ?? "No figure yet")")
    }
}

/// Two labelled numbers at the two ends of a card, or one under the other at a large text size.
struct Pair2<A: View, B: View>: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @ViewBuilder var first: () -> A
    /// Told whether it stands at the end of the row.
    @ViewBuilder var second: (Bool) -> B

    var body: some View {
        if large { VStack(alignment: .leading, spacing: 10) { first(); second(false) }.frame(maxWidth: .infinity, alignment: .leading) }
        else { HStack(alignment: .top, spacing: Space.s12) { first(); Spacer(minLength: 0); second(true) } }
    }
}

struct Fact {
    let label: String
    let value: String?
    var unit = ""
    var sub: String? = nil
}

/// Up to three numbers side by side with a line between them, or as rows at a large text size.
struct Facts: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let facts: [Fact]
    var numberFirst = false

    var body: some View {
        if large {
            VStack(alignment: .leading, spacing: Space.s8) {
                ForEach(facts, id: \.label) { f in cell(f, .leading) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            HStack(alignment: .top, spacing: 0) {
                ForEach(Array(facts.enumerated()), id: \.element.label) { i, f in
                    if i > 0 { Rectangle().fill(Pal.tx1.opacity(0.08)).frame(width: 1) }
                    cell(f, .center).padding(.horizontal, 4).frame(maxWidth: .infinity)
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func cell(_ f: Fact, _ side: HorizontalAlignment) -> some View {
        VStack(alignment: side, spacing: 2) {
            if !numberFirst || large { Text(f.label).labelStyle() }
            Figures(value: f.value, unit: f.unit, size: 24)
            if numberFirst && !large { Text(f.label).labelStyle() }
            if let sub = f.sub { InsightText.small(sub).multilineTextAlignment(side == .center ? .center : .leading) }
        }
        .accessibilityElement(children: .combine)
    }
}

/// A coloured dot and what it stands for.
struct ChartKey: View {
    let text: String
    let color: Color
    var body: some View {
        HStack(spacing: 6) {
            Circle().fill(color).frame(width: 8, height: 8)
            InsightText.small(text, Pal.tx2)
        }
    }
}

/// Keys in a row, or under each other where they don't fit.
struct ChartKeys: View {
    let keys: [(text: String, color: Color)]
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Space.s12) { ForEach(keys, id: \.text) { ChartKey(text: $0.text, color: $0.color).fixedSize() } }
            VStack(alignment: .leading, spacing: 4) { ForEach(keys, id: \.text) { ChartKey(text: $0.text, color: $0.color) } }
        }
    }
}

struct CardLine: View {
    var gap: CGFloat = 14
    var body: some View { Rectangle().fill(Pal.tx1.opacity(0.08)).frame(height: 1).padding(.vertical, gap) }
}

/// A label over a group of cards, with a note at its end.
struct GroupLabel: View {
    let text: String
    var note: String? = nil
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(text).labelStyle().accessibilityAddTraits(.isHeader)
            Spacer()
            if let note { InsightText.small(note) }
        }
        .padding(.horizontal, 4).padding(.top, Space.s12)
    }
}

/// One figure with its own small chart, which opens a page with the rest of it.
struct Tile: Identifiable {
    let label: String
    /// Nil when there is nothing to show, with `foot` saying why, and empty while it is still being worked out.
    let value: String?
    var unit = ""
    var delta: Delta? = nil
    var note: String? = nil
    var said: String? = nil
    var foot: String? = nil
    var wide = false
    var page: InsightPage? = nil
    var chart = AnyView(EmptyView())

    var id: String { label }

    /// The whole tile in one breath: what it is, the figure, how it compares.
    var spoken: String {
        [label, said ?? (value == nil ? "No figure yet" : value == "" ? nil : "\(value!) \(unit)"), note, delta?.said, foot].compactMap { $0 }.joined(separator: ". ")
    }
}

/// Tiles two to a row; one that is wide, or left over, takes the row. One to a row at a large text size.
struct Tiles: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let tiles: [Tile]
    let model: InsightsModel

    var body: some View {
        VStack(spacing: 10) {
            ForEach(rows, id: \.first!.id) { row in
                HStack(alignment: .top, spacing: 10) { ForEach(row) { card($0) } }
                    // Each tile as tall as its neighbour.
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var rows: [[Tile]] {
        tiles.reduce(into: [[Tile]]()) { rows, t in
            if !large, !t.wide, let last = rows.last, last.count == 1, !last[0].wide { rows[rows.count - 1].append(t) } else { rows.append([t]) }
        }
    }

    @ViewBuilder private func card(_ t: Tile) -> some View {
        if let page = t.page {
            NavigationLink { InsightPageView(page: page, model: model) } label: { TileFace(tile: t) }.buttonStyle(.plain)
        } else {
            TileFace(tile: t)
        }
    }
}

private struct TileFace: View {
    let tile: Tile
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(tile.label).labelStyle().fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                if let d = tile.delta { InsightText.small(d.arrow, d.good ? Pal.volt : Pal.tx3).fixedSize() }
                if let n = tile.note { InsightText.small(n).fixedSize() }
            }
            Figures(value: tile.value, unit: tile.value == "" ? "" : tile.unit)
            Spacer(minLength: 8)
            tile.chart
            if let foot = tile.foot { InsightText.small(foot).padding(.top, 2) }
        }
        .frame(maxWidth: .infinity, minHeight: 122, maxHeight: .infinity, alignment: .topLeading)
        .contentShape(Rectangle())
        .card(padding: 14)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(tile.spoken)
    }
}

/// Six months of one figure against the usual of the year before.
struct TrendCard: View {
    let trend: Trend
    let delta: Delta?
    let month: Date
    let text: (Double) -> String

    var body: some View {
        let values = Array(trend.months.suffix(6))
        let names = values.indices.map { i in
            InsightText.shortMonth(Calendar.current.date(byAdding: .month, value: i - values.count + 1, to: month) ?? month).uppercased()
        }
        VStack(alignment: .leading, spacing: Space.s12) {
            HStack {
                Text("Six months").labelStyle()
                Spacer()
                InsightText.small(delta.map { "\($0.arrow) on usual" } ?? "As usual", delta?.good == true ? Pal.volt : Pal.tx3)
            }
            MonthLine(values: values, labels: names, usual: trend.usual.middle, usualText: "USUAL \(text(trend.usual.middle))", nowText: text(trend.now))
        }
        .card()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Six months. \(text(trend.now)) now, usually \(text(trend.usual.middle))")
    }
}

/// The month on show, with an arrow to each side. It starts at the bike's first ride and ends at this month.
struct MonthPill: View {
    @Bindable var model: InsightsModel

    var body: some View {
        let thisYear = Calendar.current.isDate(model.month, equalTo: .now, toGranularity: .year)
        HStack(spacing: 0) {
            step("chevron.left", "Month before", model.back < model.first, 1)
            Text(InsightText.shortMonth(model.month) + (thisYear ? "" : " " + model.month.formatted(.dateTime.year(.twoDigits))))
                .font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx1).fixedSize()
                .accessibilityLabel(model.month.formatted(.dateTime.month(.wide).year()))
            step("chevron.right", "Month after", model.back > 0, -1)
        }
        .frame(minHeight: 48)
        .background(Pal.bg2, in: Capsule())
    }

    private func step(_ image: String, _ label: String, _ on: Bool, _ by: Int) -> some View {
        Button { model.back += by } label: {
            Image(systemName: image).font(.system(size: 14, weight: .semibold)).foregroundStyle(on ? Pal.tx2 : Pal.bg4)
                .frame(width: 44, height: 48).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!on)
        .accessibilityLabel(label)
    }
}

/// The page all of Insights uses: the title and the month on one line, or on two at a large text size.
struct InsightScaffold<Content: View>: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let title: String
    let model: InsightsModel
    /// Off on a page that isn't about one month.
    var monthly = true
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s12)) : AnyLayout(HStackLayout(spacing: Space.s12))
                    layout {
                        Text(title).font(TGFont.heading).foregroundStyle(Pal.tx1).lineLimit(large ? 2 : 1).minimumScaleFactor(0.7)
                            .frame(maxWidth: .infinity, alignment: .leading).accessibilityAddTraits(.isHeader)
                        if monthly { MonthPill(model: model) }
                    }
                    .padding(.bottom, 4)
                    content()
                }
                .padding(.horizontal, Space.s16)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
            // Once everything is in, or the page would grow away from where it was scrolled to.
            .onChange(of: model.done) { if model.done, let id = LaunchArgs.value("-scrollTo") { proxy.scrollTo(id, anchor: .bottom) } }
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .modifier(InsightLoading(model: model))
    }
}

/// Keeps the month on show worked out, from whichever page changed it.
private struct InsightLoading: ViewModifier {
    @Query(sort: \Ride.start) private var rides: [Ride]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    let model: InsightsModel

    func body(content: Content) -> some View {
        let recording = recorder.current?.persistentModelID, active = bike.bikes.active?.key, demo = !bike.hasPairedBike
        let models = Dictionary(bike.bikes.all.map { ($0.key, $0.modelID) }, uniquingKeysWith: { a, _ in a })
        let key = "\(model.back)-\(rides.count)-\(recording == nil)-\(active ?? "")-\(demo)-\(models.sorted { $0.key < $1.key }.map(\.value))"
        content.onChange(of: key, initial: true) {
            let store = context.container
            model.load(key, bike: active, every: { InsightRide.all(except: recording, store: store) },
                       counts: { ($0.bike == nil || $0.bike == active) && (demo || !$0.demo) },
                       model: { $0.flatMap { models[$0] } })
        }
    }
}
