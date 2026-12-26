import SwiftUI

enum Tab: Hashable { case garage, logbook, fuel, settings }

struct RootView: View {
    @AppStorage(Prefs.firstRunDone) private var firstRunDone = false
    @State private var tab: Tab = .garage
    @State private var cockpit = false
    @State private var typing = false
    /// The ride a tap on the lock screen asked for, by its start.
    @State private var rideToOpen: Date?
    @Environment(GroupAccount.self) private var account
    @Environment(GroupRide.self) private var group
    @Environment(GroupUploads.self) private var uploads
    @Environment(\.scenePhase) private var phase

    var body: some View {
        ZStack {
            Pal.bg0.ignoresSafeArea()
            if !firstRunDone {
                FirstRunView { firstRunDone = true }
            } else {
                content
                    // Out of the way while typing: it would sit on top of the keyboard, over whatever is being filled in.
                    .safeAreaInset(edge: .bottom, spacing: 0) { if !typing { TabBar(tab: $tab, cockpit: $cockpit) } }
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
        .fullScreenCover(isPresented: $cockpit) { CockpitView() }
        .onChange(of: phase, initial: true) { _, p in
            guard p == .active else { return }
            group.resume()
            uploads.kick()
        }
        .onOpenURL { url in
            if let code = inviteCode(from: url) {       // kept until the first run is done
                account.invite = code
                cockpit = false
                tab = .settings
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
            if LaunchArgs.has("-openCockpit") { cockpit = true }
            if let t = LaunchArgs.value("-tab") {
                tab = ["logbook": .logbook, "fuel": .fuel, "settings": .settings][t] ?? .garage
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch tab {
        case .garage: NavigationStack { GarageView() }
        case .logbook: NavigationStack { LogbookView(rideToOpen: $rideToOpen) }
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
                Text(title).font(TGFont.archivo(11, weight: 600))
            }
            .foregroundStyle(tab == t ? Pal.volt : Pal.tx3)
            .frame(maxWidth: .infinity, minHeight: 48)
        }
        .accessibilityAddTraits(tab == t ? .isSelected : [])
    }
}
