import SwiftUI

/// The first screen: what Twistgrip does, then pair a bike or try the demo bike.
struct FirstRunView: View {
    var done: () -> Void
    @Environment(BikeModel.self) private var bike
    @AppStorage(Prefs.riderName) private var riderName = ""
    @State private var step = LaunchArgs.value("-previewLink") == nil ? 0 : 1

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s24) {
            Text("TWISTGRIP").labelStyle(Pal.volt).padding(.top, Space.s24)
            if step == 0 { intro } else { pairStep }
        }
        .padding(.horizontal, Space.s24)
        .padding(.bottom, Space.s24)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Pal.bg0)
    }

    private var intro: some View {
        VStack(alignment: .leading, spacing: Space.s24) {
            VStack(alignment: .leading, spacing: 0) {
                Text("Your bike,").font(TGFont.archivo(44, width: 125, weight: 800)).foregroundStyle(Pal.tx1)
                Text("live.").font(TGFont.archivo(44, width: 125, weight: 800)).foregroundStyle(Pal.volt)
            }
            .minimumScaleFactor(0.6)
            Text("Speed, revs, gear, fuel and battery, straight from your bike's cluster over Bluetooth. Rides log themselves.")
                .font(TGFont.body).foregroundStyle(Pal.tx2)
            BikeArtView(fuelPct: nil, highlight: false).frame(height: 190).padding(.vertical, Space.s8)
            VStack(alignment: .leading, spacing: Space.s12) {
                point("lock.shield", "No account needed. Your rides stay on this phone.")
                point("antenna.radiowaves.left.and.right", "Works with TVS bikes that have a Bluetooth cluster.")
                point("location", "Location only while a ride records.")
            }
            Spacer(minLength: 0)
            VStack(spacing: Space.s12) {
                Button("Pair my bike") { step = 1 }.buttonStyle(PrimaryButtonStyle())
                Button("Explore with a demo bike") {
                    bike.startDemo()
                    done()
                }
                .buttonStyle(SecondaryButtonStyle())
            }
        }
    }

    private var pairStep: some View {
        VStack(alignment: .leading, spacing: Space.s20) {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    Text("Pair your bike").font(TGFont.heading).foregroundStyle(Pal.tx1)
                    Text("Switch the ignition on and keep the phone near the cluster. Twistgrip looks for the cluster's Bluetooth service and saves the first bike it finds.")
                        .font(TGFont.body).foregroundStyle(Pal.tx2)
                    VStack(alignment: .leading, spacing: Space.s8) {
                        Text("Your name on the cluster").labelStyle()
                        TextField("", text: $riderName, prompt: Text("Optional").foregroundStyle(Pal.tx4))
                            .font(TGFont.body).foregroundStyle(Pal.tx1)
                            .textInputAutocapitalization(.characters)
                            .padding(Space.s12)
                            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 12))
                        Text("Shown under WELCOME when the bike switches on. Letters, numbers and spaces, up to 17.")
                            .font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    linkStatus
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollBounceBehavior(.basedOnSize)
            .scrollDismissesKeyboard(.interactively)
            VStack(spacing: Space.s12) {
                Button(bike.link == .connected ? "Done" : troubled ? "Try again" : "Find my bike") {
                    if bike.link == .connected { done() } else { bike.pair() }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(bike.link.busy)
                .opacity(bike.link.busy ? 0.5 : 1)
                Button("Back") { step = 0 }.buttonStyle(SecondaryButtonStyle())
            }
        }
    }

    private var troubled: Bool { if case .failed = bike.link { true } else { false } }

    private var linkStatus: some View {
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

    private func point(_ icon: String, _ text: String) -> some View {
        HStack(spacing: Space.s12) {
            Image(systemName: icon).foregroundStyle(Pal.volt).dynamicTypeSize(...DynamicTypeSize.xLarge).frame(width: 24)
            Text(text).font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
        }
    }
}
