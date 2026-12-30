import SwiftUI
import TwistgripRides

/// Which alerts are read out, and when. Behind the first row of the alert settings; the board is
/// `design/mockups/2026-12-spoken-alerts`.
struct SpokenAlertsView: View {
    @Environment(AlertCenter.self) private var center
    @Environment(BikeModel.self) private var bike
    @Environment(\.scenePhase) private var phase
    @AppStorage(VoicePrefs.on) private var on = false
    @AppStorage(VoicePrefs.headsetOnly) private var headsetOnly = true
    @AppStorage(AlertPrefs.lowFuelPct) private var lowFuelPct = AlertSettings().lowFuelPct
    @AppStorage(AlertPrefs.lowFuelBars) private var lowFuelBars = AlertSettings().lowFuelBars
    @AppStorage(AlertPrefs.speedLastKmh) private var speedKmh = SpeedAlert.usual
    /// Nil until the phone has answered.
    @State private var hasVoice: Bool?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Spoken alerts", subtitle: "Hear the important ones, so you can keep your eyes on the road.")
                VStack(alignment: .leading, spacing: Space.s8) {
                    Toggle(isOn: $on) { ListRow(title: "Speak alerts") }.tint(Pal.volt).accessibilityIdentifier("voice-on")
                    if on {
                        line
                        Toggle(isOn: $headsetOnly) {
                            ListRow(title: "Only with a headset",
                                    detail: headsetOnly && !center.voice.headset ? "No headset connected, so alerts are quiet now" : "Stays quiet when nothing is connected")
                        }
                        .tint(Pal.volt).accessibilityIdentifier("voice-headset")
                    }
                }
                .card(padding: Space.s16)
                if on { if hasVoice == false { missing } else { what } }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: on) { _, now in if !now { center.voice.stop() } }
        // Again on the way back from the phone's settings, where one can be added.
        .task(id: phase) { if phase == .active { hasVoice = await Voice.voice() != nil } }
    }

    private var line: some View { Rectangle().fill(Pal.hairline).frame(height: 1) }

    private var missing: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("No voice on this phone").labelStyle()
            ListRow(title: "Your phone has no English voice",
                    detail: "Add one in the iPhone's Settings, under Accessibility, in the voices for spoken content. Until then, alerts only chime and show.")
                .card(padding: Space.s16)
        }
        .accessibilityIdentifier("voice-missing")
    }

    @ViewBuilder private var what: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("What it says").labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) {
                ForEach(Array(Says.allCases.enumerated()), id: \.element) { i, s in
                    if i > 0 { line }
                    SaysRow(says: s, words: words(s))
                }
            }
            .card(padding: Space.s16)
        }
        Button("Hear a sample") {
            center.voice.sample(words(Says.allCases.first { VoicePrefs.flag($0.rawValue) } ?? .fuel))
        }
        .buttonStyle(SecondaryButtonStyle())
        .disabled(hasVoice != true)
        .accessibilityIdentifier("voice-sample")
        Text("An alert that is switched off in Alert settings is never spoken, whatever is picked here. The voice works offline, so what it says never leaves your phone.")
            .font(TGFont.caption).foregroundStyle(Pal.tx3).padding(.horizontal, Space.s8)
    }

    /// The words, with the rider's own levels in them.
    private func words(_ s: Says) -> String {
        switch s {
        case .fuel: return bike.profile.sendsBars ? AlertWatch.lowBarsSaid(lowFuelBars) : AlertWatch.lowFuelSaid(lowFuelPct)
        case .speed: return Says.over(speedKmh)
        case .indicator: return "Your indicator is still on."
        case .stand: return "The side stand is down."
        case .faults: return "The engine light is on."
        }
    }
}

private struct SaysRow: View {
    let says: Says
    let words: String
    @AppStorage private var on: Bool

    init(says: Says, words: String) {
        self.says = says
        self.words = words
        _on = AppStorage(wrappedValue: true, says.rawValue)
    }

    var body: some View {
        Toggle(isOn: $on) {
            VStack(alignment: .leading, spacing: 2) {
                Text(says.name).font(TGFont.body).foregroundStyle(Pal.tx1)
                if says == .faults {
                    Text("Engine light, sensors, hot engine, weak battery, low tyre").font(TGFont.caption).foregroundStyle(Pal.tx3)
                }
                Text("“\(words)”").font(TGFont.caption).foregroundStyle(Pal.volt)
            }
            .frame(minHeight: 44)
        }
        .tint(Pal.volt)
        .accessibilityIdentifier(says.rawValue.replacingOccurrences(of: "_", with: "-"))
    }
}
