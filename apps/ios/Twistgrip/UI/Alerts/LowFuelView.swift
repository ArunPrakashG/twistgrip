import SwiftUI
import TwistgripRides

/// When to say the fuel is low, on a scooter: it sends bars, so the choice is a number of them.
struct LowFuelView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @AppStorage(AlertPrefs.fuel) private var on = true
    @AppStorage(AlertPrefs.lowFuelBars) private var level = AlertSettings().lowFuelBars

    /// 0 is off.
    private var at: Int { on ? level : 0 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Low fuel", subtitle: "When to tell you to fill up.")
                VStack(alignment: .leading, spacing: Space.s16) {
                    FuelBars(bars: at, of: max(1, bike.profile.fuelBars), tone: Pal.amber)
                    Text("Warn me at").font(TGFont.button).foregroundStyle(Pal.tx1)
                    let row = large ? AnyLayout(VStackLayout(spacing: Space.s8)) : AnyLayout(HStackLayout(spacing: Space.s8))
                    row { ForEach(AlertSettings.lowFuelBarsSteps + [0], id: \.self, content: choice) }
                }
                .card()
                if at > 0 {
                    VStack(alignment: .leading, spacing: Space.s8) {
                        Text("As a notification").labelStyle()
                        VStack(alignment: .leading, spacing: 2) {
                            Text(AlertWatch.lowBarsTitle(at)).font(TGFont.button).foregroundStyle(Pal.tx1)
                            Text(AlertWatch.lowBarsDetail).font(TGFont.caption).foregroundStyle(Pal.tx2)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .card()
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
    }

    private func choice(_ n: Int) -> some View {
        let picked = n == at
        return Button {
            on = n > 0
            if n > 0 { level = n }
        } label: {
            Text(n == 0 ? "Off" : AlertWatch.bars(n)).font(TGFont.button)
                .foregroundStyle(picked ? Pal.inkOnFill : Pal.tx1)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(picked ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityIdentifier("low-fuel-\(n)")
    }
}
