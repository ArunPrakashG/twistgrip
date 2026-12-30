import SwiftUI
import TwistgripRides
import UIKit

/// What raises an alert, each with its own switch. The cluster's over-speed and sensor warnings are always logged.
struct AlertSettingsView: View {
    @Environment(AlertCenter.self) private var center
    @Environment(BikeModel.self) private var bike
    @AppStorage(AlertPrefs.fuel) private var fuelOn = true
    @AppStorage(AlertPrefs.lowFuelBars) private var lowFuelBars = AlertSettings().lowFuelBars
    @AppStorage(VoicePrefs.on) private var voiceOn = false
    @AppStorage(VoicePrefs.headsetOnly) private var headsetOnly = true
    @Environment(RainCheck.self) private var rain
    @State private var openRain = LaunchArgs.has("-openRainCheck")
    @Environment(CrashChecks.self) private var crash
    @State private var openCrash = LaunchArgs.has("-openCrashCheck")
    @State private var openLowFuel = LaunchArgs.has("-openLowFuel")
    @State private var openSpoken = LaunchArgs.has("-openSpokenAlerts")
    @AppStorage(AlertPrefs.indicatorS) private var indicatorS = 25
    @AppStorage(AlertPrefs.breakMin) private var breakMin = AlertSettings().breakMin
    @AppStorage(AlertPrefs.lowFuelPct) private var lowFuelPct = 10
    @AppStorage(AlertPrefs.tyreLowPsi) private var tyreLowPsi = AlertSettings().tyreLowPsi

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
                Button { openSpoken = true } label: {
                    ListRow(title: "Spoken alerts", detail: !voiceOn ? "Off" : headsetOnly ? "On, with a headset" : "On", systemImage: "headphones") {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                    .card(padding: Space.s16)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("open-spoken-alerts")
                Button { openRain = true } label: {
                    ListRow(title: "Rain check", detail: rain.on ? "On, when you switch the bike on" : "Off", systemImage: "cloud.rain") {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                    .card(padding: Space.s16)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("open-rain-check")
                Button { openCrash = true } label: {
                    ListRow(title: "Crash check", detail: !crash.on ? "Off" : center.canNotify ? "On" : "Needs notifications",
                            systemImage: AlertRule.icon(AlertKind.crash.rawValue)) {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                    .card(padding: Space.s16)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("open-crash-check")
                group("Twistgrip watches", AlertRule.all.filter { !$0.cluster })
                group("From the cluster", AlertRule.all.filter(\.cluster))
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $openLowFuel) { LowFuelView() }
        .navigationDestination(isPresented: $openRain) { RainCheckView() }
        .navigationDestination(isPresented: $openCrash) { CrashCheckView() }
        .navigationDestination(isPresented: $openSpoken) { SpokenAlertsView() }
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
                if rules.first?.cluster == false {
                    SpeedAlertRow()
                    Rectangle().fill(Pal.hairline).frame(height: 1)
                }
                ForEach(Array(rules.enumerated()), id: \.element.id) { i, r in
                    if i > 0 { Rectangle().fill(Pal.hairline).frame(height: 1) }
                    if r.kind == .fuelLow, bike.profile.sendsBars { lowBars(r) } else { RuleRow(rule: r) }
                    if r.kind == .breakReminder { steps("After", AlertSettings.breakMinSteps, "min", $breakMin) }
                    if r.kind == .indicator { steps("After", AlertSettings.indicatorSteps, "s", $indicatorS) }
                    if r.kind == .fuelLow, !bike.profile.sendsBars { steps("At or below", AlertSettings.lowFuelSteps, "%", $lowFuelPct) }
                    if r.kind == .tyreLow { steps("Below, psi", AlertSettings.tyreLowSteps, "", $tyreLowPsi) }
                }
            }
            .card(padding: Space.s16)
        }
    }

    /// A scooter's level is a number of bars, picked on a page of its own.
    private func lowBars(_ r: AlertRule) -> some View {
        Button { openLowFuel = true } label: {
            ListRow(title: r.name, detail: !fuelOn ? "Off" : "At \(AlertWatch.bars(lowFuelBars))\(lowFuelBars > 1 ? " or fewer" : "")",
                    systemImage: AlertRule.icon(r.id)) {
                Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("open-low-fuel")
    }

    private func steps(_ label: String, _ values: [Int], _ unit: String, _ value: Binding<Int>) -> some View {
        HStack(spacing: Space.s8) {
            Text(label).font(TGFont.caption).foregroundStyle(Pal.tx3)
            Spacer(minLength: 0)
            Picker(label, selection: value) {
                ForEach(values, id: \.self) { Text(unit.isEmpty ? "\($0)" : "\($0) \(unit)").tag($0) }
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
            RuleToggle(rule: rule, on: AppStorage(wrappedValue: rule.onByDefault, key))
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
