import SwiftUI
import TwistgripGroups
import TwistgripProtocol
import UIKit

/// The ride the group is on now. Stopped, it lists everyone and sends signals; moving, it says only what fits a glance.
struct LiveRideView: View {
    @Environment(GroupRide.self) private var ride
    @Environment(GroupAccount.self) private var account
    @Environment(BikeModel.self) private var bike
    @Environment(LocationKeeper.self) private var location
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var error: String?
    @State private var selected: UInt8?
    @State private var confirmLeave = false
    @State private var confirmEnd = false

    private var title: String {
        ride.session.map { $0.joinedAt.formatted(.dateTime.weekday(.wide)) + " ride" } ?? "Group ride"
    }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 5)) { ctx in
            GroupPage(title: title, error: error) {
                if ride.ended {
                    GroupNote("This ride has ended. Rides sync to the group once you stop recording.")
                    Button("Done") { ride.finish(); dismiss() }.buttonStyle(PrimaryButtonStyle())
                } else if ride.session == nil {
                    GroupNote("Getting back into the ride…")
                } else {
                    if !ride.connected { GroupNote("No connection. Your ride is still recording and everything catches up when you're back.") }
                    if bike.isLive(at: ctx.date), (bike.telemetry.value(Field.speedKmh) ?? 0) >= 3 { glance(ctx.date) } else { stopped(ctx.date) }
                }
            }
        }
        .navigationTitle("")
        .onAppear { ride.resume() }
        .confirmationDialog("Leave the ride?", isPresented: $confirmLeave, titleVisibility: .visible) {
            Button("Leave", role: .destructive) {
                let s = ride.session?.id
                ride.finish()
                dismiss()
                if let s { Task { try? await account.api.leaveRide(s) } }
            }
        } message: { Text("You can come back while the ride is going. Your ride keeps recording until you stop it.") }
        .confirmationDialog("End the ride?", isPresented: $confirmEnd, titleVisibility: .visible) {
            Button("End ride", role: .destructive) {
                guard let s = ride.session?.id else { return }
                Task { do { try await account.api.endRide(s); ride.finish(); dismiss() } catch { self.error = error.say } }
            }
        } message: { Text("This ends the ride for everyone.") }
    }

    /// Nothing here invites keeping up with someone else's speed.
    private func glance(_ now: Date) -> some View {
        let others = ride.riders.filter { !$0.me }
        let quiet = others.filter { $0.place.status == .noSignal }.count
        return VStack(alignment: .leading, spacing: Space.s8) {
            Text(ridersText(ride.riders.count)).font(TGFont.titleM).foregroundStyle(Pal.tx1)
            if let l = others.first(where: \.lead) { Text("Front: \(l.gapText)").font(TGFont.button).foregroundStyle(l.place.status == .noSignal ? Pal.tx3 : Pal.tx1) }
            if let s = others.first(where: \.sweep) { Text("Sweep: \(s.gapText)").font(TGFont.button).foregroundStyle(s.place.status == .noSignal ? Pal.tx3 : Pal.tx1) }
            if quiet > 0 { Text("\(quiet) with no signal").font(TGFont.bodyS).foregroundStyle(Pal.tx3) }
            ForEach(ride.standing(now), id: \.signal.id) { SignalLine(signal: $0.signal, now: now, name: $0.name) }
        }
    }

    @ViewBuilder private func stopped(_ now: Date) -> some View {
        permission
        GroupSection(title: "Riders") {
            if ride.riders.isEmpty { GroupNote("Waiting for the room…") }
            ForEach(Array(ride.riders.enumerated()), id: \.element.id) { i, r in
                if i > 0 { RowDivider() }
                Button { selected = selected == r.id ? nil : r.id } label: { row(r, now) }.buttonStyle(.plain)
                if selected == r.id {
                    HStack(spacing: Space.s8) {
                        Button(r.lead ? "Not front" : "Make front") { give("lead", r.lead ? nil : r.user) }
                        Button(r.sweep ? "Not sweep" : "Make sweep") { give("sweep", r.sweep ? nil : r.user) }
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
            }
        }
        if ride.takesSignals {
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("Tell the group").labelStyle()
                if let mine = ride.mine { SentCard(mine: mine) { ride.takeBack() } }
                SignalTiles { ride.tell($0) }
                Text("Fuel, Break and Wait clear after five minutes, or when you take them back. “Need help” stays until you take it back or the ride ends. It tells this group only. It doesn't call anyone.")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
        }
        VStack(spacing: Space.s8) {
            Button("Leave the ride") { confirmLeave = true }.buttonStyle(SecondaryButtonStyle())
            Button("End the ride for everyone") { confirmEnd = true }.buttonStyle(SecondaryButtonStyle(color: Pal.red))
        }
    }

    private func row(_ r: LiveRider, _ now: Date) -> some View {
        HStack(spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(([r.name + (r.me ? " (you)" : "")] + [r.lead ? "front" : nil, r.sweep ? "sweep" : nil, r.place.fuelLow ? "fuel low" : nil].compactMap { $0 }).joined(separator: ", "))
                    .font(TGFont.button).foregroundStyle(Pal.tx1).multilineTextAlignment(.leading)
                if !r.me { Text(r.gapText).font(TGFont.archivo(13)).foregroundStyle(Pal.tx3) }
                if let s = ride.signals.others[r.id], s.stands(now) { SignalLine(signal: s, now: now).padding(.top, 2) }
            }
            Spacer(minLength: Space.s8)
            Text(r.statusText).font(TGFont.archivo(13)).monospacedDigit().foregroundStyle(Pal.tx3)
        }
        .frame(minHeight: 48)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("rider-\(r.name)")
    }

    /// The others see this rider through the ride's GPS, so without it they get a name and no position.
    @ViewBuilder private var permission: some View {
        switch location.authorization {
        case .authorizedAlways, .authorizedWhenInUse: EmptyView()
        case .notDetermined:
            ListRow(title: "Your group can't see where you are", detail: "Twistgrip has no access to your location", systemImage: "location.slash") {
                Button("Allow") { location.requestWhenInUse() }.foregroundStyle(Pal.volt)
            }
            .card()
        default:
            ListRow(title: "Your group can't see where you are", detail: "Location is off for Twistgrip in iOS Settings", systemImage: "location.slash") {
                Button("Open") { openURL(URL(string: UIApplication.openSettingsURLString)!) }.foregroundStyle(Pal.volt)
            }
            .card()
        }
    }

    private func give(_ field: String, _ user: String?) {
        guard let s = ride.session?.id else { return }
        selected = nil
        Task { do { try await account.api.setRideRole(s, field, user); error = nil } catch { self.error = error.say } }
    }
}
