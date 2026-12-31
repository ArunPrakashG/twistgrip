import PhotosUI
import SwiftUI

/// The look being worked on and the ones before it. Nothing here reaches the Garage until Save.
@MainActor
@Observable
final class LookEdit {
    private(set) var look: BikeLook
    private var before: [BikeLook] = []
    private var lastKey: String?
    var canUndo: Bool { !before.isEmpty }
    private static let most = 50

    init(_ look: BikeLook) { self.look = look }

    /// Changes the look as one step to undo. Changes in a row with the same `key`, as from a finger on a slider, are one step.
    func change(_ key: String? = nil, _ to: (inout BikeLook) -> Void) {
        var next = look
        to(&next)
        guard next != look else { return }
        // Anything changed makes it the rider's own.
        if next.name == look.name { next.name = nil }
        if key == nil || key != lastKey {
            before.append(look)
            if before.count > Self.most { before.removeFirst() }
        }
        lastKey = key
        look = next
    }

    /// The finger is off: what follows is a new step.
    func settle() { lastKey = nil }

    func undo() {
        guard let last = before.popLast() else { return }
        look = last
        lastKey = nil
    }
}

/// Your bike's look: ready-made looks, a colour for each part, stripes, decals and the rider's own picture, on the bike in 3D.
struct BikeLookView: View {
    enum Page: String, CaseIterable { case looks = "Looks", paint = "Paint", stripes = "Stripes", decals = "Decals" }

    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @State private var edit: LookEdit
    @State private var stage: BikeStage
    @State private var page: Page
    @State private var part = BikePart.tank
    @FocusState private var typing: Bool

    init() {
        let look = BikeLooks.active
        let page = Page.allCases.first { $0.rawValue.lowercased() == LaunchArgs.value("-openLook") } ?? .looks
        _edit = State(initialValue: LookEdit(look))
        _stage = State(initialValue: BikeStage(look: look, glass: false, targetZ: 0.56))
        _page = State(initialValue: page)
    }

    var body: some View {
        let look = edit.look
        GeometryReader { g in
            VStack(spacing: 0) {
                HStack(spacing: Space.s12) {
                    RoundButton(icon: "chevron.left", words: "Back without saving", id: "look-back") {
                        BikeLooks.sweep()
                        dismiss()
                    }
                    Text("Your bike's look").font(TGFont.archivo(19, weight: 600)).foregroundStyle(Pal.tx1)
                        .lineLimit(1).minimumScaleFactor(0.7).accessibilityAddTraits(.isHeader)
                    Spacer(minLength: 0)
                    RoundButton(icon: "arrow.uturn.backward", words: "Undo", id: "look-undo", enabled: edit.canUndo) { edit.undo() }
                }
                .padding(.horizontal, Space.s16).frame(minHeight: 56)
                BikeStageView(stage: stage, free: true) { x, y in stage.pick(x, y) { if let p = $0 { pick(p) } } }
                    // Room for what is typed into, and for large text.
                    .frame(height: typing ? 150 : large ? g.size.height * 0.27 : max(236, g.size.height * 0.37))
                    .accessibilityElement()
                    .accessibilityLabel("Your bike. Drag to turn it, tap a part to paint it.")
                    .accessibilityIdentifier("look-stage")
                Picker("What to change", selection: $page) { ForEach(Page.allCases, id: \.self) { Text($0.rawValue).tag($0) } }
                    .pickerStyle(.segmented)
                    .padding(.horizontal, Space.s16)
                    .accessibilityIdentifier("look-pages")
                ScrollViewReader { scroll in
                    ScrollView {
                        VStack(alignment: .leading, spacing: Space.s16) { content(look, scroll) }
                            .padding(.horizontal, Space.s16).padding(.bottom, Space.s16)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .contentMargins(.top, Space.s16, for: .scrollContent)   // kept above what the page scrolls to
                    .scrollIndicators(.hidden)
                    .scrollDismissesKeyboard(.interactively)
                }
                .id(page)   // each page starts at its top
                if !typing {
                    Button("Save") {
                        BikeLooks.save(edit.look)
                        dismiss()
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.horizontal, Space.s16).padding(.vertical, Space.s8)
                    .accessibilityIdentifier("look-save")
                }
            }
        }
        .background(Pal.bg0)
        .preferredColorScheme(.dark)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Done") { typing = false }.tint(Pal.volt)
            }
        }
        .onChange(of: look, initial: true) { old, new in
            if old != new { stage.unlight() }
            stage.look = new
        }
        .onChange(of: look.glass && page == .paint && part == .tank, initial: true) { _, seen in stage.glass = seen }
        .onChange(of: bike.isLive() ? bike.fuel.pct : nil, initial: true) { _, pct in stage.fuel = pct.map { Float(min(max($0, 0), 100)) / 100 } ?? 0.6 }
        .onChange(of: page, initial: true) { _, p in
            if p == .stripes { stage.turnTo(yaw: 0.75, pitch: 0.62) }
            if p == .decals { stage.turnTo(yaw: 0.12, pitch: 0.14) }
        }
    }

    private func pick(_ p: BikePart) {
        page = .paint
        part = p
        stage.point(p)
    }

    @ViewBuilder private func content(_ look: BikeLook, _ scroll: ScrollViewProxy) -> some View {
        switch page {
        case .looks:
            ReadyLooks(look: look) { ready in
                edit.change { l in
                    let old = l
                    l = ready
                    (l.number, l.words) = (old.number, old.words)
                    // The rider's picture stays through a change of look.
                    if let p = old.picture { (l.picture, l.glass) = (p, false) }
                }
            }
        case .paint: PaintPage(edit: edit, part: part, pick: pick)
        case .stripes:
            StripeTiles(look: look) { s in edit.change { $0.stripe = s } }
            if look.stripe != .none { Swatches(rgb: look.stripeRgb) { rgb in edit.change { $0.stripeRgb = rgb } } }
        case .decals:
            DecalsPage(edit: edit, typing: $typing, scroll: scroll) { stage.turnTo(yaw: $0 == .tail ? -0.25 : 0.12, pitch: 0.14) }
        }
    }
}

