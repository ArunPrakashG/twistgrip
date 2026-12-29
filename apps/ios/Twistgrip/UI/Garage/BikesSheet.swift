import SwiftUI
import TwistgripProtocol

/// The active bike's name under the greeting, which opens the rider's bikes.
struct BikePill: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let bike: Bike
    let live: Bool
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            HStack(spacing: Space.s8) {
                StatusDot(color: live ? Pal.volt : Pal.tx4)
                Text(bike.name).font(TGFont.button).foregroundStyle(Pal.tx1).lineLimit(large ? 2 : 1).multilineTextAlignment(.leading)
                Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Pal.tx3)
            }
            .padding(.horizontal, Space.s16).padding(.vertical, Space.s8).frame(minHeight: 44)
            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(bike.name), \(live ? "connected" : "not connected")")
        .accessibilityHint("Opens your bikes")
        .accessibilityIdentifier("bike-pill")
    }
}

/// Says that the app moved to a bike by itself, for a few seconds.
struct SwitchedStrip: View {
    @Environment(BikeModel.self) private var bike
    /// A switch from longer ago than this, with the app closed, is no news when the Garage opens.
    private static let stale: TimeInterval = 120

    var body: some View {
        if let s = bike.bikes.switched, Date().timeIntervalSince(s.at) < Self.stale {
            VStack(alignment: .leading, spacing: 2) {
                Text("Switched to \(s.name)").font(TGFont.button).foregroundStyle(Pal.tx1)
                Text("It just turned on").font(TGFont.caption).foregroundStyle(Pal.tx2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("switched-strip")
            .task(id: s) {
                AccessibilityNotification.Announcement("Switched to \(s.name)").post()
                try? await Task.sleep(for: .seconds(6))
                if !Task.isCancelled { bike.bikes.saidSwitched() }
            }
        }
    }
}

/// The rider's bikes to switch between, and the way to add one.
struct BikesSheet: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    @State private var adding = LaunchArgs.has("-openAddBike")

    var body: some View {
        let connected = bike.link == .connected
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s8) {
                    ForEach(bike.bikes.shown) { b in
                        let current = b === bike.bikes.active
                        BikeRow(bike: b, current: current, line: current && connected ? "Connected" : "\(b.model.shortName) · \(b.lastOnText)") {
                            bike.switchTo(b)
                            dismiss()
                        }
                        .disabled(connected && !current)
                        .opacity(connected && !current ? 0.4 : 1)
                    }
                    Button { adding = true } label: {
                        HStack(spacing: Space.s16) {
                            Image(systemName: "plus").font(.system(size: 17, weight: .semibold)).frame(width: 24)
                            Text("Add a bike").font(TGFont.button)
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(Pal.volt)
                        .padding(.horizontal, Space.s12).frame(minHeight: 56)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("add-bike")
                    Text(connected ? "You can switch once \(bike.bikes.active?.name ?? "this bike") is off, so a ride never lands on the wrong bike."
                                   : "You don't have to switch by hand. When a bike you've paired turns on, Twistgrip moves to it.")
                        .font(TGFont.caption).foregroundStyle(Pal.tx2)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, Space.s4)
                }
                .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
            }
            .background(Pal.bg1)
            .navigationTitle("Your bikes")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(Pal.bg1, for: .navigationBar)
            .navigationDestination(isPresented: $adding) { AddBikeView { dismiss() } }
        }
        .tint(Pal.tx1)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .preferredColorScheme(.dark)
    }
}

private struct BikeRow: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let bike: Bike
    let current: Bool
    let line: String
    let pick: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Space.card, style: .continuous)
        Button(action: pick) {
            HStack(spacing: Space.s12) {
                if !large { BikeArtView(fuelPct: nil, highlight: false, scooter: bike.model.sendsBars).frame(width: 72, height: 43) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(bike.name).font(TGFont.button).foregroundStyle(Pal.tx1)
                    Text(line).font(TGFont.caption).foregroundStyle(Pal.tx2)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                if current {
                    Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Pal.inkOnFill)
                        .frame(width: 24, height: 24).background(Pal.volt, in: Circle())
                }
            }
            .padding(Space.s12).frame(minHeight: 72)
            .background(Pal.volt.opacity(current ? 0.1 : 0), in: shape)
            .background(Pal.bg2, in: shape)
            .overlay(shape.stroke(current ? Pal.volt : .clear))
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(current ? .isSelected : [])
        .accessibilityIdentifier("switch-bike")
    }
}

/// Another bike: its name, its model, and the search for it.
struct AddBikeView: View {
    let done: () -> Void
    @Environment(BikeModel.self) private var bike
    @State private var name = ""
    @State private var model = Models.default
    @State private var started = false

    var body: some View {
        let connected = bike.link == .connected
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text("Name").labelStyle()
                    TextField("", text: $name, prompt: Text(Bikes.defaultName(model)).foregroundStyle(Pal.tx4))
                        .font(TGFont.body).foregroundStyle(Pal.tx1)
                        .padding(Space.s12)
                        .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 12))
                        .accessibilityLabel("Name")
                }
                Picker(selection: $model) {
                    ForEach(Models.all) { m in Text(m.name).tag(m) }
                } label: {
                    ListRow(title: "Model", detail: model.support.label)
                }
                .pickerStyle(.navigationLink)
                .disabled(bike.link.busy)
                Text(connected
                     ? "\(bike.bikes.active?.name ?? "Your bike") is connected. Switch it off first, then Twistgrip can look for the other one."
                     : "Switch the new bike's ignition on and keep the phone near its cluster. Leave your other bikes off.")
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
                if started, !connected { LinkProgress() }
                Button(troubled ? "Try again" : "Find my bike") {
                    started = true
                    bike.add(name: name, model: model)
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(connected || bike.link.busy)
                .opacity(connected || bike.link.busy ? 0.5 : 1)
                .accessibilityIdentifier("find-bike")
            }
            .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Pal.bg1)
        .navigationTitle("Add a bike")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Pal.bg1, for: .navigationBar)
        .onChange(of: bike.link) { _, l in if started, l == .connected { done() } }
        .onDisappear { bike.stopAdding() }
    }

    private var troubled: Bool { if started, case .failed = bike.link { true } else { false } }
}

/// How far pairing has got, and what to try when it goes wrong.
struct LinkProgress: View {
    @Environment(BikeModel.self) private var bike

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack(spacing: Space.s12) {
                if bike.link.busy {
                    ProgressView().controlSize(.small).tint(Pal.tx2)
                } else {
                    StatusDot(color: bike.link == .connected ? Pal.volt : troubled ? Pal.amber : Pal.tx3)
                        .padding(.horizontal, 4)      // room for its halo inside the scroll view
                }
                Text(bike.link.text).font(TGFont.bodyS).foregroundStyle(troubled ? Pal.tx1 : Pal.tx2)
            }
            if case .failed(let trouble) = bike.link {
                Text(trouble.advice).font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                    .fixedSize(horizontal: false, vertical: true)
                ShareLink(item: LinkLog.report(bike: bike.profile.name)) {
                    Text("Share a connection report").font(TGFont.bodyS).foregroundStyle(Pal.volt)
                        .frame(minHeight: 44).contentShape(Rectangle())
                }
            }
        }
    }

    private var troubled: Bool { if case .failed = bike.link { true } else { false } }
}
