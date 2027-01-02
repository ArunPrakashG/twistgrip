import SwiftUI

/// The picture itself, small enough to see its switches too, with `spoken` for VoiceOver in place of it.
struct PicturePreview: View {
    let image: UIImage?
    let spoken: String

    var body: some View {
        ZStack {
            Pal.bg1
            if let image { Image(uiImage: image).resizable().interpolation(.high) }
        }
        .aspectRatio(PictureCard.size, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Pal.hairline))
        .frame(maxWidth: 300)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Picture preview, \(spoken)")
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("picture")
    }
}

/// The four looks to pick from.
struct PictureStyles: View {
    @Binding var style: PictureStyle

    var body: some View {
        SideBySide(spacing: Space.s8) {
            ForEach(PictureStyle.allCases, id: \.self) { s in
                Button { style = s } label: {
                    Text(s.rawValue).font(TGFont.bodyS).lineLimit(1).minimumScaleFactor(0.8)
                        .foregroundStyle(s == style ? Pal.inkOnFill : Pal.tx1)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(s == style ? Pal.volt : Pal.bg2, in: Capsule())
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(s == style ? .isSelected : [])
                .accessibilityIdentifier("picture-\(s.rawValue.lowercased())")
            }
        }
    }
}

/// Puts one thing on the picture or takes it off. What the picture doesn't have can't go on, and `detail` says why.
struct PictureSwitch: View {
    let title: String
    var detail: String?
    @Binding var on: Bool
    var has = true

    init(title: String, detail: String? = nil, on: Binding<Bool>, has: Bool = true) {
        self.title = title
        self.detail = detail
        _on = on
        self.has = has
    }

    var body: some View {
        Toggle(isOn: Binding(get: { has && on }, set: { on = $0 })) { ListRow(title: title, detail: detail) }
            .tint(Pal.volt)
            .disabled(!has)
    }
}

/// Puts the rider's bike on the picture, where there is a model of it to draw.
struct PictureBikeSwitch: View {
    let bike: SharedBike
    @Binding var on: Bool

    var body: some View {
        if bike.look != nil { PictureSwitch(title: "Your bike", detail: bike.says, on: $on).accessibilityIdentifier("picture-bike") }
    }
}

/// Shares the picture once it is drawn.
struct PictureShare: View {
    let name: String
    let title: String
    let image: UIImage?

    var body: some View {
        if let image {
            ShareLink(item: PictureFile(name: name, image: image), preview: SharePreview(title, image: Image(uiImage: image))) { Text("Share") }
                .buttonStyle(PrimaryButtonStyle())
                .accessibilityIdentifier("picture-share")
        } else {
            Button("Share") {}.buttonStyle(PrimaryButtonStyle()).disabled(true)
        }
    }
}
