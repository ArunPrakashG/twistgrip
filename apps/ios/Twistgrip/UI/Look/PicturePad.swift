import SwiftUI
import UIKit

/// The parts a picture goes on, laid flat: their outlines by material, 0 to 1 each way.
private enum Flat {
    static let sides: (tank: [String: CGPath], tail: [String: CGPath]) = {
        guard let s = try? BikeShape() else { return ([:], [:]) }
        return (s.flatSide("tank", ["body_tank", "body_tank_red"], in: BikeDecals.tankSide), s.flatSide("body", ["cowl"], in: BikeDecals.tailSide))
    }()
}

/// The side of the tank or the tail laid flat, with the picture on it. One finger moves the picture, two size and turn
/// it. What falls outside the part shows faintly.
struct PicturePad: View {
    let look: BikeLook
    let picture: BikePicture
    let done: () -> Void
    let change: (BikePicture) -> Void
    @State private var image: CGImage?
    @State private var sides: [String: CGPath] = [:]

    var body: some View {
        let tail = picture.spot == .tail, side = tail ? BikeDecals.tailSide : BikeDecals.tankSide
        Canvas { g, size in g.withCGContext { draw($0, size) } }
            .aspectRatio(CGFloat(side.width / side.height), contentMode: .fit)
            .background(Pal.bg1)
            .overlay { PadTouch(picture: picture, done: done, change: change) }
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .accessibilityElement()
            .accessibilityLabel("Where the picture sits. Drag to move it, two fingers to size and turn it.")
            .accessibilityAction(named: "Move left") { nudge(-0.05, 0) }
            .accessibilityAction(named: "Move right") { nudge(0.05, 0) }
            .accessibilityAction(named: "Move up") { nudge(0, -0.05) }
            .accessibilityAction(named: "Move down") { nudge(0, 0.05) }
            .accessibilityIdentifier("look-pad")
            .task(id: picture.file) {
                let file = picture.file
                image = await Task.detached { BikePictures.open(file) }.value
            }
            .task(id: tail) { sides = await Task.detached { tail ? Flat.sides.tail : Flat.sides.tank }.value }
    }

    private func nudge(_ x: Float, _ y: Float) {
        var p = picture
        (p.x, p.y) = (min(max(p.x + x, 0), 1), min(max(p.y + y, 0), 1))
        change(p)
        done()
    }

    private func draw(_ c: CGContext, _ size: CGSize) {
        guard !sides.isEmpty else { return }
        if let image { BikeDecals.place(c, picture, image, size, left: false, alpha: 0.28) }
        c.saveGState()
        c.beginTransparencyLayer(auxiliaryInfo: nil)
        var scale = CGAffineTransform(scaleX: size.width, y: size.height)
        for (material, path) in sides {
            let rgb: UInt32 = switch material {
            case "body_tank": look.of(.tankFront)
            case "body_tank_red": look.of(.tank)
            default: 0x3A3D44   // the tail, a little lighter than it is so its edge shows
            }
            guard let p = path.copy(using: &scale) else { continue }
            c.addPath(p)
            c.setFillColor(BikeDecals.color(rgb))
            c.fillPath()
        }
        if let image {
            c.setBlendMode(.sourceAtop)
            BikeDecals.place(c, picture, image, size, left: false)
        }
        c.endTransparencyLayer()
        c.restoreGState()
    }
}

/// Moving, sizing and turning in one touch, which the page under it waits for.
private struct PadTouch: UIViewRepresentable {
    let picture: BikePicture
    let done: () -> Void
    let change: (BikePicture) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> UIView {
        let v = UIView(), c = context.coordinator
        for g in [UIPanGestureRecognizer(target: c, action: #selector(Coordinator.pan)), UIPinchGestureRecognizer(target: c, action: #selector(Coordinator.pinch)),
                  UIRotationGestureRecognizer(target: c, action: #selector(Coordinator.rotate))] {
            g.delegate = c
            v.addGestureRecognizer(g)
        }
        return v
    }

    func updateUIView(_ v: UIView, context: Context) { context.coordinator.now = self }

    @MainActor final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var now: PadTouch? { didSet { if live == 0 { p = now?.picture } } }
        /// The picture as this touch has left it: the page may be a frame behind.
        private var p: BikePicture?
        private var live = 0

        private func moved(_ g: UIGestureRecognizer, _ to: (inout BikePicture) -> Void) {
            switch g.state {
            case .began: live += 1
            case .changed:
                guard var q = p else { return }
                to(&q)
                if q != p {
                    p = q
                    now?.change(q)
                }
            case .ended, .cancelled:
                live = max(0, live - 1)
                if live == 0 { now?.done() }
            default: break
            }
        }

        @objc func pan(_ g: UIPanGestureRecognizer) {
            guard let v = g.view, v.bounds.width > 0 else { return }
            moved(g) {
                let d = g.translation(in: v)
                g.setTranslation(.zero, in: v)
                $0.x = min(max($0.x + Float(d.x / v.bounds.width), 0), 1)
                $0.y = min(max($0.y + Float(d.y / v.bounds.height), 0), 1)
            }
        }

        @objc func pinch(_ g: UIPinchGestureRecognizer) {
            moved(g) {
                $0.size = min(max($0.size * Float(g.scale), $0.sizes.lowerBound), $0.sizes.upperBound)
                g.scale = 1
            }
        }

        @objc func rotate(_ g: UIRotationGestureRecognizer) {
            moved(g) {
                let t = $0.turn + Float(g.rotation) * 180 / .pi
                $0.turn = (t + 540).truncatingRemainder(dividingBy: 360) - 180
                g.rotation = 0
            }
        }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { g.view === other.view }
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { other.view is UIScrollView }
    }
}
