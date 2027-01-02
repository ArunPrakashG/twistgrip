import SwiftUI
import TwistgripProtocol
import TwistgripRides
import UniformTypeIdentifiers

/// The words and numbers the planned route pages share.
private enum RideTo {
    /// A distance to ride and its unit: "240" m, "6.2" km, "86" km.
    static func distance(_ m: Double) -> (value: String, unit: String) {
        if m < 995 { return ("\(Int(m / 10) * 10)", "m") }
        let km = m / 1000
        return (km < 9.95 ? Fmt.km(km) : Int(km.rounded()).formatted(), "km")
    }
    static func words(_ m: Double) -> String { let d = distance(m); return "\(d.value)\u{00A0}\(d.unit)" }
    static func turns(_ n: Int) -> String { n == 0 ? "no turns in the file" : n == 1 ? "1 turn" : "\(n) turns" }

    static func arrow(_ k: RouteTurn.Kind) -> String {
        switch k {
        case .left: "arrow.turn.up.left"
        case .right: "arrow.turn.up.right"
        case .slightLeft, .keepLeft: "arrow.up.left"
        case .slightRight, .keepRight: "arrow.up.right"
        case .sharpLeft: "arrow.down.left"
        case .sharpRight: "arrow.down.right"
        case .uTurnLeft, .uTurnRight: "arrow.uturn.down"
        // Which way round depends on the country, and the file doesn't say.
        case .roundabout: "arrow.triangle.2.circlepath"
        }
    }
}

/// Opens a route file, or one opened before.
struct PlannedRoutesView: View {
    @Environment(PlannedRide.self) private var planned
    @State private var choosing = false
    @State private var reading = false
    @State private var problem: String?
    @State private var opened: RouteFile?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Planned route", subtitle: "Follow a GPX file on this phone, turn by turn if it has turns in it. Works without internet.")
                VStack(alignment: .leading, spacing: Space.s12) {
                    Button(reading ? "Reading the file" : "Open a GPX file") { choosing = true }
                        .buttonStyle(PrimaryButtonStyle()).disabled(reading).accessibilityIdentifier("route-open")
                    if let problem {
                        Text(problem).font(TGFont.bodyS).foregroundStyle(Pal.amber).fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("route-problem")
                    }
                }
                if !planned.files.isEmpty {
                    GroupSection(title: "Recent") {
                        ForEach(planned.files) { f in
                            if f.id != planned.files[0].id { RowDivider() }
                            Button { opened = f } label: {
                                ListRow(title: f.name, detail: "\(RideTo.words(f.km * 1000)) · \(RideTo.turns(f.turns))") {
                                    if planned.following?.id == f.id { Chip(text: "On", color: Pal.volt) }
                                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
                                }
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("route-file-\(f.name)")
                        }
                    }
                }
                CareNote("A file can also be opened from a chat or the Files app. Twistgrip doesn't plan routes. It follows ones made elsewhere.")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        // Every file, because apps disagree on what type a GPX file is. The reader decides.
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.item]) { picked in
            switch picked {
            case .success(let url): take(url)
            case .failure: problem = "Twistgrip couldn't open this file."
            }
        }
        .navigationDestination(item: $opened) { PlannedRouteView(id: $0.id, name: $0.name).id($0.id) }
        .onChange(of: planned.incoming, initial: true) { _, url in
            guard let url else { return }
            planned.incoming = nil
            take(url)
        }
        .onChange(of: planned.files, initial: true) { _, files in
            guard let n = LaunchArgs.value("-openPlanned").flatMap(Int.init), files.indices.contains(n), opened == nil, !Self.shown else { return }
            Self.shown = true
            opened = files[n]
        }
    }

    /// Screenshot runs open a file once.
    private static var shown = false

    private func take(_ url: URL) {
        (reading, problem) = (true, nil)
        Task {
            do { opened = try await planned.open(url) } catch {
                opened = nil
                problem = (error as? GpxProblem)?.words ?? "Twistgrip couldn't open this file."
            }
            reading = false
        }
    }
}

/// One route file: what is in it before the ride, and the way along it during one.
struct PlannedRouteView: View {
    let id: Int64
    let name: String
    @Environment(PlannedRide.self) private var planned
    @Environment(Recorder.self) private var recorder
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @State private var route: PlannedRoute?
    @State private var missing = false
    @State private var confirmRemove = false

