import CoreLocation
import SwiftData
import SwiftUI
import TwistgripProtocol
import TwistgripRides

struct SettingsView: View {
    @Environment(RainCheck.self) private var rain
    @Environment(CrashChecks.self) private var crash
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(LocationKeeper.self) private var location
    @Environment(\.modelContext) private var context
    @AppStorage(AlertPrefs.speedKmh) private var speedAlert = SpeedAlert.usual
    @AppStorage(Prefs.riderName) private var riderName = ""
    @AppStorage(Prefs.backgroundLocation) private var backgroundLocation = false
    @AppStorage(EngineTemp.prefKey) private var tempOffset = EngineTemp.offsetA
    @AppStorage(Prefs.cockpitTheme) private var cockpitTheme = CockpitTheme.night
    @AppStorage(Prefs.keepScreenOn) private var keepScreenOn = true
    @AppStorage(Prefs.rideOnLockScreen) private var rideOnLockScreen = true
    @AppStorage(Prefs.shiftRpm) private var shiftRpm = ShiftLight.usual
    @AppStorage(Prefs.joinStopMin) private var joinStopMin = RideLegs.usualWindow
    @Environment(LockScreenRide.self) private var lockScreen
    @Environment(\.openURL) private var openURL
    @State private var disclosure = false
    @State private var confirmForget = false
    @State private var confirmWipe = false
    @State private var groups = false
    @State private var openBikes = false
    @State private var renaming = false
    @State private var newName = ""
    @Environment(GroupAccount.self) private var account
    @Environment(GroupUploads.self) private var uploads
    @Environment(AppStore.self) private var store
    @Environment(DocumentStore.self) private var documents
    @Environment(FuelStore.self) private var fuels
    /// The document whose reminder was tapped.
    @State private var openDocument: String?
    @State private var openLeftOut = LaunchArgs.has("-openRoutesLeftOut")
    @State private var openReport = LaunchArgs.has("-openReport") || LaunchArgs.has("-openReportReady")

