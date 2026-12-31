import SwiftUI
import UIKit

/// A round button with only a picture on it.
struct RoundButton: View {
    let icon: String
    let words: String
    let id: String
    var enabled = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 18, weight: .semibold)).foregroundStyle(enabled ? Pal.tx1 : Pal.tx4)
                .frame(width: 46, height: 46).background(Pal.bg2, in: Circle()).contentShape(Circle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(words)
        .accessibilityIdentifier(id)
        .accessibilityShowsLargeContentViewer { Label(words, systemImage: icon) }
    }
}

/// What a group of controls is for, with its present value at the end.
struct LookCaption: View {
    let text: String
    var value: String? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(text).foregroundStyle(Pal.tx3).accessibilityAddTraits(.isHeader)
            Spacer(minLength: Space.s8)
            if let value { Text(value).foregroundStyle(Pal.tx1).accessibilityIdentifier("look-colour-name") }
        }
        .font(TGFont.archivo(13, weight: 600))
        .padding(.horizontal, 2)
    }
}

/// The sixteen paints, eight to a row, with the name of the one in use.
struct Swatches: View {
    let rgb: UInt32
    let pick: (UInt32) -> Void

    var body: some View {
        VStack(spacing: Space.s8) {
            LookCaption(text: "Colour", value: BikePaint.all.first { $0.rgb == rgb }?.name ?? "Your own")
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 8), spacing: Space.s4) {
                ForEach(BikePaint.all) { p in
                    let on = p.rgb == rgb
                    Button { pick(p.rgb) } label: {
                        Circle().fill(Color(hex: p.rgb)).overlay(Circle().stroke(.white.opacity(0.25))).frame(width: 33, height: 33)
                            .overlay { if on { Circle().stroke(Pal.tx1, lineWidth: 2).frame(width: 41, height: 41) } }
                            .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(p.name)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("look-paint-\(p.name)")
                }
            }
        }
    }
}

/// A slider on a track of its own colours. `says` is its value out loud. It is Apple's slider with nothing drawn but
/// our knob, so it scrolls with the page and works with VoiceOver as any other.
struct LookSlider: View {
    let name: String
    let value: Float
    let range: ClosedRange<Float>
    let id: String
    let says: String
    var track: [Color] = [Pal.bg4]
    /// The finger is off.
    let done: () -> Void
    let change: (Float) -> Void

    var body: some View {
        Slide(name: name, value: value, range: range, id: id, says: says, done: done, change: change)
            .frame(height: 44)
            .background {
                Capsule().fill(LinearGradient(colors: track.count > 1 ? track : track + track, startPoint: .leading, endPoint: .trailing)).frame(height: 14)
            }
    }

    private struct Slide: UIViewRepresentable {
        let name: String, value: Float, range: ClosedRange<Float>, id: String, says: String, done: () -> Void, change: (Float) -> Void

        func makeCoordinator() -> Coordinator { Coordinator() }

        func makeUIView(context: Context) -> Knob {
            let s = Knob()
            s.minimumTrackTintColor = .clear
            s.maximumTrackTintColor = .clear
            for state in [UIControl.State.normal, .highlighted] { s.setThumbImage(Knob.picture, for: state) }
            s.addTarget(context.coordinator, action: #selector(Coordinator.changed), for: .valueChanged)
            s.addTarget(context.coordinator, action: #selector(Coordinator.ended), for: [.touchUpInside, .touchUpOutside, .touchCancel])
            s.setContentHuggingPriority(.defaultLow, for: .horizontal)
            return s
        }

        func updateUIView(_ s: Knob, context: Context) {
            context.coordinator.now = self
            (s.minimumValue, s.maximumValue) = (range.lowerBound, range.upperBound)
            if !s.isTracking || abs(s.value - value) > (range.upperBound - range.lowerBound) * 0.02 { s.value = value }
            s.accessibilityLabel = name
            s.accessibilityIdentifier = id
            s.says = says
        }

        @MainActor final class Coordinator: NSObject {
            var now: Slide?
            @objc func changed(_ s: UISlider) {
                now?.change(s.value)
                if !s.isTracking { now?.done() }   // VoiceOver's steps, each one to undo
            }
            @objc func ended(_ s: UISlider) { now?.done() }
        }
    }

    final class Knob: UISlider {
        var says = ""
        override var accessibilityValue: String? { get { says } set {} }

        static let picture = UIGraphicsImageRenderer(size: CGSize(width: 28, height: 28)).image { c in
            UIColor(Pal.bg0).setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 0, y: 0, width: 28, height: 28))
            UIColor.white.setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 3, y: 3, width: 22, height: 22))
        }
    }
}

