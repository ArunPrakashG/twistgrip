import SwiftData
import SwiftUI
import TwistgripRides

/// What a month of rides says about how you ride: the rider score, revs, shifting, slowing, stopping, economy, gearing
/// and when you ride. Demo rides count here only until there is a bike, as on Android; they never count towards records.
struct InsightsView: View {
    @Query(sort: \Ride.start) private var rides: [Ride]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @State private var lastMonth = false
    @State private var data: MonthInsights?
    @Environment(\.modelContext) private var context
    @AppStorage(Prefs.fuelPrice) private var fuelPrice = 0.0
    /// The pictures already looked at, read again on coming back from one.
    @State private var opened: Set<String> = []
    /// Screenshot runs open the picture straight away.
    @State private var openPicture = LaunchArgs.has("-openPicture")

    private var month: DateInterval {
        let now = Calendar.current.dateInterval(of: .month, for: .now)!
        return lastMonth ? Self.before(now) : now
    }

    private static func before(_ m: DateInterval) -> DateInterval { Calendar.current.dateInterval(of: .month, for: m.start.addingTimeInterval(-1))! }

    var body: some View {
        let inMonth = rides.filter { $0 !== recorder.current && month.contains($0.start) && bike.counts($0) }
        // A shared picture is about real riding, so the demo's rides never count towards one.
        let real = rides.filter { $0 !== recorder.current && !$0.demo && bike.bikes.own($0.bikeKey) }.map(\.pictured)
        let offer = RidePicture.offer(real, today: PictureDay.now, bike: bike.bikes.active?.key ?? "", opened: opened)
        ScrollViewReader { proxy in
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Insights", subtitle: "How you ride, from the bike's own speed\(geared ? ", revs and gear" : " and revs").")
                Picker("Month", selection: $lastMonth) {
                    Text("This month").tag(false)
                    Text("Last month").tag(true)
                }
                .pickerStyle(.segmented)
                if let offer { offered(offer) }
                if inMonth.isEmpty {
                    Text("No rides in \(month.start.formatted(.dateTime.month(.wide))). Insights appear once you've ridden.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .card(padding: Space.s16)
                } else if let m = data, m.month == month {
                    let d = m.insights
                    totals(d, demo: inMonth.allSatisfy(\.demo))
                    if let r = d.rider, r.overall != nil {
                        RiderScoreCard(now: r, before: m.before, beforeName: Self.before(month).start.formatted(.dateTime.month(.wide))).id("score")
                    }
                    revs(d)
                    // A scooter sends no gear and no brake, so there is nothing to say about either.
                    if geared {
                        shifting(d)
                        slowing(d).id("slowing")
                    }
                    stopping(d).id("stopping")
                    economy(d, fuelPrice: fuelPrice).id("economy")
                    if geared { gearing(d).id("gearing") }
                    when(d).id("end")
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 200)
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .onChange(of: data?.month) {
            if let id = LaunchArgs.value("-scrollTo") { proxy.scrollTo(id, anchor: .bottom) }
        }
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let of = shareable(real) {
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink { of } label: { Image(systemName: "square.and.arrow.up").foregroundStyle(Pal.volt) }
                        .accessibilityLabel("Share \(of.startsWithYear ? String(of.year) : RidePicture.monthName(of.month))")
                        .accessibilityIdentifier("share-picture")
                }
            }
        }
        .navigationDestination(isPresented: $openPicture) {
            SharePictureView(year: PictureDay.today.year, month: PictureDay.today.month, startsWithYear: LaunchArgs.value("-openPicture") == "year")
        }
        .onAppear { opened = PicturesOpened.all }
        .task(id: "\(lastMonth)-\(inMonth.count)-\(bike.bikes.active?.key ?? "")") {
            let month = month, before = Self.before(month), store = context.container
            let recording = recorder.current?.persistentModelID, demo = !bike.hasPairedBike, key = bike.bikes.active?.key
            let read = await Task.detached { MonthInsights.read(month, before: before, demo: demo, bike: key, except: recording, store: store) }.value
            if !Task.isCancelled { data = read }
        }
    }

