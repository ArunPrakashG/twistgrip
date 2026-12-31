import SwiftUI
import UIKit

/// The bike on a screen: where it is turned to and how it is painted. It eases from where it is to where it should be,
/// one shot a frame, and then stops: nothing is drawn while nothing moves.
@MainActor
@Observable
final class BikeStage {
    /// Where the bike is seen from now, for anything placed over it.
    private(set) var camera: BikeCamera
    /// The first shot is on the screen.
    private(set) var ready = false

    var look: BikeLook { didSet { if look != oldValue { kick() } } }
    var glass: Bool { didSet { if glass != oldValue { kick() } } }
    var fuel: Float = 0 { didSet { if fuel != oldValue { kick() } } }
    var lowFuel = false { didSet { if lowFuel != oldValue { kick() } } }

    @ObservationIgnored private var yaw: Float
    @ObservationIgnored private var pitch: Float
    @ObservationIgnored private var spin: Float = 0
    @ObservationIgnored private var held = false
    @ObservationIgnored private var heldAt = CACurrentMediaTime()
    @ObservationIgnored private var glassNow: Float
    @ObservationIgnored private var fuelNow: Float = 0
    @ObservationIgnored private var picked = -1
    @ObservationIgnored private var glow: Float = 0
    @ObservationIgnored fileprivate var calm = false
    @ObservationIgnored private var window: BikeWindow?
    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private var before: CFTimeInterval = 0

    init(look: BikeLook, glass: Bool, targetZ: Float) {
        let c = BikeCamera(targetZ: targetZ)
        (self.look, self.glass, camera, yaw, pitch) = (look, glass, c, c.yaw, c.pitch)
        glassNow = glass ? 1 : 0
    }

    /// Turns to look from here, the short way round.
    func turnTo(yaw: Float, pitch: Float) {
        let round = 2 * Float.pi
        self.yaw = yaw + ((self.yaw - yaw) / round).rounded() * round
        self.pitch = pitch
        spin = 0
        kick()
    }

    /// Lights a part up for a moment and turns to it.
    func point(_ part: BikePart) {
        picked = part.zone
        glow = calm ? 0 : 0.9
        turnTo(yaw: part.view.yaw, pitch: part.view.pitch)
    }

    /// Puts out a part that was lit up, so that its new colour shows at once.
    func unlight() { glow = 0 }

    fileprivate func turn(_ dx: CGFloat, _ dy: CGFloat) {
        held = true
        heldAt = CACurrentMediaTime()
        spin = -Float(dx) * 0.0085
        yaw += spin
        pitch = min(max(pitch + Float(dy) * 0.006, BikeCamera.pitches.lowerBound), BikeCamera.pitches.upperBound)
        kick()
    }

    fileprivate func letGo() {
        held = false
        if calm || CACurrentMediaTime() - heldAt > 0.08 { spin = 0 }   // the finger had stopped
        kick()
    }

    func pick(_ x: Int, _ y: Int, then: @escaping @MainActor (BikePart?) -> Void) { window?.pick(x, y, then: then) }

    // MARK: Drawing

    /// The bike has a place on the screen, or no longer does.
    fileprivate func place(on layer: CAMetalLayer?) {
        window = layer.map { BikeWindow($0) { [weak self] in Task { @MainActor in self?.ready = true } } }
        if layer == nil { rest() } else { kick() }
    }

    fileprivate func resize(_ size: CGSize) {
        window?.resize(Int(size.width), Int(size.height))
        kick()
    }