/// The ready-made looks, each on the bike. Their pictures are drawn once and kept while the app runs.
private struct ReadyLooks: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let look: BikeLook
    let pick: (BikeLook) -> Void
    @MainActor private static var kept: [String: CGImage] = [:]
    @State private var stills = ReadyLooks.kept

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: large ? 1 : 2), spacing: 10) {
            ForEach(BikeLook.ready, id: \.name) { l in
                let name = l.name ?? "", on = look.name == l.name, shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
                Button { pick(l) } label: {
                    VStack(alignment: .leading, spacing: 0) {
                        Color.clear.aspectRatio(360.0 / 232, contentMode: .fit)
                            .overlay { if let s = stills[name] { Image(decorative: s, scale: 1).resizable().interpolation(.high) } }
                        Text(name).font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx1)
                    }
                    .padding(.horizontal, Space.s8).padding(.top, 6).padding(.bottom, 10)
                    .background(Pal.bg1, in: shape)
                    .overlay(shape.strokeBorder(on ? Pal.volt : .clear, lineWidth: 2))
                    .contentShape(shape)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(name)
                .accessibilityAddTraits(on ? .isSelected : [])
                .accessibilityIdentifier("look-ready-\(name)")
            }
        }
        .task {
            for l in BikeLook.ready {
                guard let name = l.name, stills[name] == nil, !Task.isCancelled else { continue }
                let shot = BikeShot(look: l, camera: BikeCamera(yaw: 0.5, pitch: 0.12, targetZ: 0.56), rings: false)
                if let s = await BikeRenderer.still(shot, width: 540, height: 348) {
                    stills[name] = s
                    Self.kept[name] = s
                }
            }
        }
    }
}

private struct PaintPage: View {
    let edit: LookEdit
    let part: BikePart
    let pick: (BikePart) -> Void
    /// Where the sliders are is theirs: a grey has no hue to put one at, and a very dark shade loses it.
    @State private var mixed: (rgb: UInt32, hue: Float, light: Float)?