    var body: some View {
        let following = planned.following.flatMap { $0.id == id ? $0 : nil }
        let awake = keepScreenOn && following != nil && recorder.current != nil
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s12) {
                ScreenHeader(title: following?.route.name ?? route?.name ?? name).padding(.bottom, Space.s8)
                if let following {
                    follow(following)
                } else if let route {
                    preview(route)
                } else if missing {
                    Text("This route isn't on this phone any more.").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                } else {
                    ProgressView().tint(Pal.tx2).frame(maxWidth: .infinity, minHeight: 224)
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
        .task {
            route = await planned.read(id)
            missing = route == nil
        }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = awake }
        .onChange(of: awake) { _, on in UIApplication.shared.isIdleTimerDisabled = on }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }

    // MARK: Before the ride

    @ViewBuilder private func preview(_ r: PlannedRoute) -> some View {
        let far = RideTo.distance(r.lengthM)
        RouteDrawing(route: r, now: nil).frame(height: 224)
        if r.turns.isEmpty {
            VStack(alignment: .leading, spacing: Space.s4) {
                Text("This file has no turns in it").font(TGFont.button).foregroundStyle(Pal.tx1)
                Text("It's only a line, \(far.value)\u{00A0}\(far.unit) long. You'll get the distance left and a warning when you leave it, but no turn arrows.")
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .card(padding: Space.s16)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("route-no-turns")
        } else {
            TileGrid(columns: 2) {
                MetricTile(label: "Distance", value: far.value, unit: far.unit)
                MetricTile(label: "Turns", value: "\(r.turns.count)")
            }
        }
        if !r.turns.isEmpty { OnTheBike(following: false) }
        LocationNeeded()
        Button("Follow this route") { planned.follow(id, r, reversed: false) }
            .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("route-follow")
        if !r.turns.isEmpty {
            Button("Start from the other end") { planned.follow(id, r, reversed: true) }
                .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("route-reverse")
        }
        CareNote(r.turns.isEmpty ? "Working turns out from the line would call every hairpin a turn, so it doesn't guess."
                 : "The turns are the ones written in the file. From the other end lefts and rights swap, and one-way roads aren't checked.")
        if let other = planned.following { CareNote("This stops following \(other.route.name).") }
        Button("Remove this route", role: .destructive) { confirmRemove = true }
            .font(TGFont.button).foregroundStyle(Pal.red)
            .frame(maxWidth: .infinity, minHeight: 44)
            .accessibilityIdentifier("route-remove")
            .confirmationDialog("Remove \(r.name)?", isPresented: $confirmRemove, titleVisibility: .visible) {
                Button("Remove route", role: .destructive) { Task { await planned.remove(id); dismiss() } }
            } message: { Text("Twistgrip's copy goes from this phone. The file you opened stays where it is.") }
    }

    // MARK: During it

    @ViewBuilder private func follow(_ f: PlannedRide.Following) -> some View {
        let now = planned.now
        RouteDrawing(route: f.route, now: now).frame(height: 200)
        Instruction(route: f.route, now: now, riding: recorder.current != nil)
        TileGrid(columns: 2) {
            if case .on(_, let left, _) = now {
                let d = RideTo.distance(left)
                MetricTile(label: "Left to go", value: d.value, unit: d.unit)
            } else {
                MetricTile(label: "Left to go", value: nil)
            }
            SpeedTile()
        }
        switch now {
        case .waiting, .noFix: LocationNeeded()
        default: EmptyView()
        }
        if !f.route.turns.isEmpty { OnTheBike(following: true) }
        Button(isArrived(now) ? "Done" : "Stop following") { planned.stop() }
            .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("route-stop")
        CareNote(f.route.turns.isEmpty ? "This file has no turns in it, so there are no arrows. It doesn't work out a new way if you leave the line."
                 : "Arrows stop when you leave the line, until you're back on it. It doesn't work out a new way. With no GPS fix for 10 seconds it says so and also stops the arrows.")
    }

    private func isArrived(_ n: RouteNow) -> Bool { if case .arrived = n { true } else { false } }
}

/// The switch for the turns on the bike's display, and what the bike is being shown.
private struct OnTheBike: View {
    let following: Bool
    @Environment(BikeModel.self) private var bike
    @Environment(PlannedRide.self) private var planned

    var body: some View {
        @Bindable var planned = planned
        if bike.profile.clusterFeatures {
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("On the bike's display").labelStyle()
                if following, planned.turnsOnBike { display }
                Toggle(isOn: $planned.turnsOnBike) {
                    ListRow(title: "Show the turns there too", detail: "Experimental. Nobody has seen it work on a bike yet, so it may not, or get a turn wrong.")
                }
                .tint(Pal.volt)
                .card(padding: Space.s16)
                .accessibilityIdentifier("route-on-bike")
            }
            .padding(.vertical, Space.s8)
        }
    }

