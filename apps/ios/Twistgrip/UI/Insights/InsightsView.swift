import SwiftData
import SwiftUI
import TwistgripRides

/// A month of riding as figures and small charts, Android's `insights/InsightsScreen.kt`. Each tile opens a page with the
/// rest of it. Demo rides count here only until there is a bike; they never count towards records.
struct InsightsView: View {
    @Query(sort: \Ride.start) private var logbook: [Ride]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @State private var model = InsightsModel()
    @State private var open = LaunchArgs.value("-insightPage").flatMap(InsightPage.init(rawValue:))
    /// The pictures already looked at, read again on coming back from one.
    @State private var opened: Set<String> = []
    /// Screenshot runs open the picture straight away.
    @State private var openPicture = LaunchArgs.has("-openPicture")

    /// A scooter sends no gear and no brake, so there is nothing to say about either.
    private var geared: Bool { bike.bikes.active?.model.hasGears ?? true }

    var body: some View {
        // A shared picture is about real riding, so the demo's rides never count towards one.
        let real = logbook.filter { $0 !== recorder.current && !$0.demo && bike.bikes.own($0.bikeKey) }.map(\.pictured)
        InsightScaffold(title: "Insights", model: model) {
            if model.isNow, let offer = RidePicture.offer(real, today: PictureDay.now, bike: bike.bikes.active?.key ?? "", opened: opened) { offered(offer) }
            if let d = model.data {
                ScoreHero(data: d, previous: model.before, last: model.last).id("score")
                GroupLabel(text: "Your bike")
                BikeCareCard().id("care")
                if d.rides == 0 {
                    if model.efficiency?.isEmpty == false { GroupLabel(text: "Fuel") }
                    efficiency
                    note(model.isNow ? "The rest fills in as you ride." : "No rides in \(InsightText.month(model.month)).")
                } else {
                    GroupLabel(text: "Fuel", note: model.trends.isEmpty ? nil : "▲ ▼ against your usual")
                    Tiles(tiles: [economy, speed(d)], model: model).id("fuel")
                    efficiency
                    GroupLabel(text: "Technique")
                    Tiles(tiles: (geared ? [slowing(d), shift(d)] : []) + [stopping(d), cold], model: model).id("technique")
                    GroupLabel(text: "On the road")
                    Tiles(tiles: [climbed, newRoads, standing, breaks(d), hours(d)], model: model)
                    note("Worked out on your phone from \(d.rides) \(d.rides == 1 ? "ride" : "rides") of bike data.").id("end")
                }
            } else {
                // Until the month is worked out, its first card holds its place.
                RoundedRectangle(cornerRadius: Space.card).fill(Pal.bg1).frame(height: 420).accessibilityLabel("Working it out")
            }
        }
        .navigationDestination(item: $open) { InsightPageView(page: $0, model: model) }
        .toolbar {
            if let of = shareable(real) {
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink { of } label: { Image(systemName: "square.and.arrow.up").foregroundStyle(Pal.tx1) }
                        .accessibilityLabel("Share \(of.startsWithYear ? String(of.year) : RidePicture.monthName(of.month))")
                        .accessibilityIdentifier("share-picture")
                }
            }
        }
        .navigationDestination(isPresented: $openPicture) {
            SharePictureView(year: PictureDay.today.year, month: PictureDay.today.month, startsWithYear: LaunchArgs.value("-openPicture") == "year")
        }
        .onAppear { opened = PicturesOpened.all }
    }

    // MARK: Pictures to share

    /// The picture the share button makes: of the month shown, or in January of the year that just ended while nothing
    /// was ridden in the month. Nil when there is nothing to put on one.
    private func shareable(_ real: [RidePicture.Ride]) -> SharePictureView? {
        let month = Calendar.current.dateInterval(of: .month, for: model.month)!
        if real.contains(where: { month.contains($0.start) }) {
            let m = RidePicture.calendar().dateComponents([.year, .month], from: month.start)
            return SharePictureView(year: m.year!, month: m.month!, startsWithYear: false)
        }
        guard model.isNow else { return nil }
        let year = RidePicture.currentYear(real, today: PictureDay.now)
        return year < PictureDay.today.year ? SharePictureView(year: year, month: 12, startsWithYear: true) : nil
    }

    private func offered(_ o: RidePicture.Offer) -> some View {
        NavigationLink { SharePictureView(year: o.year, month: o.month ?? 12, startsWithYear: o.month == nil) } label: {
            ListRow(title: o.title, detail: o.detail, systemImage: "square.and.arrow.up") {
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
            .card(padding: Space.s12)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("picture-ready")
    }

    private func note(_ text: String) -> some View {
        InsightText.small(text).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.top, Space.s12)
    }

    private func bars(_ chart: BarChart) -> AnyView { AnyView(chart) }
    private func fill(_ count: Int) -> Double { count < 5 ? 0.4 : 0.68 }

    // MARK: Fuel

    private var economy: Tile {
        let each = model.economy.each.suffix(14).map(\.kmPerLitre), best = each.max(), value = model.economy.kmPerLitre
        return Tile(label: "Economy", value: value.map { Fmt.km($0) }, unit: "km/L", delta: Delta(model.trend(.economy), goodUp: true) { Fmt.km($0) },
                    said: value.map { "\(Fmt.km($0)) kilometres per litre" }, foot: value == nil ? "After a longer ride" : nil, page: value == nil ? nil : .economy,
                    chart: bars(BarChart(heights: each.isEmpty ? Array(repeating: nil, count: 14) : spread(each), share: fill(each.count)) { !each.isEmpty && each[$0] == best ? Pal.volt : Pal.tx2 }))
    }

    private func speed(_ d: Insights) -> Tile {
        if d.level {
            return Tile(label: "Cheapest speed", value: nil, foot: InsightText.level, page: .economy,
                        chart: bars(BarChart(heights: spread(d.econBands.map(\.kmPerLitre)), height: 24) { _ in Pal.tx2 }))
        }
        guard let sweet = d.sweet, let at = d.econBands.firstIndex(where: { $0.fromKmh == sweet.fromKmh }) else {
            return Tile(label: "Cheapest speed", value: nil, foot: "After more riding", chart: bars(BarChart(heights: Array(repeating: nil, count: 8)) { _ in Pal.bg3 }))
        }
        let bands = d.econBands
        let feet = Set([0, at, bands.count - 1]).sorted().map { Foot(at: (Double($0) + 0.5) / Double(bands.count), text: "\(bands[$0].fromKmh)") }
        return Tile(label: "Cheapest speed", value: "\(sweet.fromKmh)–\(sweet.fromKmh + 10)", unit: "km/h",
                    delta: Delta(model.trend(.cheapestSpeed), goodUp: nil, unit: "kilometres an hour") { "\(Int($0.rounded()))" },
                    said: "Best economy between \(sweet.fromKmh) and \(sweet.fromKmh + 10) kilometres an hour", page: .economy,
                    chart: bars(BarChart(heights: spread(bands.map(\.kmPerLitre)), feet: feet) { $0 == at ? Pal.volt : Pal.tx2 }))
    }

    @ViewBuilder private var efficiency: some View {
        let bikes = model.efficiency ?? []
        ForEach(Array(bikes.enumerated()), id: \.offset) { i, b in
            NavigationLink { InsightPageView(page: .efficiency, model: model) } label: { EfficiencyRow(bike: b, named: bikes.count > 1) }
                .buttonStyle(.plain)
                .accessibilityIdentifier(i == 0 ? "insight-efficiency" : "insight-efficiency-\(i)")
        }
    }

    // MARK: Technique

    private func slowing(_ d: Insights) -> Tile {
        guard let engine = d.enginePct, let brakes = d.brakePct else {
            return Tile(label: "Engine braking", value: nil, foot: "After more riding", page: .braking, chart: AnyView(SharesBar(parts: [(1, Pal.bg3)])))
        }
        return Tile(label: "Engine braking", value: "\(engine)", unit: "%", delta: Delta(model.trend(.engineBraking), goodUp: true, unit: "points") { "\(Int($0.rounded()))" },
                    said: "The engine does \(engine) percent of your slowing", page: .braking, chart: AnyView(VStack(alignment: .leading, spacing: 8) {
            SharesBar(parts: [(engine, Pal.volt), (brakes, Pal.coolant), (max(0, 100 - engine - brakes), Pal.bg4)])
            ChartKeys(keys: [("Engine", Pal.volt), ("Brakes", Pal.coolant)])
        }))
    }

    private static let shiftFrom = 2_000, shiftStep = 500, shiftBars = 14

    private func shift(_ d: Insights) -> Tile {
        let n = Self.shiftBars
        var counts = Array(repeating: 0, count: n)
        for s in d.shiftPoints { counts[min(max((s.rpm - Self.shiftFrom) / Self.shiftStep, 0), n - 1)] += 1 }
        let most = counts.max() ?? 0
        let feet = [3_000, 5_000, 7_000].map { Foot(at: Double($0 - Self.shiftFrom) / Double(Self.shiftStep * n), text: "\($0 / 1000)K") }
        return Tile(label: "Shift up at", value: Fmt.int(d.upshiftRpm), unit: "rpm", delta: Delta(model.trend(.shiftUp), goodUp: nil, unit: "rpm") { ShiftText.rpm($0) },
                    said: d.upshiftRpm.map { "Typical upshift at \($0) rpm" }, foot: d.upshiftRpm == nil ? "After more riding" : nil, page: .shifting,
                    chart: bars(BarChart(heights: counts.map { $0 == 0 ? nil : Double($0) / Double(most) }, share: 0.76, feet: feet) { counts[$0] == most ? Pal.volt : Pal.tx2 }))
    }

    private func stopping(_ d: Insights) -> Tile {
        let stops = d.stops.filter { (50..<70).contains($0.fromKmh) }.sorted { $0.distanceM < $1.distanceM }
        guard !stops.isEmpty else { return Tile(label: "Stop from 50–70", value: nil, foot: "No stops from there yet", page: .braking) }
        let s = stops[stops.count / 2]
        return Tile(label: "Stop from 50–70", value: "\(Int(s.distanceM.rounded()))", unit: "m", delta: Delta(model.trend(.stopFrom50), goodUp: false) { "\(Int($0.rounded()))" },
                    said: InsightText.stop("50 to 70", s.distanceM, s.idealM), page: .braking, chart: AnyView(VStack(spacing: 6) {
            StopBar(hardM: s.idealM, youM: s.distanceM, mostM: max(s.idealM, s.distanceM))
            HStack { InsightText.small("Hard stop \(Int(s.idealM.rounded()))"); Spacer(minLength: 4); InsightText.small("You", Pal.volt) }
        }))
    }

    private var cold: Tile {
        guard let figure = model.figures?.cold else { return Tile(label: "Ended cold", value: "") }
        guard let e = figure.value else { return Tile(label: "Ended cold", value: nil, foot: figure.waits) }
        let n = min(e.starts, 24), bad = Int((Double(e.endedCold * n) / Double(e.starts)).rounded())
        return Tile(label: "Ended cold", value: "\(e.endedCold)", unit: "of \(e.starts) starts", said: "\(e.endedCold) of \(e.starts) cold starts ended before the engine was warm",
                    foot: e.minutesToWarm.map { "Warm in \(Int($0.rounded())) min" }, page: .engine,
                    chart: bars(BarChart(heights: Array(repeating: 0.7, count: n)) { $0 >= n - bad ? Pal.amber : Pal.tx2 }))
    }

    // MARK: On the road

    private var climbed: Tile {
        guard let figure = model.figures?.hills else { return Tile(label: "Climbed", value: "") }
        guard let h = figure.value else { return Tile(label: "Climbed", value: nil, foot: figure.waits) }
        return Tile(label: "Climbed", value: h.climbM.formatted(), unit: "m", said: "\(h.climbM) metres", page: .climb,
                    chart: AnyView(HeightChart(heights: model.profile, foot: h.highest.map { "LOW TO HIGH \($0.aboveLowestM.formatted()) M" })))
    }

    private var newRoads: Tile {
        guard let figure = model.roads else { return Tile(label: "New roads", value: "") }
        guard let r = figure.value else { return Tile(label: "New roads", value: nil, foot: figure.waits) }
        return Tile(label: "New roads", value: InsightText.km(r.newKm), unit: "km", page: .roads, chart: model.road.map { AnyView(RoadLine(sketch: $0)) } ?? AnyView(EmptyView()))
    }

    private var standing: Tile {
        guard let figure = model.figures?.standing else { return Tile(label: "Standing still", value: "") }
        guard let s = figure.value else { return Tile(label: "Standing still", value: nil, foot: figure.waits) }
        let time = InsightText.big(s.standingS)
        return Tile(label: "Standing still", value: time.value, unit: time.unit, note: "\(s.pct)%", said: InsightText.time(s.standingS), page: .breaks, chart: AnyView(StandingBars(still: s)))
    }

    private func breaks(_ d: Insights) -> Tile {
        let each = Array(d.breaks.suffix(16)), longest = each.max(), n = d.breaks.count
        return Tile(label: "Breaks", value: "\(n)", said: "\(n) \(n == 1 ? "break" : "breaks")", foot: n == 0 ? "None this month" : "\(InsightText.time(d.breaks.reduce(0, +))) off the bike", page: .breaks,
                    chart: bars(BarChart(heights: each.isEmpty ? Array(repeating: nil, count: 14) : each.map { $0 / max(longest ?? 1, 1) }, height: 30, share: fill(each.count)) { !each.isEmpty && each[$0] == longest ? Pal.volt : Pal.tx2 }))
    }

    private func hours(_ d: Insights) -> Tile {
        let peak = d.hourS.indices.max { d.hourS[$0] < d.hourS[$1] } ?? 0
        return Tile(label: "When you ride", value: Hour.span(peak), note: model.figures?.night.value.map { "\($0.pct)% after dark" }, said: "Mostly at \(Hour.span(peak))", wide: true, page: .hours,
                    chart: AnyView(DayBars(hourS: d.hourS, daylight: model.daylight)))
    }
}

enum ShiftText {
    /// Rounded to 100, as a shift point is.
    static func rpm(_ v: Double) -> String { (Int((v / 100).rounded()) * 100).formatted() }
}

/// Standing by hour of the day, from five in the morning to nine at night unless some was outside it. The worst stands out.
struct StandingBars: View {
    let still: InsightFigures<Date>.Standing
    var height: CGFloat = 38

    var body: some View {
        let s = still.byHour.map(\.standingS), most = max(s.max() ?? 0, 1)
        let from = min(5, s.firstIndex { $0 > 0 } ?? 5), to = max(21, s.lastIndex { $0 > 0 } ?? 21), hours = Array(from...to)
        let feet = [6, 12, 18].map { Foot(at: (Double($0 - from) + 0.5) / Double(hours.count), text: Hour.short($0)) }
        BarChart(heights: hours.map { s[$0] == 0 ? nil : s[$0] / most }, height: height, share: 0.76, feet: feet) { s[hours[$0]] == most ? Pal.volt : Pal.tx2 }
    }
}