    private var geared: Bool { bike.bikes.active?.model.hasGears ?? true }

    /// The picture the share button makes: of the month shown, or in January of the year that just ended while nothing
    /// was ridden in the month. Nil when there is nothing to put on one.
    private func shareable(_ real: [RidePicture.Ride]) -> SharePictureView? {
        let m = RidePicture.calendar().dateComponents([.year, .month], from: month.start)
        if real.contains(where: { month.contains($0.start) }) { return SharePictureView(year: m.year!, month: m.month!, startsWithYear: false) }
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

    // MARK: Sections

    private func totals(_ d: Insights, demo: Bool) -> some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            HStack(spacing: Space.s8) {
                Text(month.start.formatted(.dateTime.month(.wide).year())).labelStyle()
                if demo { Chip(text: "Demo", color: Pal.tx3) }
            }
            Reading(value: Fmt.km(d.km), unit: "km", font: TGFont.numL)
            SideBySide(spacing: 0) {
                stat("Rides", "\(d.rides)")
                stat("Saddle time", Fmt.duration(d.ridingS))
                stat("At 90+ km/h", d.fastPct.map { "\($0)%" } ?? "–")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
    }

    private func revs(_ d: Insights) -> some View {
        section("Where the revs sit", note: "Time at each band of revs, from every second of riding.") {
            if d.revBands.isEmpty { missing("The bike didn't send revs on these rides.") }
            ForEach(d.revBands, id: \.label) { b in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(b.label).font(TGFont.caption).foregroundStyle(Pal.tx2)
                        Spacer()
                        Text("\(b.pct)%").font(TGFont.label).foregroundStyle(Pal.tx3).monospacedDigit()
                    }
                    bar(Double(b.pct) / 100, Pal.volt)
                }
            }
        }
    }

    private func shifting(_ d: Insights) -> some View {
        section("Shifting up", note: "The revs just before the gear goes up by one, typical for each gear.") {
            if let all = d.upshiftRpm {
                HStack(alignment: .firstTextBaseline, spacing: Space.s8) {
                    Reading(value: all.formatted(), unit: "rpm", font: TGFont.numM)
                    Text("over \(d.upshiftCount) upshifts").font(TGFont.caption).foregroundStyle(Pal.tx3)
                }
                ForEach(d.upshifts.keys.sorted(), id: \.self) { g in
                    row("\(g) → \(g + 1)", "\(d.upshifts[g]!.formatted())\u{00A0}rpm")
                }
            } else {
                missing("No upshifts yet: the bike sends its gear on a ride.")
            }
        }
    }

    private func slowing(_ d: Insights) -> some View {
        section("Slowing down", note: "Speed shed on the engine is with the throttle shut, in gear and no brake. The bike sends one brake signal for both brakes.") {
            if let e = d.enginePct, let b = d.brakePct {
                let parts = [(e, Pal.volt, "Engine \(e)%"), (b, Pal.coolant, "Brakes \(b)%"),
                             (max(0, 100 - e - b), Pal.tx3, "Wind, hills, coasting \(max(0, 100 - e - b))%")]
                let shown = parts.filter { $0.0 > 0 }
                GeometryReader { geo in
                    let width = geo.size.width - 2 * Double(shown.count - 1)
                    HStack(spacing: 2) {
                        ForEach(shown, id: \.2) { p in Rectangle().fill(p.1).frame(width: max(0, width * Double(p.0) / 100)) }
                    }
                }
                .frame(height: 10)
                .clipShape(Capsule())
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Space.s12) { ForEach(parts, id: \.2) { legend($0.1, $0.2).fixedSize() } }
                    VStack(alignment: .leading, spacing: Space.s4) { ForEach(parts, id: \.2) { legend($0.1, $0.2) } }
                }
            } else {
                missing("No slowing down recorded yet.")
            }
            if let s = d.rollOffS { row("Throttle shut before braking", String(format: "%.1f\u{00A0}s", s)) }
        }
    }

    private func gearing(_ d: Insights) -> some View {
        section("Gearing", note: "Road speed for every 1,000 rpm in each gear, from the bike's own speed and revs.") {
            if d.ratios.isEmpty { missing("Needs a little riding in each gear.") }
            ForEach(d.ratios.keys.sorted(), id: \.self) { g in
                row("Gear \(g)", "\(Fmt.km(d.ratios[g]!))\u{00A0}km/h")
            }
        }
    }

    private func when(_ d: Insights) -> some View {
        let peak = max(d.hourS.max() ?? 0, 1)
        return section("When you ride", note: "Riding time by hour of the day.") {
            HStack(alignment: .bottom, spacing: 2) {
                ForEach(0..<24, id: \.self) { h in
                    RoundedRectangle(cornerRadius: 2)
                        .fill(d.hourS[h] > 0 ? Pal.volt : Pal.bg3)
                        .frame(height: max(3, 64 * d.hourS[h] / peak))
                        .frame(maxWidth: .infinity)
                }
            }
            .frame(height: 64, alignment: .bottom)
            .accessibilityLabel("Riding time by hour of day")
            HStack {
                ForEach(["00", "06", "12", "18"], id: \.self) { Text($0).font(TGFont.label).foregroundStyle(Pal.tx3); Spacer() }
            }
            if let b = d.before10Pct { row("Before 10 am", "\(b)%") }
            if let e = d.earliestStart { row("Earliest start", e.formatted(date: .omitted, time: .shortened)) }
        }
    }

    // MARK: Pieces

    func section<C: View>(_ title: String, note: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle()
            VStack(alignment: .leading, spacing: Space.s12) {
                content()
                Text(note).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card(padding: Space.s16)
        }
    }

    func stat(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Text(value).font(TGFont.numS).foregroundStyle(Pal.tx1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    func row(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label).font(TGFont.bodyS).foregroundStyle(Pal.tx2)
            Spacer()
            Text(value).font(TGFont.button).foregroundStyle(Pal.tx1).monospacedDigit()
        }
    }

    func bar(_ f: Double, _ c: Color) -> some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Pal.bg3)
                Capsule().fill(c).frame(width: max(f > 0 ? 6 : 0, geo.size.width * f))
            }
        }
        .frame(height: 6)
    }

    func legend(_ c: Color, _ text: String) -> some View {
        HStack(spacing: 6) {
            Circle().fill(c).frame(width: 8, height: 8)
            Text(text).font(TGFont.caption).foregroundStyle(Pal.tx2)
        }
    }

    func missing(_ text: String) -> some View {
        Text(text).font(TGFont.bodyS).foregroundStyle(Pal.tx3)
    }
}

/// A month worked out, with the rider score of the month before it to compare with.
struct MonthInsights: Sendable {
    let month: DateInterval
    let insights: Insights
    let before: RiderMetrics?

    /// Reads every sample of two months, so away from the main thread.
    nonisolated static func read(_ month: DateInterval, before: DateInterval, demo: Bool, bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> MonthInsights {
        func of(_ m: DateInterval) -> Insights {
            autoreleasepool {
                let from = m.start, to = m.end
                let rides = (try? ModelContext(store).fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start >= from && $0.start < to && (demo || !$0.demo) }))) ?? []
                return InsightMath.of(rides.filter { $0.persistentModelID != recording && ($0.bikeKey == nil || $0.bikeKey == bike) }.map { ($0.facts(), $0.insightSamples) }, litresPerPoint: Tank.litres / 100)
            }
        }
        return MonthInsights(month: month, insights: of(month), before: of(before).rider)
    }
}
