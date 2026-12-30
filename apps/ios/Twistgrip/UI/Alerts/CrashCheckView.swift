import SwiftUI
import TwistgripRides
import UIKit

/// The crash check's switch, and what it can and can't do.
struct CrashCheckView: View {
    @Environment(CrashChecks.self) private var crash
    @Environment(AlertCenter.self) private var center

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Crash check", subtitle: "Not yet confirmed on a bike. It may not work, or get it wrong.")
                VStack(alignment: .leading, spacing: Space.s8) {
                    Toggle(isOn: Binding(get: { crash.on }, set: { on in
                        crash.set(on)
                        if on { center.askOnce() }
                    })) {
                        ListRow(title: "Crash check", detail: "Asks if you came off after a hard knock and a sudden stop. Logs your answer with the ride.",
                                systemImage: AlertRule.icon(AlertKind.crash.rawValue))
                    }
                    .tint(Pal.volt).accessibilityIdentifier("crash-on")
                    if crash.on, !center.canNotify {
                        RowDivider()
                        ListRow(title: "Notifications", detail: "It can only ask while Twistgrip is open", systemImage: "bell.slash") {
                            Button(center.notifications == .denied ? "Settings" : "Allow") {
                                if center.notifications != .denied { center.requestNotifications() }
                                else if let u = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(u) }
                            }
                            .foregroundStyle(Pal.volt).frame(minHeight: 44)
                        }
                        .accessibilityIdentifier("crash-permission")
                    }
                }
                .card(padding: Space.s16)
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text("What it can and can't do").font(TGFont.button).foregroundStyle(Pal.tx1)
                    Text("It asks you, and keeps a record. It doesn't call or message anyone.")
                    Text("It hasn't been tried in a real crash. It can miss one, and it can ask after a pothole or a dropped phone.")
                }
                .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .card(padding: Space.s16)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("crash-limits")
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task { await center.refreshNotifications() }
        // Back from iOS Settings.
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in Task { await center.refreshNotifications() } }
    }
}
