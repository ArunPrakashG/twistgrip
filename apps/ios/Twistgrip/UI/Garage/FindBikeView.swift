import CoreLocation
import MapKit
import SwiftData
import SwiftUI
import TwistgripRides

/// Where the active bike was left: the last GPS fix its rides recorded. The page never reads the phone's own location,
/// because Twistgrip does that only while a ride records.
struct FindBikeView: View {
    private struct Found: Equatable {
        let spot: ParkedSpot
        /// When the bike was left there, or last seen there if it rode on without GPS.
        let at: Date
        let demo: Bool
        /// A newer ride recorded no position at all, so the bike has most likely moved.
        let riddenSince: Bool
    }

    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(LocationKeeper.self) private var location
    @Environment(\.modelContext) private var context
    @Environment(\.openURL) private var openURL
    @State private var found: Found?
    @State private var looked = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Find my bike")
                if let found {
                    map(found)
                    details(found)
                } else if looked {
                    GroupNote("No parking spot yet. When a ride ends with GPS on, Twistgrip keeps where the bike was left.").card()
                }
                if looked { permission }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        // Again when the app moves to another bike, or a ride starts or ends with the page open.
        .task(id: "\(bike.bikes.active?.key ?? "") \(recorder.recording)") {
            found = look()
            looked = true
        }
    }

    // MARK: The spot

    /// Goes back through the bike's rides, newest first, to the first one with a position.
    private func look() -> Found? {
        var latest = FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])
        latest.fetchLimit = 60
        let rides = ((try? context.fetch(latest)) ?? []).filter { $0 !== recorder.current && bike.counts($0) }
        for (i, r) in rides.prefix(10).enumerated() {
            guard let spot = ParkedSpot(r.sortedSamples.map { .init(t: $0.t, speedKmh: $0.speedKmh, lat: $0.lat, lon: $0.lon) }) else { continue }
            return Found(spot: spot, at: spot.exact ? r.end : r.start.addingTimeInterval(spot.t), demo: r.demo, riddenSince: i > 0)
        }
        return nil
    }

    private func map(_ f: Found) -> some View {
        let at = CLLocationCoordinate2D(latitude: f.spot.lat, longitude: f.spot.lon)
        let across = max(400, f.spot.riddenAfterM * 2.6)
        return Map(initialPosition: .region(MKCoordinateRegion(center: at, latitudinalMeters: across, longitudinalMeters: across)),
                   interactionModes: [.zoom, .pan]) {
            // It rode on without GPS: somewhere in this circle, not at its centre.
            if !f.spot.exact {
                MapCircle(center: at, radius: f.spot.riddenAfterM).foregroundStyle(Pal.volt.opacity(0.12)).stroke(Pal.volt.opacity(0.6), lineWidth: 1)
            }
            Annotation("Your bike", coordinate: at) {
                Circle().fill(f.spot.exact ? Pal.volt : Pal.bg1).frame(width: 18, height: 18)
                    .overlay(Circle().stroke(f.spot.exact ? Pal.inkOnFill : Pal.volt, lineWidth: 3))
            }
            .annotationTitles(.hidden)
        }
        .mapStyle(.standard(elevation: .flat, emphasis: .muted))
        .environment(\.colorScheme, .dark)
        // The camera is set only once, so another spot needs another map.
        .id("\(f.spot.lat) \(f.spot.lon)")
        .frame(height: 360)
        .clipShape(RoundedRectangle(cornerRadius: Space.card, style: .continuous))
        .accessibilityLabel("Map with the bike \(f.spot.exact ? "parked" : "last seen") \(When.at(f.at))")
        .accessibilityIdentifier("find-bike-map")
    }

    private func details(_ f: Found) -> some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            SideBySide(alignment: .center) {
                Text("Your \(bike.profile.shortName)").labelStyle().frame(maxWidth: .infinity, alignment: .leading)
                Chip(text: "\(f.demo ? "Demo" : "Last seen") · \(When.short(f.at))")
            }
            VStack(alignment: .leading, spacing: Space.s4) {
                Text("\(f.spot.exact ? "Parked" : "Last seen") \(When.at(f.at))")
                    .font(TGFont.titleM).monospacedDigit().foregroundStyle(Pal.tx1).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("find-bike-headline")
                Text(f.spot.exact ? "The last GPS fix of that ride" : "GPS was lost there. The bike went on for about \(Self.metres(f.spot.riddenAfterM)), so look inside the circle.")
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            }
            if recorder.recording {
                warning("A ride is recording now. This is from before it.")
            } else if f.riddenSince {
                warning("A later ride had no GPS, so the bike may be somewhere else.")
            }
            SideBySide {
                Button("Walk there") { walk(f.spot) }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("find-bike-walk")
                ShareLink(item: f.spot.shareText) { Text("Share") }.buttonStyle(SecondaryButtonStyle())
                    .accessibilityLabel("Share where the bike is").accessibilityIdentifier("find-bike-share")
            }
        }
        .card()
    }

    private func warning(_ text: String) -> some View {
        Text(text).font(TGFont.bodyS).foregroundStyle(Pal.amber).fixedSize(horizontal: false, vertical: true)
    }

    private static func metres(_ m: Double) -> String { m < 1000 ? "\(Int((m / 10).rounded()) * 10) m" : "\(Fmt.km(m / 1000)) km" }

    /// Apple Maps shows the way and reads the phone's location itself.
    private func walk(_ s: ParkedSpot) {
        let to = MKMapItem(placemark: MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: s.lat, longitude: s.lon)))
        to.name = "My bike"
        to.openInMaps(launchOptions: [MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeWalking])
    }

    // MARK: Access

    @ViewBuilder private var permission: some View {
        switch location.authorization {
        case .authorizedAlways, .authorizedWhenInUse: EmptyView()
        case .notDetermined:
            ListRow(title: "Twistgrip can't save where you park", detail: "It has no access to your location while a ride records", systemImage: "location.slash") {
                Button("Allow") { location.requestWhenInUse() }.foregroundStyle(Pal.volt).frame(minHeight: 44)
            }
            .card()
        default:
            ListRow(title: "Twistgrip can't save where you park", detail: "Location is off for Twistgrip in iOS Settings", systemImage: "location.slash") {
                Button("Open") { openURL(URL(string: UIApplication.openSettingsURLString)!) }.foregroundStyle(Pal.volt).frame(minHeight: 44)
            }
            .card()
        }
    }
}

