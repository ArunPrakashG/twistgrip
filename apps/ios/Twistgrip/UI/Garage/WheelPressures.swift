import SwiftUI
import TwistgripRides

/// Each tyre's pressure under its wheel in the Garage's drawing. A bike that has never sent one shows nothing.
struct WheelPressures: View {
    @Environment(BikeModel.self) private var bike
    @AppStorage(AlertPrefs.tyreLowPsi) private var alertPsi = AlertSettings().tyreLowPsi
    let now: Date

    var body: some View {
        let rear = bike.tyre(rear: true, at: now), front = bike.tyre(rear: false, at: now)
        if rear != nil || front != nil {
            NavigationLink { HealthView() } label: {
                UnderWheels {
                    label("Rear", rear)
                    label("Front", front)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityHint("Opens Bike health")
        }
    }

    @ViewBuilder private func label(_ name: String, _ t: Tyre?) -> some View {
        if let t {
            let low = t.low(alertPsi)
            VStack(spacing: 2) {
                Text(low ? "\(name) low" : t.live ? name : "\(name) earlier").labelStyle(low ? Pal.amber : nil)
                Reading(value: String(t.psi), unit: "psi", font: TGFont.numM, color: low ? Pal.amber : Pal.tx1)
            }
            .opacity(t.live ? 1 : 0.7)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(name) tyre \(t.psi) psi\(low ? ", low" : "")\(t.live ? "" : ", last read \(Tyre.when(t.at))")")
        } else {
            Color.clear.frame(width: 0, height: 0)
        }
    }
}

/// Two labels, each centred under its wheel in a `BikeArtView` 200 pt high, kept inside the edges and apart.
private struct UnderWheels: Layout {
    /// The wheels' centres in the 360-wide drawing, rear then front.
    private static let wheels: [CGFloat] = [75.5, 286.5]

    private func size(_ v: LayoutSubview, _ width: CGFloat) -> CGSize {
        v.sizeThatFits(ProposedViewSize(width: (width - Space.s8) / 2, height: nil))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = proposal.width ?? BikeArt.size.width
        return CGSize(width: w, height: subviews.map { size($0, w).height }.max() ?? 0)
    }

    func placeSubviews(in r: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let s = min(r.width / BikeArt.size.width, BikeArtView.height / BikeArt.size.height)
        let left = (r.width - BikeArt.size.width * s) / 2
        for (i, v) in subviews.enumerated() where i < 2 {
            let z = size(v, r.width), half = r.width / 2
            let lo = i == 0 ? 0 : half + Space.s4, hi = (i == 0 ? half - Space.s4 : r.width) - z.width
            let x = min(max(left + Self.wheels[i] * s - z.width / 2, lo), max(lo, hi))
            v.place(at: CGPoint(x: r.minX + x, y: r.minY), proposal: ProposedViewSize(z))
        }
    }
}
