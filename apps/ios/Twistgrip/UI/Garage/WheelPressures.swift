import SwiftUI
import TwistgripRides

/// Each tyre's pressure under its wheel on the Garage, staying under it as the bike in 3D turns. A bike that has never sent one shows nothing.
struct WheelPressures: View {
    @Environment(BikeModel.self) private var bike
    @AppStorage(AlertPrefs.tyreLowPsi) private var alertPsi = AlertSettings().tyreLowPsi
    let now: Date
    /// The bike in 3D, nil when it is the drawing.
    var stage: BikeStage? = nil

    var body: some View {
        let rear = bike.tyre(rear: true, at: now), front = bike.tyre(rear: false, at: now)
        if rear != nil || front != nil {
            NavigationLink { HealthView() } label: {
                UnderWheels(camera: stage?.camera) {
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

/// Two labels, each centred under its wheel in a `BikeArtView` 200 pt high or in the bike in 3D, kept inside the edges and
/// apart. When the wheels come in line they stand side by side.
private struct UnderWheels: Layout {
    /// Where the bike in 3D is seen from, nil for the drawing.
    let camera: BikeCamera?
    /// The wheels' centres in the 360-wide drawing, rear then front.
    private static let wheels: [CGFloat] = [75.5, 286.5]

    private func size(_ v: LayoutSubview, _ width: CGFloat) -> CGSize {
        v.sizeThatFits(ProposedViewSize(width: (width - Space.s8) / 2, height: nil))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = proposal.width ?? BikeArt.size.width
        return CGSize(width: w, height: subviews.map { size($0, w).height }.max() ?? 0)
    }

    /// The middle of the rear wheel, or of the front one.
    private func wheel(_ i: Int, _ width: CGFloat) -> CGFloat {
        if let camera {
            let all = CGSize(width: width + 2 * Space.s20, height: Garage3D.height)   // the bike reaches past the page's margins
            return camera.project(i == 0 ? -BikeCamera.axleX : BikeCamera.axleX, 0, 0.3, in: all).x - Space.s20
        }
        let s = min(width / BikeArt.size.width, BikeArtView.height / BikeArt.size.height)
        return (width - BikeArt.size.width * s) / 2 + Self.wheels[i] * s
    }

    func placeSubviews(in r: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let at = subviews.indices.prefix(2).map { (view: subviews[$0], size: size(subviews[$0], r.width), x: wheel($0, r.width)) }.sorted { $0.x < $1.x }
        var from: CGFloat = 0
        for (i, a) in at.enumerated() {
            let after = at.dropFirst(i + 1).reduce(0) { $0 + $1.size.width + Space.s8 }
            let x = min(max(a.x - a.size.width / 2, from), max(from, r.width - after - a.size.width))
            a.view.place(at: CGPoint(x: r.minX + x, y: r.minY), proposal: ProposedViewSize(a.size))
            from = x + a.size.width + Space.s8
        }
    }
}
