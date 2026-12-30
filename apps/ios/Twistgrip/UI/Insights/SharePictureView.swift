import SwiftData
import SwiftUI
import TwistgripRides

/// Pick the look of a month's picture or a year's and what goes on it, then share it. The preview is the picture itself.
struct SharePictureView: View {
    let year: Int
    let month: Int
    let startsWithYear: Bool

    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @AppStorage(Prefs.fuelPrice) private var fuelPrice = 0.0
    @State private var whole: Bool
    @State private var facts: PictureFacts?
    @State private var style = PictureStyle.allCases.first { $0.rawValue.lowercased() == LaunchArgs.value("-pictureStyle") } ?? .night
    @State private var options: PictureOptions = {
        var o = PictureOptions()
        if LaunchArgs.has("-pictureAll") { o.top = true; o.fuel = true }
        return o
    }()
    /// The picture with what it is of, so switching to the year never leaves the month's under the year's words.
    @State private var drawn: (of: Wanted, image: UIImage)?

    init(year: Int, month: Int, startsWithYear: Bool) {
        self.year = year
        self.month = month
        self.startsWithYear = startsWithYear
        _whole = State(initialValue: startsWithYear)
    }

    /// Everything a picture depends on.
    private struct Wanted: Equatable, Sendable {
        let figures: PictureFigures
        let options: PictureOptions
        let style: PictureStyle
    }

    private var name: String { whole ? facts.map { String($0.year) } ?? "the year" : RidePicture.monthName(month) }

    var body: some View {
        let figures = whole ? facts?.whole : facts?.month
        let wanted = figures.map { Wanted(figures: $0, options: options, style: style) }
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Share \(name)")
                Picker("Month or year", selection: $whole) {
                    Text("Month").tag(false)
                    Text("Year").tag(true)
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("month-or-year")
                if let f = figures {
                    preview(f)
                    styles
                    onTheCard(f)
                    share(f)
                    Text("No route, place or time of day is on it, so it doesn't show where you live or when you're out. The \(whole ? "calendars show" : "calendar shows") which days were ridden.")
                        .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                } else if facts == nil {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 360)
                } else {
                    Text("Nothing was ridden in \(name), so there is no picture to share.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .card(padding: Space.s16)
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: "\(bike.bikes.active?.key ?? "")-\(fuelPrice)") { await read() }
        .task(id: wanted) {
            guard let wanted else { return }
            let image = await Task.detached { PictureCard.draw(wanted.figures, wanted.options, wanted.style) }.value
            if !Task.isCancelled { drawn = (wanted, image) }
        }
        .onChange(of: "\(whole)-\(facts?.year ?? 0)", initial: true) { seen() }
    }

    /// The distance and the days are there at once; the mileage follows, since the first time it reads every ride.
    private func read() async {
        let store = context.container, recording = recorder.current?.persistentModelID, key = bike.bikes.active?.key
        let year = year, month = month, price = fuelPrice
        for fuel in [false, true] {
            // Coming back to the page with the mileage known, it stays until it has been read again.
            if !fuel, facts?.fuelRead == true { continue }
            let read = await Task.detached {
                PictureFacts.read(year: year, month: month, bike: key, price: price, fuel: fuel, except: recording, store: store)
            }.value
            if Task.isCancelled { return }
            facts = read
        }
    }

    private func seen() {
        guard let facts else { return }
        let key = bike.bikes.active?.key ?? ""
        PicturesOpened.add(whole ? RidePicture.key(year: facts.year, month: nil, soFar: facts.year == PictureDay.today.year, bike: key)
                                 : RidePicture.key(year: year, month: month, soFar: false, bike: key))
    }

    // MARK: Parts

    private func preview(_ f: PictureFigures) -> some View {
        // What VoiceOver says in place of the picture.
        let spoken = ([f.covers].compactMap { $0 } + RidePicture.tiles(f, options).map { "\($0.label.lowercased()) \($0.value)" }).joined(separator: ", ")
        return ZStack {
            Pal.bg1
            if let drawn, drawn.of.figures == f { Image(uiImage: drawn.image).resizable().interpolation(.high) }
        }
        .aspectRatio(PictureCard.size, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Pal.hairline))
        .frame(maxWidth: 300)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Picture preview, \(style.rawValue): \(RidePicture.distance(f.km)) km, \(spoken)")
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("picture")
    }

    private var styles: some View {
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

    private func onTheCard(_ f: PictureFigures) -> some View {
        let reading = facts?.fuelRead != true
        return VStack(alignment: .leading, spacing: Space.s8) {
            Text("On the card").labelStyle()
            VStack(spacing: Space.s12) {
                // A figure the picture doesn't have can't go on: the switch says so rather than doing nothing.
                row("Mileage", $options.mileage, has: f.kmpl != nil, reading ? "Reading the fuel gauge…" : "The fuel gauge didn't move enough to tell")
                if whole { row("Best month", $options.best, has: f.best != nil, "Only one month was ridden") }
                row("Top speed", $options.top, has: f.topKmh != nil, "No speed was read")
                row("What fuel cost", $options.fuel, has: f.fuelRs != nil,
                    fuelPrice <= 0 ? "Set what a litre costs on the Fuel page first" : reading ? "Reading the fuel gauge…" : "Not enough to go on yet")
            }
            .card(padding: Space.s16)
        }
    }

    private func row(_ title: String, _ on: Binding<Bool>, has: Bool, _ missing: String) -> some View {
        Toggle(isOn: Binding(get: { has && on.wrappedValue }, set: { on.wrappedValue = $0 })) {
            ListRow(title: title, detail: has ? nil : missing)
        }
        .tint(Pal.volt)
        .disabled(!has)
    }

    @ViewBuilder private func share(_ f: PictureFigures) -> some View {
        // Only ever the picture on show: while a change is being drawn there is nothing to share.
        let ready = drawn.flatMap { $0.of == Wanted(figures: f, options: options, style: style) ? $0.image : nil }
        if let ready {
            ShareLink(item: PictureFile(name: f.month.map { "\(f.year)-\($0 < 10 ? "0" : "")\($0)" } ?? String(f.year), image: ready),
                      preview: SharePreview(f.name, image: Image(uiImage: ready))) { Text("Share") }
                .buttonStyle(PrimaryButtonStyle())
                .accessibilityIdentifier("picture-share")
        } else {
            Button("Share") {}.buttonStyle(PrimaryButtonStyle()).disabled(true)
        }
    }
}