/// Times in the rider's words. One from another day says which: on its own, a time reads as today's.
private enum When {
    static func time(_ d: Date) -> String { d.formatted(date: .omitted, time: .shortened) }

    /// "yesterday", "21 Dec", or nil for today.
    static func day(_ d: Date) -> String? {
        let c = Calendar.current
        if c.isDateInToday(d) { return nil }
        if c.isDateInYesterday(d) { return "yesterday" }
        let day = Date.FormatStyle.dateTime.day().month(.abbreviated)
        return d.formatted(c.isDate(d, equalTo: .now, toGranularity: .year) ? day : day.year())
    }

    /// "at 7:49 PM", "yesterday at 7:49 PM".
    static func at(_ d: Date) -> String { [day(d), "at \(time(d))"].compactMap { $0 }.joined(separator: " ") }
    static func short(_ d: Date) -> String { day(d) ?? time(d) }
}

/// The way in from the Garage, with when the bike's last ride ended.
struct FindBikeLink: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Query private var latest: [Ride]

    init(bike: String?) {
        var d = FetchDescriptor<Ride>(predicate: #Predicate { $0.bikeKey == nil || $0.bikeKey == bike }, sortBy: [SortDescriptor(\.start, order: .reverse)])
        // Past the ride being recorded and the demo's, which don't count once there is a bike.
        d.fetchLimit = 10
        _latest = Query(d)
    }

    var body: some View {
        NavigationLink { FindBikeView() } label: {
            ListRow(title: "Find my bike", detail: detail, systemImage: "mappin.and.ellipse") {
                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
            }
            .card()
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("garage-find-bike")
    }

    private var detail: String {
        guard let r = latest.first(where: { $0 !== recorder.current && bike.counts($0) }) else { return "Where your last ride left it" }
        return "Last ride ended \(When.at(r.end))\(r.demo ? " (demo)" : "")"
    }
}
