import SwiftUI
import TwistgripRides

/// The speed alert: on or off, the speed, and what happens past it. Lowering it past 60 turns it off, and switching it on
/// returns to the last speed.
struct SpeedAlertRow: View {
    @AppStorage(AlertPrefs.speedKmh) private var kmh = SpeedAlert.usual
    @AppStorage(AlertPrefs.speedLastKmh) private var last = SpeedAlert.usual
    @AppStorage(AlertPrefs.clusterLimit) private var clusterLimit = 0
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    private var on: Bool { kmh > 0 }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            Toggle(isOn: Binding(get: { on }, set: { set($0 ? last : 0) })) {
                ListRow(title: "Speed alert", detail: "A chime and a flash when you pass a speed you pick", systemImage: "speedometer")
            }
            .tint(Pal.volt).accessibilityIdentifier("speed-alert-toggle")
            VStack(spacing: Space.s12) {
                Text("Alert at").labelStyle()
                HStack {
                    step("minus", "Lower", enabled: on) { set(SpeedAlert.lower(kmh)) }
                    Spacer(minLength: 0)
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        Text(on ? "\(kmh)" : "OFF").font(TGFont.archivo(56, width: 66, weight: 700)).monospacedDigit()
                            .foregroundStyle(on ? Pal.volt : Pal.tx3).accessibilityIdentifier("speed-alert-value")
                        if on { Text("km/h").labelStyle() }
                    }
                    Spacer(minLength: 0)
                    step("plus", "Raise", enabled: kmh < SpeedAlert.range.upperBound) { set(SpeedAlert.raise(kmh)) }
                }
                let row = large ? AnyLayout(FlowLayout(spacing: Space.s8)) : AnyLayout(HStackLayout(spacing: Space.s8))
                row { ForEach(SpeedAlert.presets, id: \.self, content: preset) }
                VStack(alignment: .leading, spacing: Space.s4) {
                    Text(on ? "Chime and flash at \(kmh)\u{00A0}km/h" : "Off").font(TGFont.bodyS).foregroundStyle(on ? Pal.tx1 : Pal.tx3)
                    Text("Past it, the cockpit's edge flashes red three times and the phone or helmet chimes once. It chimes again once you drop \(SpeedAlert.rearmKmh)\u{00A0}km/h below.")
                    Text(SpeedAlert.note(kmh, clusterLimit: clusterLimit > 0 ? clusterLimit : nil)).accessibilityIdentifier("speed-alert-note")
                }
                .font(TGFont.caption).foregroundStyle(Pal.tx2)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.bottom, Space.s8)
        }
    }

    private func set(_ v: Int) {
        kmh = v
        if v > 0 { last = v }
    }

    private func step(_ icon: String, _ label: String, enabled: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 20, weight: .medium)).foregroundStyle(enabled ? Pal.tx1 : Pal.tx4)
                .frame(width: 56, height: 56).background(Pal.bg2, in: Circle())
        }
        .buttonStyle(.plain).disabled(!enabled)
        .accessibilityLabel(label).accessibilityIdentifier("speed-alert-\(label.lowercased())")
    }

    private func preset(_ v: Int) -> some View {
        let picked = v == kmh
        return Button { set(v) } label: {
            Text("\(v)").font(TGFont.button).monospacedDigit().foregroundStyle(picked ? Pal.tx1 : Pal.tx2)
                .padding(.horizontal, large ? Space.s16 : 0)
                .frame(maxWidth: large ? nil : .infinity, minHeight: 48)
                .background(picked ? Pal.bg4 : Pal.bg2, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Alert at \(v) km/h").accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityIdentifier("speed-alert-preset-\(v)")
    }
}
