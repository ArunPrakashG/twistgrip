import SwiftUI
import TwistgripProtocol

/// The bike in 3D, painted as the rider chose, across the whole width. A sideways drag turns it; a tap opens Fuel. The
/// fuel stands in a glass tank, or, where the rider wants their paint there, only in the label above it. With no reading
/// the tank is always painted: an empty glass one would say the bike is out of fuel.
struct Garage3D: View {
    /// Percent, nil with no reading.
    let fuel: Int?
    let stage: BikeStage
    let openFuel: () -> Void
    let openLook: () -> Void
    @AppStorage(BikeLooks.key) private var saved = ""

    static let height: CGFloat = 268
    static let low = 15

    static func stage() -> BikeStage { BikeStage(look: BikeLooks.active, glass: false, targetZ: 0.60) }

    var body: some View {
        BikeStageView(stage: stage, free: false) { _, _ in openFuel() }
            .accessibilityElement()
            .accessibilityLabel(words)
            .accessibilityAddTraits(.isButton)
            .accessibilityHint("Opens Fuel")
            .accessibilityAction { openFuel() }
            .accessibilityIdentifier("garage-bike-3d")
            .overlay { if let fuel { FuelLead(stage: stage, pct: fuel) } }
            .overlay(alignment: .topTrailing) {
                RoundButton(icon: "paintpalette", words: "Your bike's look", id: "garage-look", action: openLook).padding(.trailing, Space.s20)
            }
            .frame(height: Self.height)
            // Out to the screen's edges, past the page's own margins.
            .padding(.horizontal, -Space.s20)
            .onChange(of: saved, initial: true) { _, s in
                stage.look = BikeLooks.read(s)
                show()
            }
            .onChange(of: fuel, initial: true) { show() }
    }

    private func show() {
        stage.glass = stage.look.glass && fuel != nil
        stage.lowFuel = (fuel ?? 100) <= Self.low
        stage.fuel = Float(min(max(fuel ?? 0, 0), 100)) / 100
    }

    private var words: String {
        guard let fuel else { return "Your bike. No fuel reading yet." }
        return "Your bike. Fuel \(fuel) percent\(fuel <= Self.low ? ", low" : "")."
    }
}

/// How much fuel there is, on a line from the tank's cap that goes with it as the bike turns.
private struct FuelLead: View {
    let stage: BikeStage
    let pct: Int
    /// Room above the line for the label, at the text size the rider chose.
    @ScaledMetric(relativeTo: .title2) private var above: CGFloat = 27

    var body: some View {
        let low = pct <= Garage3D.low, tone = low ? Pal.amber : Pal.volt
        GeometryReader { g in
            let cap = stage.camera.project(-0.02, 0, 0.965, in: g.size)
            let turn = CGPoint(x: max(66, cap.x - 52), y: max(above, cap.y - 34)), start = turn.x - 50
            Path { p in
                p.move(to: cap)
                p.addLine(to: turn)
                p.addLine(to: CGPoint(x: start, y: turn.y))
            }
            .stroke(tone.opacity(0.55), lineWidth: 1)
            Text("\(pct)%\(low ? " · low" : "")").font(TGFont.numS).monospacedDigit().foregroundStyle(tone)
                .lineLimit(1).fixedSize()
                .frame(height: max(0, turn.y - 3), alignment: .bottomLeading)
                .offset(x: start)
        }
        .opacity(stage.ready ? 1 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
