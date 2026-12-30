import SwiftData
import SwiftUI
import TwistgripRides

/// The month at a glance, a calendar of riding days, and every ride.
struct LogbookView: View {
    /// Set by a tap on the lock screen: opens the ride that started then.
    @Binding var rideToOpen: Date?
    @Query(sort: \Ride.start, order: .reverse) private var rides: [Ride]
    @Query(sort: \FillUp.date, order: .reverse) private var fills: [FillUp]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @State private var month = Calendar.current.dateInterval(of: .month, for: .now)!
    /// The month in the calendar, which goes back as far as the logbook does.
    @State private var shown = Calendar.current.dateInterval(of: .month, for: .now)!
    /// Screenshot runs open the newest ride straight away.
    @State private var openNewest = LaunchArgs.has("-openFirstRide")
    @State private var openInsights = LaunchArgs.has("-openInsights")
    @State private var openRecords = LaunchArgs.has("-openRecords")
    @State private var openPlanned = LaunchArgs.has("-openPlanned")
    @Environment(PlannedRide.self) private var planned
    @State private var openDay = LaunchArgs.has("-openDay")

    var body: some View {
        let done = rides.filter { $0 !== recorder.current && bike.bikes.own($0.bikeKey) }
        let inMonth = done.filter { month.contains($0.start) && bike.counts($0) }
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Logbook", subtitle: "Rides log themselves when the bike moves.",
                             kicker: Date.now.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)))
                    .padding(.top, Space.s16)
                monthSummary(inMonth)
                SideBySide(spacing: Space.s12) {
                    link("Insights", "How you ride", "chart.bar.xaxis") { InsightsView() }
                    link("Records", "Your bests", "trophy") { RecordsView() }
                }
                calendar(done)
                plannedRow
                if done.contains(where: { !$0.demo }) {
                    RegularRoutesSection()
                    LongTripsSection()
                }
                if done.isEmpty {
                    Text("No rides yet. Ride off with the bike connected, or start the demo bike, and the ride appears here.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx3).card()
                } else {
                    Text("Rides").labelStyle()
                    LazyVStack(spacing: Space.s8) {
                        ForEach(done) { r in
                            NavigationLink { RideDetailView(ride: r) } label: { RideRow(ride: r) }
                                .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbar(.hidden, for: .navigationBar)
        .looksForRoutes()
        .navigationDestination(isPresented: $openInsights) { InsightsView() }
        .navigationDestination(isPresented: $openRecords) { RecordsView() }
        .navigationDestination(isPresented: $openPlanned) { PlannedRoutesView() }
        // A route file from another app. Its page reads it.
        .onChange(of: planned.incoming, initial: true) { _, url in if url != nil { openPlanned = true } }
        .navigationDestination(isPresented: $openDay) { LogDayView(day: rides.first?.start ?? .now) }
        .navigationDestination(isPresented: $openNewest) {
            if let r = rides.first(where: { $0 !== recorder.current && bike.bikes.own($0.bikeKey) }) { RideDetailView(ride: r) }
        }
        .navigationDestination(isPresented: Binding(get: { asked != nil }, set: { if !$0 { rideToOpen = nil } })) {
            if let asked { RideDetailView(ride: asked) }
        }
    }

    private var plannedRow: some View {
        Button { openPlanned = true } label: {
            ListRow(title: "Planned route", detail: planned.following.map { "Following \($0.route.name)" } ?? "Follow a GPX file you made elsewhere",
                    systemImage: "arrow.triangle.turn.up.right.diamond") {
                if planned.following != nil { Chip(text: "On", color: Pal.volt) }
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
            .card(padding: Space.s16)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("open-planned-route")
    }

    private var asked: Ride? {
        rideToOpen.flatMap { d in rides.first { $0 !== recorder.current && abs($0.start.timeIntervalSince(d)) < 1 } }
    }

    private func calendar(_ done: [Ride]) -> some View {
        let cal = Calendar.current
        let counted = done.filter(bike.counts), filled = fills.filter { bike.bikes.own($0.bikeKey) }
        let rides = counted.filter { shown.contains($0.start) }
        // Both lists are newest first.
        let oldest = [counted.last?.start, filled.last?.date].compactMap { $0 }.min()
        let current = cal.isDate(shown.start, equalTo: .now, toGranularity: .month)
        return VStack(spacing: Space.s12) {
            HStack(spacing: Space.s8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(shown.start.formatted(cal.isDate(shown.start, equalTo: .now, toGranularity: .year) ? .dateTime.month(.wide) : .dateTime.month(.wide).year()))
                        .font(TGFont.button).foregroundStyle(Pal.tx1).accessibilityIdentifier("calendar-month")
                    // This month's distance is right above; an earlier one's is only here.
                    if !current {
                        Text("\(Fmt.km(rides.reduce(0) { $0 + $1.distanceKm })) km").font(TGFont.caption).foregroundStyle(Pal.tx2)
                    }
                }
                Spacer(minLength: 0)
                StepButton(back: true, label: "Earlier month", id: "calendar-earlier",
                           to: oldest.flatMap { $0 < shown.start ? shown.start.addingTimeInterval(-1) : nil }) { show($0) }
                StepButton(back: false, label: "Later month", id: "calendar-later", to: current ? nil : shown.end) { show($0) }
            }
            MonthCalendar(month: shown, rides: rides, fills: filled.filter { shown.contains($0.date) })
        }
    }

    private func show(_ date: Date) { shown = Calendar.current.dateInterval(of: .month, for: date)! }

    private func link<D: View>(_ title: String, _ detail: String, _ icon: String, @ViewBuilder _ dest: @escaping () -> D) -> some View {
        NavigationLink { dest() } label: {
            HStack(spacing: Space.s12) {
                Image(systemName: icon).font(.system(size: 17, weight: .medium)).foregroundStyle(Pal.volt).frame(width: 22)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(TGFont.button).foregroundStyle(Pal.tx1)
                    Text(detail).font(TGFont.caption).foregroundStyle(Pal.tx3)
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card(padding: Space.s16)
        }
        .buttonStyle(.plain)
    }

    private func monthSummary(_ rs: [Ride]) -> some View {
        let km = rs.reduce(0) { $0 + $1.distanceKm }
        let time = rs.reduce(0) { $0 + $1.duration }
        let top = rs.map(\.topSpeedKmh).max()
        return VStack(alignment: .leading, spacing: Space.s12) {
            Text("\(month.start.formatted(.dateTime.month(.wide))) so far").labelStyle()
            Reading(value: Fmt.km(km), unit: "km", font: TGFont.numXL)
                .frame(height: 96, alignment: .leading)
            SideBySide(spacing: 0) {
                stat("Rides", "\(rs.count)", "")
                divider
                stat("Saddle time", Fmt.duration(time), "")
                divider
                stat("Top speed", top.map(String.init) ?? "–", "km/h")
            }
            if rs.contains(where: \.demo) {
                Text("Includes demo rides").font(TGFont.caption).foregroundStyle(Pal.tx4)
            }
        }
    }

    @ViewBuilder private var divider: some View {
        if !large { Rectangle().fill(Pal.hairline).frame(width: 1, height: 40).padding(.horizontal, Space.s12) }
    }

    private func stat(_ label: String, _ value: String, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Reading(value: value, unit: unit, font: TGFont.numS)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct RideRow: View {
    let ride: Ride
    var body: some View {
        let legs = RideLegs.shown(ride.legs)
        HStack(spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: Space.s8) {
                    Text(ride.title).font(TGFont.button).foregroundStyle(Pal.tx1)
                    if ride.demo { Chip(text: "Demo", color: Pal.tx3) }
                }
                Text("\(ride.start.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).hour().minute())) · \(Fmt.duration(ride.duration))")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
                if !legs.isEmpty {
                    LegStrip(legs: legs).padding(.top, 2)
                    Text(LegStrip.words(legs)).font(TGFont.caption).foregroundStyle(Pal.tx3)
                }
            }
            Spacer(minLength: 0)
            Reading(value: Fmt.km(ride.distanceKm), unit: "km", font: TGFont.numS)
            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
        }
        .card(padding: Space.s16)
    }
}

/// A month of days, each shaded by how far it was ridden. A day opens its rides.
struct MonthCalendar: View {
    let month: DateInterval
    let rides: [Ride]
    let fills: [FillUp]

    var body: some View {
        let cal = Calendar.current
        let days = cal.range(of: .day, in: .month, for: month.start)!.count
        let firstWeekday = (cal.component(.weekday, from: month.start) - cal.firstWeekday + 7) % 7
        var kmByDay: [Int: Double] = [:]
        for r in rides { kmByDay[cal.component(.day, from: r.start), default: 0] += r.distanceKm }
        let fillDays = Set(fills.map { cal.component(.day, from: $0.date) })
        let maxKm = max(1, kmByDay.values.max() ?? 1)
        let today = cal.isDate(.now, equalTo: month.start, toGranularity: .month) ? cal.component(.day, from: .now) : nil
        let symbols = cal.veryShortWeekdaySymbols
        let ordered = Array(symbols[(cal.firstWeekday - 1)...] + symbols[..<(cal.firstWeekday - 1)])

        return VStack(spacing: Space.s8) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 7), spacing: 6) {
                ForEach(Array(ordered.enumerated()), id: \.offset) { i, s in
                    Text(s).font(TGFont.label).foregroundStyle(Pal.tx4).id(-100 - i)
                }
                ForEach(-firstWeekday..<days, id: \.self) { i in
                    if i < 0 {
                        Color.clear.frame(height: 40)
                    } else {
                        let km = kmByDay[i + 1] ?? 0, fill = fillDays.contains(i + 1)
                        let cell = dayCell(i + 1, km: km, maxKm: maxKm, today: today, fill: fill)
                        if let date = cal.date(byAdding: .day, value: i, to: month.start), date <= .now {
                            NavigationLink { LogDayView(day: date) } label: { cell.contentShape(Rectangle()) }
                                .buttonStyle(.plain)
                                .accessibilityLabel("\(i + 1): \(km > 0 ? "\(Fmt.km(km)) km" : "no rides")\(fill ? ", fill-up" : "")")
                                .accessibilityIdentifier("calendar-day-\(i + 1)")
                        } else {
                            cell
                        }
                    }
                }
            }
            HStack {
                Text("Less").labelStyle(Pal.tx4)
                ForEach([0.3, 0.55, 0.8, 1.0], id: \.self) { o in
                    RoundedRectangle(cornerRadius: 2).fill(Pal.volt.opacity(o)).frame(width: 10, height: 10)
                }
                Text("More km").labelStyle(Pal.tx4)
                Spacer()
                Image(systemName: "drop.fill").font(.system(size: 9)).foregroundStyle(Pal.coolant)
                Text("Fill-up").labelStyle(Pal.tx4)
            }
        }
    }

    private func dayCell(_ d: Int, km: Double, maxKm: Double, today: Int?, fill: Bool) -> some View {
        let level = km == 0 ? 0 : 0.3 + 0.7 * km / maxKm
        return ZStack(alignment: .topLeading) {
            RoundedRectangle(cornerRadius: 8).fill(km > 0 ? Pal.volt.opacity(level) : Pal.bg1)
            RoundedRectangle(cornerRadius: 8).stroke(d == today ? Pal.tx1 : Pal.hairline, lineWidth: d == today ? 1.5 : 1)
            Text("\(d)").font(TGFont.mono(10, weight: 500).fixed).foregroundStyle(km > 0 ? Pal.inkOnFill : Pal.tx3).padding(5)
            if fill {
                Image(systemName: "drop.fill").font(.system(size: 8)).foregroundStyle(km > 0 ? Pal.inkOnFill : Pal.coolant)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing).padding(4)
            }
        }
        .frame(height: 40)
    }
}