    /// In white on black, as the cluster draws it, and in metres and kilometres, as the frame carries it.
    private var display: some View {
        let on = bike.source != .none
        return HStack(spacing: Space.s20) {
            if on, let s = planned.step {
                Image(systemName: s.arriving ? "flag" : s.turn.map(RideTo.arrow) ?? "flag").font(.system(size: 36, weight: .medium)).foregroundStyle(.white)
                    .frame(width: 44).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(s.distanceM < 1000 ? "\(s.distanceM)\u{00A0}m" : "\(Fmt.km(Double(s.distanceM) / 1000))\u{00A0}km").font(TGFont.numM).monospacedDigit().foregroundStyle(.white)
                    Text("\(RideTo.words(Double(s.remainingM))) left").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                }
            } else {
                Text(on ? "Nothing to show" : "The bike isn't connected").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 88)
        .padding(.horizontal, Space.s16)
        .background(.black, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: Space.card, style: .continuous).strokeBorder(Pal.bg3, lineWidth: 4))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("route-display")
    }
}

/// On its own, because the bike sends about ten readings a second.
private struct SpeedTile: View {
    @Environment(BikeModel.self) private var bike
    var body: some View {
        let kmh = bike.source != .none && bike.isLive() ? bike.telemetry.value(Field.speedKmh) : nil
        MetricTile(label: "Speed", value: kmh.map { "\($0)" }, unit: "km/h")
    }
}

/// The one thing to know now: the next turn, the way back, or why there is neither.
private struct Instruction: View {
    let route: PlannedRoute
    let now: RouteNow
    let riding: Bool

    private struct Said { var icon: String, tint: Color, big: String? = nil, words: String }

    private var said: Said {
        switch now {
        case .on(_, _, let next?):
            return Said(icon: RideTo.arrow(next.turn.kind), tint: Pal.volt, big: RideTo.words(next.toM),
                        words: "\(next.turn.label), then \(RideTo.words(next.thenM)) \(next.thenEnds ? "to the end" : "straight")")
        case .on(_, let left, nil):
            return route.turns.isEmpty ? Said(icon: RouteText.icon, tint: Pal.volt, big: RideTo.words(left), words: "On the route")
                : Said(icon: "flag", tint: Pal.volt, big: RideTo.words(left), words: "To the end, with no more turns in the file")
        case .off(_, let off, let toward, _, _):
            return Said(icon: "exclamationmark.triangle", tint: Pal.amber, big: RideTo.words(off), words: "Off the route" + (toward.map { ". It's \($0.rawValue)" } ?? ""))
        case .arrived:
            return Said(icon: "flag", tint: Pal.volt, words: "You're at the end of the route")
        case .waiting, .noFix:
            if !riding { return Said(icon: "location.slash", tint: Pal.tx2, words: "Starts with your ride. Your location is read only while a ride records.") }
            if case .noFix = now { return Said(icon: "location.slash", tint: Pal.amber, words: "No GPS fix for 10 seconds. The arrows are back when it is.") }
            return Said(icon: "location.slash", tint: Pal.tx2, words: "Waiting for GPS")
        }
    }

    var body: some View {
        let s = said
        HStack(spacing: Space.s16) {
            Image(systemName: s.icon).font(.system(size: s.big == nil ? 26 : 40, weight: .medium)).foregroundStyle(s.tint)
                .frame(width: s.big == nil ? 32 : 52).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                if let big = s.big { Text(big).font(TGFont.archivo(44, width: 66, weight: 700)).foregroundStyle(Pal.tx1).lineLimit(1).minimumScaleFactor(0.6) }
                Text(s.words).font(TGFont.body).foregroundStyle(s.big == nil ? Pal.tx1 : Pal.tx2).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
        .frame(maxWidth: .infinity, minHeight: 92, alignment: .leading)
        .background(Pal.bg2, in: RoundedRectangle(cornerRadius: Space.card))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("route-instruction")
    }
}

private struct LocationNeeded: View {
    @Environment(LocationKeeper.self) private var location
    @Environment(\.openURL) private var openURL