    var body: some View {
        let look = edit.look, rgb = look.of(part)
        let at = mixed.flatMap { $0.rgb == rgb ? ($0.hue, $0.light) : nil } ?? Shade.nearest(rgb)
        ScrollViewReader { row in
            ScrollView(.horizontal) {
                HStack(spacing: Space.s8) {
                    ForEach(BikePart.allCases) { p in
                        let on = p == part
                        Button { pick(p) } label: {
                            HStack(spacing: Space.s8) {
                                Circle().fill(Color(hex: look.of(p))).overlay(Circle().stroke(.white.opacity(0.2))).frame(width: 18, height: 18)
                                Text(p.label).font(TGFont.archivo(14, weight: 600)).foregroundStyle(on ? Pal.bg0 : Pal.tx2)
                            }
                            .padding(.leading, 11).padding(.trailing, 15).frame(minHeight: 44)
                            .background(on ? Pal.tx1 : Pal.bg2, in: Capsule()).contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(on ? .isSelected : [])
                        .accessibilityIdentifier("look-part-\(p.rawValue)")
                        .id(p)
                    }
                }
                .padding(.horizontal, Space.s16)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -Space.s16)
            // A part picked on the bike may be off the end of the row.
            .onChange(of: part, initial: true) { _, p in withAnimation { row.scrollTo(p, anchor: .center) } }
        }
        Swatches(rgb: rgb) { paint($0) }
        VStack(spacing: Space.s4) {
            LookCaption(text: "Any other colour")
            LookSlider(name: "Colour", value: at.0, range: 0...360, id: "look-hue", says: "\(Int(at.0.rounded())) degrees",
                       track: (0...12).map { Color(hex: Shade.of(hue: Float($0) * 30, light: 0.5)) }, done: edit.settle) { mix($0, min(max(at.1, 0.25), 0.75)) }
            LookSlider(name: "Lighter or darker", value: at.1, range: 0.08...0.88, id: "look-light", says: percent(at.1),
                       track: [Color(hex: Shade.of(hue: at.0, light: 0.04)), Color(hex: Shade.of(hue: at.0, light: 0.45)), .white], done: edit.settle) { mix(at.0, $0) }
        }
        if part.painted {
            VStack(spacing: Space.s8) {
                LookCaption(text: "Finish, all painted parts")
                Picker("Finish", selection: Binding(get: { look.finish }, set: { f in edit.change { $0.finish = f } })) {
                    ForEach(BikeFinish.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("look-finish")
            }
        }
        if part == .tank { GlassRow(edit: edit) }
    }

    private func paint(_ to: UInt32, _ key: String? = nil) { edit.change(key) { $0.paint[part] = to } }

    private func mix(_ hue: Float, _ light: Float) {
        let to = Shade.of(hue: hue, light: light)
        mixed = (to, hue, light)
        paint(to, "mix-\(part.rawValue)")
    }
}

private func percent(_ share: Float) -> String { "\(Int((share * 100).rounded())) percent" }

private struct GlassRow: View {
    let edit: LookEdit
    var body: some View {
        LookSetting {
            Toggle(isOn: Binding(get: { edit.look.glass }, set: { on in edit.change { $0.glass = on } })) {
                ListRow(title: "See-through tank", detail: "Shows the fuel on the Garage, in place of the paint and decals")
            }
            .tint(Pal.volt)
            .accessibilityIdentifier("look-glass")
        }
    }
}

private struct DecalsPage: View {
    let edit: LookEdit
    var typing: FocusState<Bool>.Binding
    let scroll: ScrollViewProxy
    let show: (BikePicture.Spot) -> Void
    @State private var picking = false
    @State private var item: PhotosPickerItem?
    @State private var trouble: String?
    /// The picture that has no plain background to cut out.
    @State private var busy: String?

    var body: some View {
        let look = edit.look
        // On a see-through tank there would be nothing to see of it.
        DecalTiles(look: look) { d in
            edit.change {
                $0.decal = d
                if d != .none { $0.glass = false }
            }
        }
        if look.decal == .number {
            WordsRow(title: "Your number", detail: "On the tank and the tail", text: look.number, id: "look-number", digits: true, typing: typing) { t in
                edit.change("number") { $0.number = BikeLook.digits(t) }
            }
        }
        if look.decal == .name {
            WordsRow(title: "Your words", detail: "On both sides of the tank", text: look.words, id: "look-words", digits: false, typing: typing) { t in
                edit.change("words") { $0.words = String(t.prefix(BikeLook.maxWords)) }
            }
        }
        if look.decal != .none { Swatches(rgb: look.decalRgb) { rgb in edit.change { $0.decalRgb = rgb } } }
        VStack(alignment: .leading, spacing: Space.s12) {
            Text("Your own picture").font(TGFont.button).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
            if let p = look.picture { placed(look, p) } else { add }
            Text(trouble ?? "It stays on this phone.").font(TGFont.caption).foregroundStyle(trouble == nil ? Pal.tx3 : Pal.amber)
                .accessibilityIdentifier("look-picture-note")
        }
        .id("picture")
        .photosPicker(isPresented: $picking, selection: $item, matching: .images)
        .onChange(of: item) { _, i in
            guard let i else { return }
            item = nil
            Task { await take(i) }
        }
        #if DEBUG
        .task { await preview() }
        #endif
        if look.decal != .none || look.picture != nil { GlassRow(edit: edit) }
    }

    private var add: some View {
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        return Button { picking = true } label: {
            HStack(spacing: 14) {
                Image(systemName: "photo.badge.plus").font(.system(size: 22)).foregroundStyle(Pal.volt)
                ListRow(title: "Add a picture", detail: "A sticker, a logo or a photo from your phone")
            }
            .padding(.horizontal, Space.s16).padding(.vertical, 10)
            .background(Pal.bg1, in: shape)
            .overlay(shape.strokeBorder(Pal.bg4, lineWidth: 1.5))
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("look-add-picture")
    }

    @ViewBuilder private func placed(_ look: BikeLook, _ p: BikePicture) -> some View {
        Picker("Where it goes", selection: Binding(get: { p.spot }, set: { s in
            move { $0 = $0.at(s) }
            show(s)
        })) { ForEach(BikePicture.Spot.allCases, id: \.self) { Text($0.label).tag($0) } }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("look-spot")
        PicturePad(look: look, picture: p, done: edit.settle) { to in move("pad") { $0 = to } }
        SideBySide(spacing: 14) {
            VStack(spacing: 0) {
                LookCaption(text: "Size")
                LookSlider(name: "Size", value: p.size, range: p.sizes, id: "look-size", says: percent(p.size), done: edit.settle) { v in move("size") { $0.size = v } }
            }
            VStack(spacing: 0) {
                LookCaption(text: "Turn")
                LookSlider(name: "Turn", value: p.turn, range: -180...180, id: "look-turn", says: "\(Int(p.turn.rounded())) degrees", done: edit.settle) { v in move("turn") { $0.turn = v } }
            }
        }
        LookSetting {
            Toggle(isOn: Binding(get: { p.cut }, set: cut)) {
                ListRow(title: "Cut out the background", detail: busy == p.raw ? "This picture has no plain background to cut out" : "For a picture on one plain colour")
            }
            .tint(Pal.volt)
            .accessibilityIdentifier("look-cut")
        }
        SideBySide(spacing: 10) {
            Button("Change picture") { picking = true }.buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("look-change-picture")
            Button("Remove") { edit.change { $0.picture = nil } }.buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("look-remove-picture")
        }
    }

    private func move(_ key: String? = nil, _ to: (inout BikePicture) -> Void) {
        edit.change(key) { l in
            guard var p = l.picture else { return }
            to(&p)
            l.picture = p
        }
    }

    private func cut(_ on: Bool) {
        guard on else { return move { $0.file = $0.raw } }
        guard let raw = edit.look.picture?.raw else { return }
        Task {
            guard let file = await BikePictures.cutOut(raw) else { busy = raw; return }
            if edit.look.picture?.raw == raw { move { $0.file = file } }
        }
    }

    private func take(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let name = await BikePictures.take(data) else {
            trouble = "That file could not be opened as a picture."
            return
        }
        put(name)
    }

    private func put(_ name: String) {
        trouble = nil
        edit.change { l in
            if l.picture == nil { l.picture = BikePicture(file: name, raw: name) } else { (l.picture!.file, l.picture!.raw) = (name, name) }
            l.glass = false
        }
        withAnimation { scroll.scrollTo("picture", anchor: .top) }
    }

    #if DEBUG
    /// `-previewPicture sticker`, `whole` or `tail`: a drawing in place of one picked from Photos.
    private func preview() async {
        guard let spot = LaunchArgs.value("-previewPicture").flatMap({ v in BikePicture.Spot.allCases.first { $0.rawValue.lowercased() == v } }), edit.look.picture == nil else { return }
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        let drawn = UIGraphicsImageRenderer(size: CGSize(width: 600, height: 400), format: f).image { c in
            UIColor.white.setFill()
            c.fill(CGRect(x: 0, y: 0, width: 600, height: 400))
            UIColor(Pal.coolant).setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 180, y: 60, width: 280, height: 280))
            UIColor(Pal.amber).setFill()
            c.cgContext.addLines(between: [CGPoint(x: 60, y: 340), CGPoint(x: 260, y: 90), CGPoint(x: 420, y: 340)])
            c.cgContext.fillPath()
        }
        guard let data = drawn.pngData(), let name = await BikePictures.take(data) else { return }
        put(name)
        move { $0 = $0.at(spot) }
        show(spot)
        if LaunchArgs.has("-previewCut") { cut(true) }
    }
    #endif
}

/// What to write on the bike, and the field to write it in: beside it, or under it when the text is large.
private struct WordsRow: View {
    let title: String
    let detail: String
    let text: String
    let id: String
    let digits: Bool
    var typing: FocusState<Bool>.Binding
    let change: (String) -> Void

    var body: some View {
        LookSetting {
            SideBySide(alignment: .center, spacing: Space.s12) {
                ListRow(title: title, detail: detail)
                TextField(title, text: Binding(get: { text }, set: change), prompt: Text(digits ? "27" : "Your words").foregroundStyle(Pal.tx4))
                    .keyboardType(digits ? .numberPad : .default)
                    .textInputAutocapitalization(.words)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .focused(typing)
                    .font(TGFont.archivo(17, weight: 600)).foregroundStyle(Pal.tx1).tint(Pal.volt)
                    .padding(.horizontal, 14).frame(minHeight: 44).frame(minWidth: 140)
                    .background(Pal.bg3, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .accessibilityLabel(title)
                    .accessibilityIdentifier(id)
            }
        }
    }
}