    /// Starts the frames, unless they run already or there is nobody to see them.
    fileprivate func kick() {
        guard window != nil, link == nil, UIApplication.shared.applicationState != .background else { return }
        before = 0
        let l = CADisplayLink(target: Ticker(self), selector: #selector(Ticker.tick))
        l.add(to: .main, forMode: .common)
        link = l
    }

    fileprivate func rest() {
        link?.invalidate()
        link = nil
    }

    fileprivate func frame(_ l: CADisplayLink) {
        let frames = before == 0 ? 1 : Float(min(max((l.targetTimestamp - before) * 60, 0.1), 4))
        before = l.targetTimestamp
        let more = step(frames)
        window?.show(BikeShot(look: look, camera: camera, glass: glassNow, fuel: fuelNow, lowFuel: lowFuel, picked: picked, glow: glow))
        if !more { rest() }
    }

    /// One step of the easing, `frames` sixtieths of a second long. Returns whether there is more to do.
    private func step(_ frames: Float) -> Bool {
        var more = false
        if !held, abs(spin) > 0.0005 {
            yaw += spin * frames
            spin *= pow(0.93, frames)
            more = true
        }
        func ease(_ from: Float, _ to: Float, _ stay: Float = 0.78) -> Float {
            guard !calm, abs(to - from) >= 0.0015 else { return to }
            more = true
            return from + (to - from) * (1 - pow(stay, frames))
        }
        var c = camera
        (c.yaw, c.pitch) = (ease(c.yaw, yaw), ease(c.pitch, pitch))
        if c != camera { camera = c }
        glassNow = ease(glassNow, glass ? 1 : 0)
        fuelNow = ease(fuelNow, fuel, 0.9)
        if glow > 0 {
            glow = max(0, glow - 0.035 * frames)
            more = true
        }
        return more
    }

    /// A display link keeps hold of its target, so the target isn't the stage itself.
    private final class Ticker: NSObject {
        private weak var stage: BikeStage?
        init(_ stage: BikeStage) { self.stage = stage }
        @MainActor @objc func tick(_ l: CADisplayLink) { if let stage { stage.frame(l) } else { l.invalidate() } }
    }
}

/// The view a stage is drawn in, which a finger turns. See-through, so the page's own background shows around the bike.
/// With `free` any drag turns it; without, only one that starts sideways does, so that a page the bike sits on still scrolls.
struct BikeStageView: View {
    @Environment(\.accessibilityReduceMotion) private var calm
    let stage: BikeStage
    let free: Bool
    /// A tap, at a pixel of the picture.
    let tap: (Int, Int) -> Void

    var body: some View {
        Metal(stage: stage, free: free, calm: calm, tap: tap).opacity(stage.ready ? 1 : 0)
    }

    private struct Metal: UIViewRepresentable {
        let stage: BikeStage, free: Bool, calm: Bool, tap: (Int, Int) -> Void

        func makeUIView(context: Context) -> BikeMetalView { BikeMetalView(stage, free: free) }
        func updateUIView(_ v: BikeMetalView, context: Context) {
            stage.calm = calm
            v.tapped = tap
        }
        static func dismantleUIView(_ v: BikeMetalView, coordinator: ()) { v.close() }
    }
}

final class BikeMetalView: UIView, UIGestureRecognizerDelegate {
    override static var layerClass: AnyClass { CAMetalLayer.self }
    private let stage: BikeStage, free: Bool
    private var size = CGSize.zero
    var tapped: (Int, Int) -> Void = { _, _ in }

    init(_ stage: BikeStage, free: Bool) {
        (self.stage, self.free) = (stage, free)
        super.init(frame: .zero)
        isOpaque = false
        backgroundColor = .clear
        let l = layer as! CAMetalLayer
        l.isOpaque = false
        l.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
        stage.place(on: l)
        let pan = UIPanGestureRecognizer(target: self, action: #selector(panned))
        pan.maximumNumberOfTouches = 1
        pan.delegate = self
        addGestureRecognizer(pan)
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tap)))
        // Nothing may be drawn in the background, and what was asked for there is drawn on the way back.
        NotificationCenter.default.addObserver(self, selector: #selector(away), name: UIApplication.didEnterBackgroundNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(back), name: UIApplication.willEnterForegroundNotification, object: nil)
    }

    required init?(coder: NSCoder) { nil }

    func close() { stage.place(on: nil) }

    @objc private func away() { stage.rest() }
    @objc private func back() { DispatchQueue.main.async { [stage] in stage.kick() } }

    override func layoutSubviews() {
        super.layoutSubviews()
        // Three pixels to a point is more than the eye can use on a moving bike, but this one is mostly still.
        let k = window?.screen.scale ?? traitCollection.displayScale
        let s = CGSize(width: (bounds.width * k).rounded(), height: (bounds.height * k).rounded())
        guard s != size, s.width > 0, s.height > 0 else { return }
        size = s
        stage.resize(s)
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { stage.rest() } else { stage.kick() }
    }

    @objc private func panned(_ g: UIPanGestureRecognizer) {
        switch g.state {
        case .changed:
            let d = g.translation(in: self)
            g.setTranslation(.zero, in: self)
            stage.turn(d.x, d.y)
        case .ended, .cancelled, .failed: stage.letGo()
        default: break
        }
    }

    @objc private func tap(_ g: UITapGestureRecognizer) {
        guard bounds.width > 0 else { return }
        let p = g.location(in: self), k = size.width / bounds.width
        tapped(Int(p.x * k), Int(p.y * k))
    }

    override func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard !free, g.view === self, let pan = g as? UIPanGestureRecognizer else { return true }   // the page's own scroll asks here too
        let v = pan.velocity(in: self)
        return abs(v.x) > abs(v.y)
    }
}
