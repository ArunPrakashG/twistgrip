import SwiftUI
import TwistgripRides
import UIKit

/// What raises an alert, each with its own switch. The cluster's over-speed and sensor warnings are always logged.
struct AlertSettingsView: View {
    @Environment(AlertCenter.self) private var center
    @AppStorage(AlertPrefs.indicatorS) private var indicatorS = 25
    @AppStorage(AlertPrefs.lowFuelPct) private var lowFuelPct = 10

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Alert settings", subtitle: "What Twistgrip watches for, and what the cluster sends.")
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text("Notifications").labelStyle()
                    ListRow(title: "Notifications", detail: notificationText, systemImage: "bell") {
                        switch center.notifications {
                        case .notDetermined:
                            Button("Allow") { center.requestNotifications() }.foregroundStyle(Pal.volt)
                        case .denied:
                            Button("Settings") {
                                if let u = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(u) }
                            }
                            .foregroundStyle(Pal.volt)
                        default: EmptyView()
                        }
                    }
                    .card(padding: Space.s16)
                }
                group("Twistgrip watches", AlertRule.all.filter { !$0.cluster })
                group("From the cluster", AlertRule.all.filter(\.cluster))
            }
            .padding(.horizontal, Space.s20)
            .padding(.bottom, Space.s24)
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task { await center.refreshNotifications() }
    }

    private var notificationText: String {
        switch center.notifications {
        case .authorized, .provisional, .ephemeral: return "On, for your bike. The demo bike never notifies."
        case .denied: return "Off. Alerts are still logged here."
        default: return "Asked the first time your bike connects"
        }
    }

    private func group(_ title: String, _ rules: [AlertRule]) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) {
                ForEach(Array(rules.enumerated()), id: \.element.id) { i, r in
                    if i > 0 { Rectangle().fill(Pal.hairline).frame(height: 1) }
                    RuleRow(rule: r)
                    if r.kind == .indicator { steps("After", AlertSettings.indicatorSteps, "s", $indicatorS) }
                    if r.kind == .fuelLow { steps("At or below", AlertSettings.lowFuelSteps, "%", $lowFuelPct) }
                }
            }
            .card(padding: Space.s16)
        }
    }

    private func steps(_ label: String, _ values: [Int], _ unit: String, _ value: Binding<Int>) -> some View {
        HStack(spacing: Space.s8) {
            Text(label).font(TGFont.caption).foregroundStyle(Pal.tx3)
            Spacer(minLength: 0)
            Picker(label, selection: value) {
                ForEach(values, id: \.self) { Text("\($0) \(unit)").tag($0) }
            }
            .pickerStyle(.segmented)
            .frame(maxWidth: 220)
        }
        .padding(.leading, 36)
        .padding(.bottom, Space.s4)
    }
}

private struct RuleRow: View {
    let rule: AlertRule

    var body: some View {
        if let key = rule.key {
            RuleToggle(rule: rule, on: AppStorage(wrappedValue: true, key))
        } else {
            ListRow(title: rule.name, detail: rule.desc, systemImage: AlertRule.icon(rule.id)) {
                Text("Always").font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
        }
    }
}

private struct RuleToggle: View {
    let rule: AlertRule
    @AppStorage var on: Bool

    init(rule: AlertRule, on: AppStorage<Bool>) {
        self.rule = rule
        _on = on
    }

    var body: some View {
        Toggle(isOn: $on) { ListRow(title: rule.name, detail: rule.desc, systemImage: AlertRule.icon(rule.id)) }
            .tint(Pal.volt)
    }
}