    var body: some View {
        let status = location.authorization
        if status != .authorizedAlways, status != .authorizedWhenInUse {
            ListRow(title: "Location", detail: "Needed to follow a route. Read only while a ride records.", systemImage: "location.slash") {
                Button(status == .notDetermined ? "Allow" : "Open") {
                    if status == .notDetermined { location.requestWhenInUse() } else { openURL(URL(string: UIApplication.openSettingsURLString)!) }
                }
                .foregroundStyle(Pal.volt).frame(minHeight: 44)
            }
            .card(padding: Space.s16)
            .accessibilityIdentifier("route-permission")
        }
    }
}

/// The route as a line, with no map tiles so that it works offline. `now` adds where the ride is and what is behind it.
private struct RouteDrawing: View {
    private let flat: Flat
    private let now: RouteNow?

    init(route: PlannedRoute, now: RouteNow?) { flat = Flat(route.line); self.now = now }

    /// Every point in metres east and south of the line's corner, thinned to what a phone can show.
    private struct Flat {
        let west, north, kx: Double
        let points: [CGPoint], along: [Double]
        let size: CGSize

        init(_ l: RouteLine) {
            let w = l.lons.min()!, n = l.lats.max()!, s = l.lats.min()!
            let k = 111_320 * cos((s + n) / 2 * .pi / 180)
            var pick = Array(stride(from: 0, to: l.lats.count, by: max(1, l.lats.count / 700)))
            if pick.last != l.lats.count - 1 { pick.append(l.lats.count - 1) }
            (west, north, kx) = (w, n, k)
            points = pick.map { CGPoint(x: (l.lons[$0] - w) * k, y: (n - l.lats[$0]) * 111_320) }
            along = pick.map { l.along[$0] }
            size = CGSize(width: max(1, (l.lons.max()! - w) * k), height: max(1, (n - s) * 111_320))
        }
        func at(_ lat: Double, _ lon: Double) -> CGPoint { CGPoint(x: (lon - west) * kx, y: (north - lat) * 111_320) }
    }

    private var words: String {
        if case .off = now { return "The route, with you off it" }
        return now?.at == nil ? "The route" : "The route, with where you are on it"
    }

    var body: some View {
        Canvas { c, box in
            let pad = 28.0
            let scale = min((box.width - pad * 2) / flat.size.width, (box.height - pad * 2) / flat.size.height)
            let dx = (box.width - flat.size.width * scale) / 2, dy = (box.height - flat.size.height * scale) / 2
            func on(_ p: CGPoint) -> CGPoint { CGPoint(x: dx + p.x * scale, y: dy + p.y * scale) }
            func dot(_ p: CGPoint, _ r: Double) -> Path { Path(ellipseIn: CGRect(x: p.x - r, y: p.y - r, width: r * 2, height: r * 2)) }
            func line(_ pts: [CGPoint]) -> Path { Path { $0.addLines(pts.map(on)) } }
            let stroke = StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round)

            var off: CGPoint?, stale = false
            if case .off(_, _, _, let lat, let lon) = now { off = flat.at(lat, lon) }
            if case .noFix = now { stale = true }
            c.stroke(line(flat.points), with: .color(now == nil ? Pal.volt : Pal.tx1), style: stroke)
            if let at = now?.at {
                var behind = zip(flat.points, flat.along).filter { $0.1 <= at.alongM }.map(\.0)
                if off == nil { behind.append(flat.at(at.lat, at.lon)) }
                if behind.count > 1 { c.stroke(line(behind), with: .color(Pal.volt), style: stroke) }
            }
            for end in [flat.points[0], flat.points[flat.points.count - 1]] { c.fill(dot(on(end), 5.5), with: .color(Pal.tx1)) }
            if let at = now?.at {
                // Far off the route, the dot waits at the edge of the card on its own side.
                let p = on(flat.at(at.lat, at.lon)), edge = 14.0
                let me = CGPoint(x: min(max(p.x, edge), box.width - edge), y: min(max(p.y, edge), box.height - edge))
                if let off { c.stroke(Path { $0.addLines([on(off), me]) }, with: .color(Pal.amber), style: StrokeStyle(lineWidth: 2, dash: [4, 4])) }
                c.fill(dot(me, 9), with: .color(Pal.bg1))
                if stale { c.stroke(dot(me, 6), with: .color(Pal.tx3), lineWidth: 2) } else { c.fill(dot(me, 7), with: .color(off == nil ? Pal.volt : Pal.amber)) }
            }
        }
        .background(Pal.bg1, in: RoundedRectangle(cornerRadius: Space.card))
        .clipShape(RoundedRectangle(cornerRadius: Space.card))
        .accessibilityElement()
        .accessibilityLabel(words)
        .accessibilityIdentifier("route-line")
    }
}
