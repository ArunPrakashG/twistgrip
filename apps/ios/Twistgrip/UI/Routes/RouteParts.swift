import SwiftUI
import TwistgripRides

/// The words and drawings the route pages share with a ride's page.
enum RouteText {
    static let icon = "point.topleft.down.to.point.bottomright.curvepath"

    /// Whole minutes, so a time and the band it is held against are rounded alike.
    static func minutes(_ s: Double) -> Int { Int((s / 60).rounded()) }
    static func duration(_ s: Double) -> String { Fmt.duration(Double(minutes(s) * 60)) }

    /// "28" and "41 min", or both in full once an hour is in it. No low end when both round alike.
    static func ends(_ u: Usual) -> (low: String?, high: String) {
        if minutes(u.low) == minutes(u.high) { return (nil, duration(u.high)) }
        return minutes(u.high) < 60 ? ("\(minutes(u.low))", "\(minutes(u.high)) min") : (duration(u.low), duration(u.high))
    }

    /// "usually 28 to 41", beside a figure that has the unit.
    static func usually(_ u: Usual) -> String {
        let e = ends(u)
        guard let low = e.low else { return "about the same each time" }
        return "usually \(low) to \(minutes(u.high) < 60 ? "\(minutes(u.high))" : e.high)"
    }

    static func time(_ n: Int) -> String {
        if n == 1 { return "first" }
        if (11...13).contains(n % 100) { return "\(n)th" }
        return "\(n)" + ([1: "st", 2: "nd", 3: "rd"][n % 10] ?? "th")
    }

    /// "31 to 35 km/L", or "about 33 km/L" when both ends round alike.
    static func mileage(_ u: Usual) -> String {
        let a = Int(u.low.rounded()), b = Int(u.high.rounded())
        return a == b ? "about \(a)\u{00A0}km/L" : "\(a) to \(b)\u{00A0}km/L"
    }

    /// "14 km", or "3.2 km" for a short one.
    static func distance(_ km: Double) -> String { km < 9.95 ? "\(Fmt.km(km)) km" : "\(Int(km.rounded())) km" }

    static func day(_ d: Date) -> String {
        Calendar.current.isDate(d, equalTo: .now, toGranularity: .year) ? d.formatted(.dateTime.day().month(.abbreviated)) : d.formatted(.dateTime.day().month(.abbreviated).year())
    }

    /// "Before 8 AM", "8 to 9 AM", "11 AM to 12 PM", "After 10 AM", with the phone's own clock.
    static func leaving(_ r: RegularRoute.Leaving) -> String {
        func word(_ h: Int) -> String {
            let day = Calendar.current.startOfDay(for: .now)
            return (Calendar.current.date(bySettingHour: h % 24, minute: 0, second: 0, of: day) ?? day).formatted(.dateTime.hour())
        }
        guard let from = r.from else { return "Before \(word(r.to ?? 0))" }
        guard let to = r.to else { return "After \(word(from))" }
        let a = word(from).split(whereSeparator: \.isWhitespace), b = word(to)
        return a.count == 2 && b.hasSuffix(a[1]) ? "\(a[0]) to \(b)" : "\(word(from)) to \(b)"
    }

    /// Room past the longest time on a bar.
    static let room = 1.17
}

/// On a ride's page: how it compares with the others between the same two places. Nothing on a ride that isn't on a route.
struct RideRouteCard: View {
    let start: Date
    let seconds: Double
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @State private var use = RouteUse()
    @State private var open = LaunchArgs.has("-openRideRoute")

    var body: some View {
        if let route = RouteBook.shared.route(start) {
            card(route)
                .task(id: route.rides) {
                    let rides = route.rides, key = bike.bikes.active?.key, fuel = bike.bikes.active?.model.sendsBars != true
                    let store = context.container, recording = recorder.current?.persistentModelID
                    use = await Task.detached { RouteUse.of(rides, fuel: fuel, standing: false, bike: key, except: recording, store: store) }.value
                }
                .navigationDestination(isPresented: $open) { RouteView(start: start) }
        }
    }

    private func card(_ r: RegularRoute) -> some View {
        let took = RouteText.minutes(seconds)
        let how = took > RouteText.minutes(r.time.high) ? "longer than usual" : took < RouteText.minutes(r.time.low) ? "shorter than usual" : "as usual"
        let mileage = use.band.map { " Mileage is usually \(RouteText.mileage($0))." } ?? use.mileage.map { " Mileage is about \(Fmt.km($0))\u{00A0}km/L over these rides." } ?? ""
        return Button { open = true } label: {
            VStack(alignment: .leading, spacing: Space.s12) {
                HStack(spacing: Space.s12) {
                    Image(systemName: RouteText.icon).foregroundStyle(Pal.volt).dynamicTypeSize(...DynamicTypeSize.xLarge)
                    Text("Your \(RouteText.time(r.number(start))) time on this route").font(TGFont.button).foregroundStyle(Pal.tx1)
                        .multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
                }
                TimeBand(usual: r.time, at: seconds)
                Text("\(RouteText.duration(seconds)), \(how).\(mileage)").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                    .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            }
            .card(padding: Space.s16)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityHint("Opens this route")
        .accessibilityIdentifier("ride-route")
    }
}

/// The usual times as a band on a bar from nothing, with a mark where this ride fell, and the band's ends under it.
private struct TimeBand: View {
    let usual: Usual
    let at: Double

