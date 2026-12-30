import SwiftData
import SwiftUI
import TwistgripRides

/// One route: how long it takes, by when the rider leaves, what it uses, and what it's called. Never a fastest time.
struct RouteView: View {
    /// When any ride on it set off.
    let start: Date
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(FuelStore.self) private var fuels
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @State private var outline: RideOutline?
    @State private var use: RouteUse?
    @State private var name = ""
    /// The name `name` was last filled in from.
    @State private var given: String?
    @FocusState private var typing: Bool

    var body: some View {
        let book = RouteBook.shared, route = book.route(start)
        ScrollViewReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    if let route {
                        ScreenHeader(title: route.title, subtitle: "\(TripDay.rides(route.rides.count)) since \(RouteText.day(route.rides.last!.start)) · \(RouteText.distance(route.km))")
                            .accessibilityIdentifier("route-header")
                        line
                        times(route)
                        uses
                        naming(route, page).id("name")
                        GroupSection(title: "This route") {
                            Button { book.leaveOut(route); dismiss() } label: {
                                ListRow(title: "Leave it out", detail: "Its rides stay in the logbook. You can bring it back in Settings") {
                                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
                                }
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("route-leave-out")
                        }
                        CareNote("Rides on this route take its name. Matching happens on the phone and needs the ride's route, so rides without location aren't counted. Start and end have to be within 300\u{00A0}m.")
                    } else if book.settled {
                        ScreenHeader(title: "Regular route")
                        Text("This isn't a regular route now. It takes \(RegularRoute.minRides) rides between the same two places, and routes you left out are in Settings.")
                            .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                    } else {
                        // Until every ride has been placed, a missing route may only be on its way.
                        ScreenHeader(title: "Regular route")
                        ProgressView().tint(Pal.tx3).frame(maxWidth: .infinity, minHeight: 150)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollDismissesKeyboard(.interactively)
            .task(id: use == nil) {
                if use != nil, let to = LaunchArgs.value("-scrollTo") { page.scrollTo(to, anchor: .top) }
            }
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .looksForRoutes()
        .task(id: route?.rides) { await read(route) }
        .onChange(of: route?.saved?.name, initial: true) { _, n in given = n; name = n ?? "" }
    }

    private func read(_ route: RegularRoute?) async {
        guard let rides = route?.rides else { return }
        let key = bike.bikes.active?.key, fuel = bike.bikes.active?.model.sendsBars != true, store = context.container, recording = recorder.current?.persistentModelID
        outline = await Task.detached { RouteUse.outline(rides[0].start, store) }.value
        let read = Task.detached { RouteUse.of(rides, fuel: fuel, standing: true, bike: key, except: recording, store: store) }
        // Closing the page stops the reading.
        let found = await withTaskCancellationHandler { await read.value } onCancel: { read.cancel() }
        if !Task.isCancelled { use = found }
    }

    /// The route as the latest ride took it, with no map under it, so nothing about it leaves the phone.
    private var line: some View {
        Canvas { c, size in
            guard let o = outline else { return }
            let pad = 28.0, k = min((size.width - pad * 2) / max(o.width, 1), (size.height - pad * 2) / max(o.height, 1))
            let left = (size.width - o.width * k) / 2, top = (size.height - o.height * k) / 2
            let pts = o.points.map { CGPoint(x: left + $0.x * k, y: top + $0.y * k) }
            let way = Path { $0.addLines(pts) }
            func round(_ w: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: w, lineCap: .round, lineJoin: .round) }
            func dot(_ p: CGPoint) -> Path { Path(ellipseIn: CGRect(x: p.x - 6, y: p.y - 6, width: 12, height: 12)) }
            c.stroke(way, with: .color(Pal.volt.opacity(0.16)), style: round(16))
            c.stroke(way, with: .color(Pal.volt), style: round(4))
            c.fill(dot(pts[0]), with: .color(Pal.bg0))
            c.stroke(dot(pts[0]), with: .color(Pal.tx1), lineWidth: 3)
            c.fill(dot(pts[pts.count - 1]), with: .color(Pal.tx1))
        }
        .frame(height: 150)
        .background(Pal.bg1, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
        .accessibilityElement()
        .accessibilityLabel("Outline of the route")
        .accessibilityIdentifier("route-line")
    }

    // MARK: How long it takes

    private func times(_ r: RegularRoute) -> some View {
        GroupSection(title: "How long it takes") {
            SideBySide(alignment: .firstTextBaseline, spacing: Space.s8) {
                Text(RouteText.duration(r.time.middle)).font(TGFont.numM).monospacedDigit().foregroundStyle(Pal.tx1)
                if !large { Spacer(minLength: 0) }
                Text(RouteText.usually(r.time)).font(TGFont.bodyS).foregroundStyle(Pal.tx3)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("route-times")
            leaving(r.leaving())
        }
    }

    @ViewBuilder private func leaving(_ rows: [RegularRoute.Leaving]) -> some View {
        if rows.count > 1 {
            let top = rows.map(\.high).max()! * RouteText.room
            Text("By when you leave").labelStyle().padding(.top, Space.s8)
            if large {
                ForEach(rows.indices, id: \.self) { i in
                    VStack(alignment: .leading, spacing: Space.s4) {
                        leavingLabel(rows[i])
                        leavingTime(rows[i])
                        LeavingBar(row: rows[i], top: top)
                    }
                    .padding(.vertical, Space.s4)
                    .accessibilityElement(children: .combine)
                }
            } else {
                Grid(alignment: .leading, horizontalSpacing: Space.s12, verticalSpacing: 14) {
                    ForEach(rows.indices, id: \.self) { i in
                        GridRow {
                            leavingLabel(rows[i])
                            LeavingBar(row: rows[i], top: top)
                            leavingTime(rows[i]).gridColumnAlignment(.trailing)
                        }
                    }
                }
                .padding(.vertical, Space.s8)
            }
            if rows.contains(where: \.few) {
                Text("Grey: only one or two rides so far.").font(TGFont.bodyS).foregroundStyle(Pal.tx3)
            }
        }
    }

    private func leavingLabel(_ r: RegularRoute.Leaving) -> some View {
        Text(RouteText.leaving(r)).font(TGFont.bodyS).foregroundStyle(Pal.tx3).fixedSize(horizontal: !large, vertical: false)
    }

    private func leavingTime(_ r: RegularRoute.Leaving) -> some View {
        Text(RouteText.duration(r.middle)).font(TGFont.numS).monospacedDigit().foregroundStyle(Pal.tx1).fixedSize()
    }

    // MARK: What it uses

    @ViewBuilder private var uses: some View {
        if let u = use, u.mileage != nil || u.litres != nil || u.standingS != nil {
            GroupSection(title: "What it uses") {
                if let m = u.mileage {
                    row("Mileage", u.band.map { "Usually \(RouteText.mileage($0))" } ?? "km/L, over all of these rides", Fmt.km(m), "route-mileage")
                    if u.litres != nil || u.standingS != nil { RowDivider() }
                }
                if let l = u.litres {
                    row("Fuel each time", u.byGauge ? "From the gauge" : "From the distance", Fmt.about(Fmt.money(l * fuels.now.perLitre)), "route-fuel")
                    if u.standingS != nil { RowDivider() }
                }
                if let s = u.standingS {
                    row("Time standing still", "Lights and traffic, engine on", s < 30 ? "< 1 min" : RouteText.duration(s), "route-standing")
                }
            }
            .id("uses")
        }
    }

    private func row(_ title: String, _ detail: String, _ value: String, _ id: String) -> some View {
        SideBySide(alignment: .center, spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(TGFont.body).foregroundStyle(Pal.tx1)
                Text(detail).font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
            if !large { Spacer(minLength: 0) }
            Text(value).font(TGFont.numS).monospacedDigit().foregroundStyle(Pal.tx1).fixedSize()
        }
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(id)
    }

    // MARK: Its name

    private func naming(_ r: RegularRoute, _ page: ScrollViewProxy) -> some View {
        let changed = name.trimmingCharacters(in: .whitespaces) != (given ?? "")
        return VStack(alignment: .leading, spacing: Space.s8) {
            Text("Name").labelStyle()
            VStack(alignment: .leading, spacing: 2) {
                Text("Route name").labelStyle()
                TextField("", text: $name, prompt: Text(given == nil ? r.title : "Name it by its places").foregroundStyle(Pal.tx4))
                    .font(TGFont.body).foregroundStyle(Pal.tx1).tint(Pal.volt)
                    .textInputAutocapitalization(.sentences).submitLabel(.done)
                    .focused($typing)
                    .onChange(of: name) { _, n in if n.count > RegularRoute.maxName { name = String(n.prefix(RegularRoute.maxName)) } }
                    .onSubmit { if changed { RouteBook.shared.rename(r, name) } }
                    .accessibilityLabel("Route name")
                    .accessibilityIdentifier("route-name")
            }
            .padding(.horizontal, Space.s16).padding(.vertical, 10)
            .background(Pal.bg1, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: Space.card, style: .continuous).stroke(changed ? Pal.volt : .clear))
            .contentShape(Rectangle())
            .onTapGesture { typing = true }
            if changed {
                SideBySide(spacing: Space.s8) {
                    Button("Cancel") { name = given ?? ""; typing = false }
                        .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("route-name-cancel")
                    Button("Save") { typing = false; RouteBook.shared.rename(r, name) }
                        .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("route-name-save")
                }
                .id("name-buttons")
                // They come in under the field, where the keyboard would hide them.
                .onAppear { withAnimation { page.scrollTo("name-buttons", anchor: .center) } }
            }
        }
    }
}

/// The band of times for one part of the day, on a bar from nothing.
private struct LeavingBar: View {
    let row: RegularRoute.Leaving
    let top: Double

    var body: some View {
        Canvas { c, size in
            c.fill(Path(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 5), with: .color(Pal.bg2))
            let x0 = row.low / top * size.width, x1 = row.high / top * size.width
            // One ride has no width of its own: it is a mark.
            let w = max(x1 - x0, 6)
            c.fill(Path(roundedRect: CGRect(x: (x0 + x1 - w) / 2, y: 0, width: w, height: size.height), cornerRadius: min(5, w / 2)), with: .color(row.few ? Pal.tx4 : Pal.volt))
        }
        .frame(height: 10)
        .accessibilityHidden(true)
    }
}