/// Tiles side by side: four across, two when the text is large.
struct LookTiles<T: RawRepresentable & Hashable>: View where T.RawValue == String {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let options: [T]
    let selected: T
    let id: String
    let pick: (T) -> Void
    let picture: (T, CGContext, CGSize) -> Void

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: Space.s8), count: large ? 2 : 4), spacing: Space.s8) {
            ForEach(options, id: \.self) { o in
                let on = o == selected, shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
                Button { pick(o) } label: {
                    VStack(spacing: 6) {
                        Canvas { g, size in g.withCGContext { picture(o, $0, size) } }.frame(width: 56, height: 32).clipShape(RoundedRectangle(cornerRadius: 4))
                        Text(o.rawValue).font(TGFont.archivo(12, weight: 600)).foregroundStyle(on ? Pal.tx1 : Pal.tx2).lineLimit(1).minimumScaleFactor(0.8)
                    }
                    .padding(.vertical, 9).padding(.horizontal, 2)
                    .frame(maxWidth: .infinity, minHeight: 68)
                    .background(Pal.bg1, in: shape)
                    .overlay(shape.strokeBorder(on ? Pal.volt : .clear, lineWidth: 2))
                    .contentShape(shape)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
                .accessibilityIdentifier("\(id)-\(o.rawValue)")
            }
        }
    }
}

struct StripeTiles: View {
    let look: BikeLook
    let pick: (BikeStripe) -> Void

    var body: some View {
        LookTiles(options: BikeStripe.allCases, selected: look.stripe, id: "look-stripe", pick: pick) { s, c, size in
            let u = size.width / 112   // drawn on 112 by 64
            func bar(_ x: CGFloat, _ w: CGFloat, _ color: Color, round: CGFloat = 0) {
                c.setFillColor(UIColor(color).cgColor)
                c.addPath(CGPath(roundedRect: CGRect(x: x * u, y: 2 * u, width: w * u, height: 60 * u), cornerWidth: round * u, cornerHeight: round * u, transform: nil))
                c.fillPath()
            }
            bar(34, 44, Pal.bg4, round: 12)
            switch s {
            case .none: break
            case .centre: bar(48, 16, Pal.tx1)
            case .twin: bar(45, 8, Pal.tx1); bar(59, 8, Pal.tx1)
            case .offset: bar(60, 11, Pal.tx1); bar(54, 3, Pal.tx1)
            }
        }
    }
}

struct DecalTiles: View {
    let look: BikeLook
    let pick: (BikeDecal) -> Void

    var body: some View {
        LookTiles(options: BikeDecal.allCases, selected: look.decal, id: "look-decal", pick: pick) { d, c, size in
            guard d != .none else {
                c.setStrokeColor(UIColor(Pal.tx3).cgColor)
                c.setLineWidth(2.5)
                c.move(to: CGPoint(x: size.width * 0.27, y: size.height / 2))
                c.addLine(to: CGPoint(x: size.width * 0.73, y: size.height / 2))
                c.strokePath()
                return
            }
            var sample = look
            (sample.decal, sample.decalRgb, sample.words) = (d, 0xF4F5F8, "Aa")
            if sample.number.isEmpty { sample.number = "27" }
            BikeDecals.decal(c, sample, size, left: false)
        }
    }
}

/// A card holding one setting.
struct LookSetting<Content: View>: View {
    @ViewBuilder var content: () -> Content
    var body: some View {
        content().padding(.horizontal, 14).padding(.vertical, Space.s8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Pal.bg1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