    var body: some View {
        let top = max(usual.high, at) * RouteText.room, ends = RouteText.ends(usual)
        VStack(spacing: 2) {
            Canvas { c, size in
                let bar = CGRect(x: 0, y: (size.height - 10) / 2, width: size.width, height: 10)
                c.fill(Path(roundedRect: bar, cornerRadius: 5), with: .color(Pal.bg2))
                let x0 = usual.low / top * size.width, x1 = usual.high / top * size.width
                c.fill(Path(roundedRect: CGRect(x: x0, y: bar.minY, width: x1 - x0, height: 10), cornerRadius: 5), with: .color(Pal.volt.opacity(0.32)))
                c.fill(Path(roundedRect: CGRect(x: at / top * size.width - 2, y: 0, width: 4, height: size.height), cornerRadius: 2), with: .color(Pal.volt))
            }
            .frame(height: 20)
            UnderBand(low: usual.low / top, high: usual.high / top) {
                if let low = ends.low { Text(low).labelStyle() }
                Text(ends.high).labelStyle()
            }
            .lineLimit(1)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Usually \(ends.low.map { "\($0) to " } ?? "")\(ends.high)")
    }
}

/// Two labels, each centred under its place on a bar, and pushed apart when a narrow band would put one over the other.
/// One label goes under the middle.
private struct UnderBand: Layout {
    let low, high: Double

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let s = subviews.map { $0.sizeThatFits(.unspecified) }
        return CGSize(width: proposal.replacingUnspecifiedDimensions().width, height: s.map(\.height).max() ?? 0)
    }

    func placeSubviews(in box: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let a = subviews[0].sizeThatFits(.unspecified).width
        guard subviews.count > 1 else {
            let x = max(0, min((low + high) / 2 * box.width - a / 2, box.width - a))
            return subviews[0].place(at: CGPoint(x: box.minX + x, y: box.minY), proposal: .unspecified)
        }
        let b = subviews[1].sizeThatFits(.unspecified).width, gap = 10.0
        var xa = low * box.width - a / 2, xb = high * box.width - b / 2
        let over = max(0, xa + a + gap - xb)
        xa -= over / 2
        xb = min(xb + over / 2, box.width - b)
        xa = max(0, min(xa, xb - gap - a))
        subviews[0].place(at: CGPoint(x: box.minX + xa, y: box.minY), proposal: .unspecified)
        subviews[1].place(at: CGPoint(x: box.minX + xb, y: box.minY), proposal: .unspecified)
    }
}

/// In the logbook: the routes ridden again and again, the most ridden first. Nothing until there is one.
struct RegularRoutesSection: View {
    @State private var all = false
    /// Any ride on the route.
    @State private var opened: Date?

    private static let most = 3
    /// Screenshot runs open the most ridden once.
    private static var shown = false

    var body: some View {
        if let routes = RouteBook.shared.routes, !routes.isEmpty {
            list(routes)
                .onChange(of: RouteBook.shared.settled, initial: true) { _, settled in
                    if LaunchArgs.has("-openRoute"), settled, !Self.shown { Self.shown = true; opened = routes[0].rides[0].start }
                }
                .navigationDestination(item: $opened) { RouteView(start: $0) }
        }
    }

    private func list(_ routes: [RegularRoute]) -> some View {
        GroupSection(title: "Regular routes") {
            ForEach(Array((all ? routes : Array(routes.prefix(Self.most))).enumerated()), id: \.element.rides[0].start) { i, r in
                if i > 0 { RowDivider() }
                // Only a town is known at one end of some routes, so two can read the same: the distance tells them apart.
                let twin = routes.filter { $0.title == r.title }.count > 1
                Button { opened = r.rides[0].start } label: {
                    ListRow(title: r.title, detail: "\(TripDay.rides(r.rides.count))\(twin ? " · \(RouteText.distance(r.km))" : "") · usually \(RouteText.duration(r.time.middle))",
                            systemImage: RouteText.icon) {
                        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("regular-route-\(i)")
            }
            if !all, routes.count > Self.most {
                RowDivider()
                Button("Show all \(routes.count) routes") { all = true }
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2).frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityIdentifier("regular-routes-all")
            }
        }
    }
}

/// In Settings: the routes left out, each a tap from coming back.
struct RoutesLeftOutView: View {
    var body: some View {
        let out = RouteBook.shared.leftOut
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                ScreenHeader(title: "Routes left out", subtitle: "Not listed in the logbook or compared on their rides.")
                if out.isEmpty {
                    Text("None. They're all back in the logbook.").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                } else {
                    VStack(alignment: .leading, spacing: Space.s8) {
                        ForEach(out) { r in
                            if r.id != out[0].id { RowDivider() }
                            SideBySide(alignment: .center, spacing: Space.s12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(r.label).font(TGFont.body).foregroundStyle(Pal.tx1)
                                    Text("Left out on \(RouteText.day(r.at))").font(TGFont.caption).foregroundStyle(Pal.tx3)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                Button("Bring back") { RouteBook.shared.bringBack(r) }
                                    .font(TGFont.button).foregroundStyle(Pal.volt).frame(minHeight: 44)
                                    .accessibilityIdentifier("route-bring-back")
                            }
                        }
                    }
                    .card(padding: Space.s16)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
    }
}

extension View {
    /// For a page that shows regular routes: looks for them again when the rides, the names or the bike change.
    func looksForRoutes() -> some View { modifier(RoutesLooked()) }
}

private struct RoutesLooked: ViewModifier {
    @Environment(BikeModel.self) private var bike

    func body(content: Content) -> some View {
        let key = bike.bikes.active?.key
        content.task(id: RouteBook.shared.need(key)) { await RouteBook.shared.look(key) }
    }
}
