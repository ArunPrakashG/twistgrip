import SwiftData
import SwiftUI

enum Tab: Hashable { case garage, logbook, fuel, settings }

struct RootView: View {
    @AppStorage(Prefs.firstRunDone) private var firstRunDone = false
    @State private var tab: Tab = .garage
    @State private var cockpit = false
    @State private var typing = false
    @State private var barHeight: CGFloat = 0
    /// The ride a tap on the lock screen asked for, by its start.
    @State private var rideToOpen: Date?
    /// Changed to start the Logbook over, because a page with another on top of it isn't told that a file has arrived.
    @State private var logbook = 0
    @Environment(GroupAccount.self) private var account
    @Environment(GroupRide.self) private var group
    @Environment(GroupUploads.self) private var uploads
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @Environment(RecordMoments.self) private var records
    @Environment(AppStore.self) private var store
    @Environment(AlertCenter.self) private var alerts
    @Environment(DocumentStore.self) private var documents
    @Environment(PlannedRide.self) private var planned
    @Environment(CrashChecks.self) private var crash
    @Environment(\.scenePhase) private var phase
    /// The record a ride just set, while its screen is open.
    @State private var newRecord: RecordMoment?

    var body: some View {
        ZStack {
            Pal.bg0.ignoresSafeArea()
            if !firstRunDone {
                FirstRunView { firstRunDone = true }
            } else {
                content
                    .environment(\.tabBarHeight, barHeight)
                    .overlay(alignment: .bottom) {
                        // Out of the way while typing: it would sit on top of the keyboard, over whatever is being filled in.
                        if !typing {
                            TabBar(tab: $tab, cockpit: $cockpit)
                                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { barHeight = $0 }
                        }
                    }
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
        // Never over the cockpit: a record waits until it's closed.
        .fullScreenCover(isPresented: $cockpit, onDismiss: showRecord) { CockpitView() }
        .sheet(item: $newRecord) { m in
            NewRecordView(moment: m) {
                newRecord = nil
                tab = .logbook
                rideToOpen = m.ride.start
            }
        }
        .onChange(of: records.pending?.id) { showRecord() }
        // The Garage opens the page itself, and clears it.
        .onChange(of: alerts.openHealth, initial: true) { _, open in
            guard open, firstRunDone else { return }
            cockpit = false
            newRecord = nil
            tab = .garage
        }
        // Settings opens the document itself, and clears it.
        .onChange(of: documents.toOpen, initial: true) { _, id in
            guard id != nil, firstRunDone else { return }
            cockpit = false
            newRecord = nil
            tab = .settings
        }
        .onChange(of: phase, initial: true) { _, p in
            if p != .inactive { documents.schedule() }
            guard p == .active else { return }
            group.resume()
            uploads.kick()
            Task { await store.check() }
        }
        // Never over the cockpit, a record, or anything being filled in.
        .ratingAfterRide(calm: firstRunDone && phase == .active && !cockpit && newRecord == nil && !typing && [.garage, .logbook].contains(tab))
        .onOpenURL { url in
            if let code = inviteCode(from: url) {       // kept until the first run is done
                account.invite = code
                cockpit = false
                tab = .settings
                return
            }
            if url.isFileURL {       // kept too: the Logbook reads it
                planned.incoming = url
                cockpit = false
                newRecord = nil
                tab = .logbook
                logbook += 1
                return
            }
            guard firstRunDone, let link = RideLink(url) else { return }
            switch link {
            case .cockpit: cockpit = true
            case .ride(let start):
                cockpit = false
                tab = .logbook
                rideToOpen = start
            }
        }
        .onAppear {
            crash.present()
            if LaunchArgs.has("-openCockpit") { cockpit = true }
            // With `-uiPreview -previewAsReal`: the record the latest ride set, if it set one.
            if LaunchArgs.has("-openNewRecord"), let last = try? context.fetch(FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])).first(where: { $0 !== recorder.current }) {
                records.look(at: last)
            }
            if let t = LaunchArgs.value("-tab") {
                tab = ["logbook": .logbook, "fuel": .fuel, "settings": .settings][t] ?? .garage
            }
        }
    }

    private func showRecord() {
        guard !cockpit, let m = records.pending else { return }
        records.pending = nil
        newRecord = m
    }

    @ViewBuilder private var content: some View {
        switch tab {
        case .garage: NavigationStack { GarageView { tab = .fuel } }
        case .logbook: NavigationStack { LogbookView(rideToOpen: $rideToOpen) }.id(logbook)
        case .fuel: NavigationStack { FuelView() }
        case .settings: NavigationStack { SettingsView() }
        }
    }
}

/// The floating bar: four tabs and the cockpit button in the middle.
struct TabBar: View {
    @Binding var tab: Tab
    @Binding var cockpit: Bool
    @Environment(BikeModel.self) private var bike

    var body: some View {
        HStack(spacing: 0) {
            item(.garage, "Garage", "house")
            item(.logbook, "Logbook", "book.closed")
            Button { cockpit = true } label: {
                ZStack {
                    Circle().fill(Pal.volt).frame(width: 56, height: 56)
                    Image(systemName: "gauge.with.needle").font(.system(size: 22, weight: .semibold)).foregroundStyle(Pal.inkOnFill)
                    if bike.isLive() {
                        Circle().fill(Pal.red).frame(width: 10, height: 10).offset(x: 18, y: -18)
                    }
                }
            }
            .accessibilityLabel("Open cockpit")
            .frame(maxWidth: .infinity)
            item(.fuel, "Fuel", "fuelpump")
            item(.settings, "Settings", "slider.horizontal.3")
        }
        .padding(.horizontal, Space.s8)
        .padding(.vertical, Space.s8)
        .background(.ultraThinMaterial, in: Capsule())
        .background(Pal.bg2.opacity(0.85), in: Capsule())
        .overlay(Capsule().stroke(Pal.hairline))
        .padding(.horizontal, Space.s16)
        .padding(.bottom, Space.s4)
    }

    private func item(_ t: Tab, _ title: String, _ icon: String) -> some View {
        Button { tab = t } label: {
            VStack(spacing: 3) {
                Image(systemName: icon).font(.system(size: 18, weight: .medium)).frame(height: 22)
                Text(title).font(TGFont.archivo(11, weight: 600).fixed)
            }
            .foregroundStyle(tab == t ? Pal.volt : Pal.tx3)
            .frame(maxWidth: .infinity, minHeight: 48)
        }
        .accessibilityAddTraits(tab == t ? .isSelected : [])
        // The bar stays small, as Apple's own does: with large text, holding a tab shows it large.
        .accessibilityShowsLargeContentViewer { Label(title, systemImage: icon) }
    }
}

private struct TabBarHeightKey: EnvironmentKey { static let defaultValue: CGFloat = 0 }

extension EnvironmentValues {
    /// How much of a page's end the floating tab bar covers.
    var tabBarHeight: CGFloat {
        get { self[TabBarHeightKey.self] }
        set { self[TabBarHeightKey.self] = newValue }
    }
}

private struct PageEnd: ViewModifier {
    @Environment(\.tabBarHeight) private var bar
    func body(content: Content) -> some View { content.padding(.bottom, bar + Space.s24) }
}

extension View {
    /// Room at the end of a scrolling page, so its last row clears the tab bar.
    /// A safe area inset set outside a NavigationStack doesn't reach the pages inside it.
    func pageEnd() -> some View { modifier(PageEnd()) }
}
