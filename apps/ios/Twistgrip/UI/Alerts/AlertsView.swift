import SwiftData
import SwiftUI
import TwistgripRides
import UIKit

/// Every alert that fired, newest first, by day. One that fired during a ride opens that ride.
struct AlertsView: View {
    @Environment(AlertCenter.self) private var center
    @Environment(BikeModel.self) private var bike
    @Environment(CrashChecks.self) private var crash
    @Query(sort: \AlertEvent.at, order: .reverse) private var every: [AlertEvent]
    @State private var openSettings = LaunchArgs.has("-openAlertSettings")

    private var alerts: [AlertEvent] { every.filter { bike.bikes.own($0.bikeKey) } }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Alerts", subtitle: "What Twistgrip and the cluster flagged. Demo alerts are logged, never notified.")
                if center.notifications == .denied { notificationsOff }
                if alerts.isEmpty {
                    Text("No alerts yet. When something needs you, it lands here as well as on your phone.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                        .card(padding: Space.s16)
                }
                ForEach(days, id: \.day) { group in
                    VStack(alignment: .leading, spacing: Space.s8) {
                        Text(dayTitle(group.day)).labelStyle()
                        VStack(spacing: 0) {
                            ForEach(Array(group.alerts.enumerated()), id: \.element.persistentModelID) { i, a in
                                if i > 0 { Rectangle().fill(Pal.hairline).frame(height: 1) }
                                row(a)
                            }
                        }
                        .card(padding: Space.s16)
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink { AlertSettingsView() } label: { Image(systemName: "gearshape") }
                    .accessibilityLabel("Alert settings")
            }
        }
        .task { await center.refreshNotifications() }
        .navigationDestination(isPresented: $openSettings) { AlertSettingsView() }
    }

    private var days: [(day: Date, alerts: [AlertEvent])] {
        let cal = Calendar.current
        var out: [(day: Date, alerts: [AlertEvent])] = []
        for a in alerts {
            let d = cal.startOfDay(for: a.at)
            if out.last?.day == d { out[out.count - 1].alerts.append(a) } else { out.append((d, [a])) }
        }
        return out
    }

    private func dayTitle(_ d: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(d) { return "Today" }
        if cal.isDateInYesterday(d) { return "Yesterday" }
        return d.formatted(.dateTime.weekday(.wide).day().month(.abbreviated))
    }

    @ViewBuilder private func row(_ a: AlertEvent) -> some View {
        if let r = crash.of(a), r.answer == .asked || a.ride == nil {
            Button { crash.show(r.id) } label: { AlertRow(alert: a, opensRide: a.ride != nil, answer: r.answer) }
                .buttonStyle(.plain).accessibilityIdentifier("alert-crash")
        } else if let ride = a.ride {
            NavigationLink { RideDetailView(ride: ride) } label: { AlertRow(alert: a, opensRide: true, answer: crash.of(a)?.answer) }
                .buttonStyle(.plain).accessibilityIdentifier(a.kind == AlertKind.crash.rawValue ? "alert-crash" : "alert")
        } else {
            AlertRow(alert: a, opensRide: false)
        }
    }

    private var notificationsOff: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("Notifications are off").font(TGFont.button).foregroundStyle(Pal.amber)
            Text("Alerts still land here, but your phone won't ping you. Turn notifications on for Twistgrip in iOS Settings.")
                .font(TGFont.caption).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            Button("Open iOS Settings") {
                if let u = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(u) }
            }
            .font(TGFont.button).foregroundStyle(Pal.volt)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
    }
}

struct AlertRow: View {
    let alert: AlertEvent
    var opensRide = false
    /// For a hard knock: what the rider said about it.
    var answer: CrashAnswer?

    /// Amber is for the cluster's own warnings, and for having come off.
    private var tone: Color {
        if let answer { return answer == .cameOff ? Pal.amber : Pal.tx2 }
        return alert.source == "cluster" ? Pal.amber : Pal.volt
    }

    var body: some View {
        HStack(alignment: .top, spacing: Space.s12) {
            Image(systemName: AlertRule.icon(alert.kind))
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(tone)
                .frame(width: 24, height: 22)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: Space.s8) {
                    Text(alert.title).font(TGFont.button).foregroundStyle(Pal.tx1).multilineTextAlignment(.leading)
                    if alert.demo { Chip(text: "Demo", color: Pal.tx3) }
                }
                Text(alert.detail).font(TGFont.caption).foregroundStyle(Pal.tx2)
                    .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                Text("\(alert.at.formatted(date: .omitted, time: .shortened)) · \(alert.source == "cluster" ? "From the cluster" : "Twistgrip")\(opensRide ? " · On a ride" : "")")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
            Spacer(minLength: 0)
            if answer == .asked {
                Text("Answer").labelStyle(Pal.amber).padding(.top, 4)
            } else if opensRide || answer != nil {
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4).padding(.top, 4)
            }
        }
        .padding(.vertical, Space.s12)
        .contentShape(Rectangle())
    }
}