    var body: some View {
        @Bindable var bike = bike
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Settings").padding(.top, Space.s16)

                section("Bike") {
                    ListRow(title: bike.hasPairedBike ? bike.bikes.active?.name ?? "Your bike" : "No bike paired",
                            detail: linkDetail,
                            systemImage: "bicycle") {
                        if bike.hasPairedBike {
                            Button("Forget") { confirmForget = true }.foregroundStyle(Pal.red)
                        } else {
                            Button("Pair") { bike.pair() }.foregroundStyle(bike.link.busy ? Pal.tx4 : Pal.volt)
                                .disabled(bike.link.busy)
                        }
                    }
                    divider
                    if let active = bike.bikes.active {
                        Button { newName = active.name; renaming = true } label: {
                            ListRow(title: "Name", detail: active.name, systemImage: "pencil") {
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                        divider
                        Button { openBikes = true } label: {
                            ListRow(title: "Your bikes", detail: bike.bikes.shown.count > 1 ? "\(bike.bikes.shown.count) bikes. Switch, or add another" : "Add another bike",
                                    systemImage: "list.bullet.rectangle") {
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                        divider
                    }
                    ListRow(title: "Connection report",
                            detail: "What Bluetooth did when your bike connected or didn't. It stays on this phone unless you share it.",
                            systemImage: "doc.text") {
                        ShareLink(item: LinkLog.report(bike: bike.profile.name)) { Text("Share").foregroundStyle(Pal.volt) }
                    }
                    divider
                    Picker(selection: $bike.profile) {
                        ForEach(Models.all) { m in Text(m.name).tag(m) }
                    } label: {
                        ListRow(title: "Model", detail: bike.profile.support.label, systemImage: "list.bullet")
                    }
                    .pickerStyle(.navigationLink)
                    divider
                    Toggle(isOn: Binding(get: { bike.demoRunning }, set: { $0 ? bike.startDemo() : bike.stopDemo() })) {
                        ListRow(title: "Demo bike", detail: "An invented ride, to explore without a bike", systemImage: "play.circle")
                    }
                    .tint(Pal.volt)
                }

                DocumentsSection()

                if bike.bikes.active != nil {
                    section("History") {
                        Button { openReport = true } label: {
                            ListRow(title: "History report", detail: "A PDF for a buyer or a workshop", systemImage: "doc.richtext") {
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("open-report")
                    }
                }

                section("Cluster") {
                    VStack(alignment: .leading, spacing: Space.s8) {
                        Text(bike.profile.clusterFeatures ? "Your name under WELCOME" : "Your name").font(TGFont.body).foregroundStyle(Pal.tx1)
                        TextField("", text: $riderName, prompt: Text("Not set").foregroundStyle(Pal.tx4))
                            .font(TGFont.body).foregroundStyle(Pal.tx1)
                            .padding(Space.s12)
                            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 12))
                            .onSubmit { bike.ble.sendRiderName(riderName); uploads.kick() }
                        Text((bike.profile.clusterFeatures ? "Sent when the bike connects. Letters, numbers and spaces, up to 17."
                              : "Twistgrip doesn't send it to the \(bike.profile.shortName): what its display takes isn't known yet.") + (account.exists ? " Your groups see it too." : ""))
                            .font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    .padding(.vertical, Space.s4)
                }

                section("Cockpit") {
                    Picker(selection: $cockpitTheme) {
                        ForEach(CockpitTheme.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                    } label: {
                        ListRow(title: "Colours", detail: "Sunlight is dark ink on paper, for direct sun",
                                systemImage: "sun.max")
                    }
                    .pickerStyle(.navigationLink)
                    divider
                    Toggle(isOn: $keepScreenOn) {
                        ListRow(title: "Keep screen on", detail: "While the cockpit is open", systemImage: "iphone")
                    }
                    .tint(Pal.volt)
                    divider
                    if bike.bikes.active?.model.hasGears ?? bike.profile.hasGears {
                        VStack(spacing: Space.s4) {
                            ListRow(title: "Shift light", detail: "Flashes here; fills from \((shiftRpm - ShiftLight.fill).formatted())", systemImage: "light.max") {
                                Reading(value: shiftRpm.formatted(), unit: "rpm", font: TGFont.numS, color: Pal.volt)
                            }
                            Slider(value: Binding(get: { Double(shiftRpm) }, set: { shiftRpm = ShiftLight.within(Int(($0 / 100).rounded()) * 100) }),
                                   in: Double(ShiftLight.range.lowerBound)...Double(ShiftLight.range.upperBound), step: Double(ShiftLight.step))
                                .tint(Pal.volt)
                                .accessibilityLabel("Shift light").accessibilityValue("\(shiftRpm) rpm").accessibilityIdentifier("shift-slider")
                        }
                        .id("shift-light")
                        divider
                    }
                    if lockScreen.allowed {
                        Toggle(isOn: $rideOnLockScreen) {
                            ListRow(title: "Ride on the lock screen", detail: "Time, distance and fuel. No route or place is shown.",
                                    systemImage: "lock.iphone")
                        }
                        .tint(Pal.volt)
                        .onChange(of: rideOnLockScreen) { _, on in lockScreen.switched(on: on) }
                    } else {
                        ListRow(title: "Ride on the lock screen", detail: "Live Activities are off for Twistgrip in iOS Settings",
                                systemImage: "lock.iphone") {
                            Button("Open") { openURL(URL(string: UIApplication.openSettingsURLString)!) }.foregroundStyle(Pal.volt)
                        }
                    }
                }

                section("Alerts") {
                    NavigationLink { AlertSettingsView() } label: {
                        ListRow(title: "What raises an alert", detail: "\(speedAlert > 0 ? "Speed alert at \(speedAlert)\u{00A0}km/h" : "Speed alert off") · indicator, fuel, battery and more",
                                systemImage: "bell") {
                            Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                        }
                    }
                    .buttonStyle(.plain)
                }

                section("Rides") {
                    Picker(selection: $joinStopMin) {
                        ForEach(RideLegs.windowSteps, id: \.self) { Text($0 == 0 ? "Off" : "\($0) min").tag($0) }
                    } label: {
                        ListRow(title: "Join stops", detail: joinStopMin > 0 ? "A break up to \(joinStopMin) min stays one ride" : "Every start is a new ride",
                                systemImage: "cup.and.saucer")
                    }
                    .pickerStyle(.navigationLink)
                    .accessibilityIdentifier("join-stops")
                    divider
                    // Only there once a route has been left out, so there is always a way back to it.
                    if !RouteBook.shared.leftOut.isEmpty {
                        Button { openLeftOut = true } label: {
                            ListRow(title: "Routes left out", detail: "\(RouteBook.shared.leftOut.count)", systemImage: RouteText.icon) {
                                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("open-routes-left-out")
                        divider
                    }
                    Toggle(isOn: Binding(get: { backgroundLocation }, set: { on in
                        if on { disclosure = true } else { backgroundLocation = false }
                    })) {
                        ListRow(title: "Route when the app is closed",
                                detail: "Background location while a ride records. Off by default.", systemImage: "location")
                    }
                    .tint(Pal.volt)
                    divider
                    ListRow(title: "Location permission", detail: permissionText, systemImage: "lock") {
                        if location.authorization == .notDetermined {
                            Button("Allow") { location.requestWhenInUse() }.foregroundStyle(Pal.volt)
                        }
                    }
                    divider
                    Picker(selection: $tempOffset) {
                        Text("+\(EngineTemp.offsetA) °C").tag(EngineTemp.offsetA)
                        Text("+\(EngineTemp.offsetB) °C").tag(EngineTemp.offsetB)
                    } label: {
                        ListRow(title: "Temperature offset", detail: "If a cold engine reads 15 °C too warm, pick +40", systemImage: "thermometer.medium")
                    }
                    .pickerStyle(.navigationLink)
                    .onChange(of: tempOffset) { _, v in EngineTemp.offset = v }
                }

                section("Groups") {
                    Button { groups = true } label: {
                        ListRow(title: "Groups", detail: account.exists ? "Ride together, and see how everyone rode" : "Ride together. Off until you join or start one.",
                                systemImage: "person.2") {
                            Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("open-groups")
                }

                section("Privacy") {
                    ListRow(title: "No tracking",
                            detail: "Your solo rides, fill-ups, expenses, alerts and documents stay on this phone. Only a ride you take with a group is sent, to that group.\(rain.on ? " The rain check sends a rough area to a weather service." : "")",
                            systemImage: "hand.raised")
                    divider
                    Link(destination: URL(string: "https://twistgrip.arunprakashg.com/privacy/")!) {
                        ListRow(title: "Privacy policy", systemImage: "doc.text") { Image(systemName: "arrow.up.right").foregroundStyle(Pal.tx3) }
                    }
                    divider
                    Link(destination: URL(string: "https://github.com/ArunPrakashG/twistgrip")!) {
                        ListRow(title: "Source code", detail: "Twistgrip is open source", systemImage: "chevron.left.forwardslash.chevron.right") {
                            Image(systemName: "arrow.up.right").foregroundStyle(Pal.tx3)
                        }
                    }
                    divider
                    Button { confirmWipe = true } label: {
                        ListRow(title: "Delete all rides, costs and alerts", systemImage: "trash")
                    }
                    .foregroundStyle(Pal.red)
                }

                section("About Twistgrip") {
                    if let v = store.newer {
                        Link(destination: AppStore.page) {
                            ListRow(title: "Version \(AppStore.version)", detail: "Version \(v) is in the App Store", systemImage: "arrow.down.circle") {
                                Image(systemName: "arrow.up.right").foregroundStyle(Pal.tx3)
                            }
                        }
                    } else {
                        ListRow(title: "Version \(AppStore.version)", detail: store.latest == nil ? nil : "You have the latest", systemImage: "info.circle")
                    }
                    divider
                    Link(destination: AppStore.ratePage) {
                        ListRow(title: "Rate Twistgrip", detail: "Opens the App Store", systemImage: "star") {
                            Image(systemName: "arrow.up.right").foregroundStyle(Pal.tx3)
                        }
                    }
                    divider
                    Link(destination: feedback) {
                        ListRow(title: "Send feedback", detail: "Goes to the developer, not the store", systemImage: "envelope") {
                            Image(systemName: "arrow.up.right").foregroundStyle(Pal.tx3)
                        }
                    }
                }

                Text("Not made by or affiliated with TVS Motor Company. Place names from GeoNames, CC BY 4.0.")
                    .font(TGFont.caption).foregroundStyle(Pal.tx4)
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbar(.hidden, for: .navigationBar)
        .tint(Pal.tx1)
        .sheet(isPresented: $openBikes) { BikesSheet() }
        .alert("Name this bike", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Cancel", role: .cancel) {}
            Button("Save") { if let b = bike.bikes.active { bike.bikes.rename(b, newName) } }
        }
        .navigationDestination(isPresented: $groups) { GroupsView() }
        .navigationDestination(isPresented: $openReport) { HistoryReportView() }
        .navigationDestination(isPresented: $openLeftOut) { RoutesLeftOutView() }
        .navigationDestination(item: $openDocument) { DocumentView(id: $0) }
        .onChange(of: documents.toOpen, initial: true) { _, id in
            guard let id else { return }
            documents.toOpen = nil
            openDocument = id
        }
        .onChange(of: account.invite, initial: true) { _, code in if code != nil { groups = true } }
        .alert("Route when the app is closed", isPresented: $disclosure) {
            Button("Not now", role: .cancel) {}
            Button("Turn on") {
                backgroundLocation = true
                location.requestAlways()
            }
        } message: {
            Text("Twistgrip reads your location in the background only while a ride records, so a ride that starts with the app closed still gets its route. Your location stays on this phone, unless you ride with a group. iOS will ask you to allow location \"Always\".")
        }
        .confirmationDialog("Forget \(bike.bikes.active?.name ?? "your bike")?", isPresented: $confirmForget, titleVisibility: .visible) {
            Button("Forget bike", role: .destructive) { bike.forgetBike() }
        } message: {
            if let next = bike.bikes.nextAfterForgetting {
                Text("Its rides and documents stay on this phone, out of sight until you pair it again. Twistgrip moves to \(next.name).")
            } else {
                Text("Your rides and documents stay. You can pair again any time.")
            }
        }
        .confirmationDialog("Delete all rides, costs and alerts?", isPresented: $confirmWipe, titleVisibility: .visible) {
            Button("Delete everything", role: .destructive) {
                GroupUploads.willDelete((try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.uploadID != nil }))) ?? [])
                InsightStore.forgetAll()
                RidePlaces.shared.forgetAll()
                RouteBook.shared.forgetAll()
                crash.forgetAll()
                try? context.delete(model: Ride.self)
                try? context.delete(model: FillUp.self)
                try? context.delete(model: Expense.self)
                try? context.delete(model: AlertEvent.self)
                for t in (try? context.fetch(FetchDescriptor<LongTrip>())) ?? [] { context.delete(t) }   // each takes its costs along
                try? context.save()
                recorder.reread()
                fuels.refresh()
                uploads.kick()
            }
        } message: { Text((bike.bikes.all.count > 1 ? "Every bike's go from this phone for good." : "They go from this phone for good.") + (account.exists ? " Rides your groups have go from there too." : "")) }
    }

    private var feedback: URL {
        var c = URLComponents(string: "mailto:support@arunprakashg.com")!
        c.queryItems = [URLQueryItem(name: "subject", value: "Twistgrip \(AppStore.version) for iPhone")]
        return c.url!
    }

    private var linkDetail: String {
        switch bike.link {
        case .noBike: return "Switch the ignition on, then pair"
        case .failed(let trouble): return "\(trouble.title). \(trouble.advice)"
        default: return bike.link.text
        }
    }

    private var permissionText: String {
        switch location.authorization {
        case .authorizedAlways: return "Always: rides get a route even with the app closed"
        case .authorizedWhenInUse: return "While using the app"
        case .denied, .restricted: return "Not allowed: rides record without a route. Change it in iOS Settings."
        default: return "Not asked yet"
        }
    }

    private var divider: some View { Rectangle().fill(Pal.hairline).frame(height: 1) }

    private func section<C: View>(_ title: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) { content() }.card(padding: Space.s16)
        }
    }
}
