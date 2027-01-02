import SwiftUI
import TwistgripRides

/// Pick the look of a ride's picture and what goes on it, then share it. The preview is the picture itself.
struct ShareRideView: View {
    let ride: Ride

    @Environment(BikeModel.self) private var bike
    @Environment(FuelStore.self) private var fuels
    @State private var facts: Facts?
    @State private var style = PictureStyle.allCases.first { $0.rawValue.lowercased() == LaunchArgs.value("-pictureStyle") } ?? .night
    /// On every time the page opens: showing where a ride started is a choice made for that one picture.
    @State private var hideEnds = !LaunchArgs.has("-pictureEnds")
    @State private var top = true
    @State private var fuel = true
    @State private var withBike = true
    @State private var drawn: (of: RidePictureCard, image: UIImage)?

    /// Read once from the ride's samples.
    private struct Facts {
        let route, inner, speed: RideOutline?
        let usedPct: Int?
    }

    private var card: RidePictureCard? {
        guard let f = facts else { return nil }
        return RidePictureCard(
            title: hideEnds ? Ride.timeTitle(ride.start) : ride.title,
            date: ride.start.formatted(.verbatim("\(day: .twoDigits).\(month: .twoDigits).\(year: .twoDigits)", timeZone: .current, calendar: .current)),
            when: "\(ride.start.formatted(.dateTime.weekday(.wide))) · \(ride.start.formatted(date: .omitted, time: .shortened)) – \(ride.end.formatted(date: .omitted, time: .shortened))",
            line: (hideEnds ? f.inner : f.route) ?? f.speed,
            tiles: RideCard.tiles(km: ride.distanceKm, seconds: ride.duration, topKmh: ride.topSpeedKmh, top: top),
            fuel: fuel ? fuelLine : nil, demo: ride.demo, style: style, bike: SharedBike(ride.bikeKey, of: bike), withBike: withBike)
    }

    private var fuelLine: String? {
        RideCard.fuelLine(km: ride.distanceKm, usedPct: facts?.usedPct, litresPerPoint: Tank.litres / 100, price: fuels.now.perLitre)
    }

    var body: some View {
        let card = card
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Share this ride")
                PicturePreview(image: drawn?.image, spoken: card.map(spoken) ?? "")
                PictureStyles(style: $style)
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text("On the card").labelStyle()
                    VStack(spacing: Space.s12) {
                        PictureBikeSwitch(bike: SharedBike(ride.bikeKey, of: bike), on: $withBike)
                        if facts?.route != nil {
                            PictureSwitch(title: "Hide start and finish", detail: endsText, on: $hideEnds)
                                .accessibilityIdentifier("picture-hide-ends")
                        }
                        PictureSwitch(title: "Top speed", on: $top)
                        PictureSwitch(title: "Mileage and cost", detail: facts == nil || fuelLine != nil ? nil : "The fuel gauge didn't move enough to tell",
                                      on: $fuel, has: fuelLine != nil)
                    }
                    .card(padding: Space.s16)
                }
                PictureShare(name: RideExport.baseName(start: ride.start), title: card?.title ?? "",
                             image: drawn.flatMap { $0.of == card ? $0.image : nil })
                Text("The day and the times you rode are on it. There is no map\(hideEnds || facts?.route == nil ? " and no place name" : "").")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if facts == nil { read() } }
        .task(id: card) {
            guard let card else { return }
            let image = await Task.detached { await card.draw() }.value
            if !Task.isCancelled { drawn = (card, image) }
        }
    }

    private var endsText: String {
        guard hideEnds else { return "The whole route is on the picture, from where you started to where you stopped" }
        return facts?.inner == nil ? "This ride stayed too close to where it started or finished, so its speed is drawn instead of its route"
                                   : "Leaves the route off within 500\u{00A0}m of each end, and the places out of the title, so home stays private"
    }

    private func spoken(_ c: RidePictureCard) -> String {
        let line = c.line.map { $0.isRoute ? "the route" : "the speed over the ride" }
        return ([c.style.rawValue, c.title, line].compactMap { $0 } + c.tiles.map { "\($0.label.lowercased()) \($0.value)" } + [c.fuel].compactMap { $0 })
            .joined(separator: ", ")
    }

    private func read() {
        var samples = ride.sortedSamples
        #if DEBUG
        if LaunchArgs.has("-previewShortRide") {
            var fixes: [Fix] = []
            samples = Array(samples.prefix { s in
                if let lat = s.lat, let lon = s.lon { fixes.append(Fix(lat: lat, lon: lon)) }
                return RideCard.withoutEnds(fixes) == nil
            })
        }
        #endif
        let fixes = samples.compactMap { s in s.lat.flatMap { lat in s.lon.map { Fix(lat: lat, lon: $0) } } }
        // A scooter's bars are too coarse to say what one ride burned.
        let scooter = bike.bikes.all.first { $0.key == ride.bikeKey }?.model.sendsBars == true
        facts = Facts(route: RideOutline.route(fixes), inner: RideCard.withoutEnds(fixes).flatMap(RideOutline.route),
                      speed: RideOutline.speed(samples.map(\.speedKmh)), usedPct: scooter ? nil : ride.fuelUsedPct(samples))
    }
}

/// Everything on the picture of one ride, laid out as Android's card is.
struct RidePictureCard: Equatable, Sendable {
    /// Where the route ends when the bike is under it.
    private static let parkedTop: CGFloat = 719

    let title, date, when: String
    let line: RideOutline?
    let tiles: [PictureTile]
    let fuel: String?
    let demo: Bool
    let style: PictureStyle
    let bike: SharedBike
    let withBike: Bool

    func draw() async -> UIImage {
        // The bike stands side on, with its wheels on the line over the figures, and the route keeps clear of it.
        let parked = withBike ? await bike.still() : nil
        // Invented riding never passes as real.
        return PictureCard.page(style, corner: date, foot: (demo ? "Demo · " : "") + bike.name) { pen, c in
            typealias Pen = PictureCard.Pen
            func heading(_ size: CGFloat) -> Pen.TextType { pen.type(size, style.ink, width: 112, weight: 700, tracking: -0.015) }
            // Place names can run long: they shrink to the card's width, and past reading size they are cut short.
            var name = title
            let size = min(78, max(44, 78 * Pen.inner / pen.width(name, heading(78))))
            while pen.width(name, heading(size)) > Pen.inner + 1 { name = name.dropLast(name.hasSuffix("…") ? 2 : 1).trimmingCharacters(in: .whitespaces) + "…" }
            pen.text(name, x: Pen.edge, y: 208, heading(size))
            pen.text(when, x: Pen.edge, y: 268, pen.type(34, style.ink2, width: 100, weight: 400))
            rings(c, up: parked == nil ? 0 : 130)
            let box = CGRect(x: 120, y: 350, width: 840, height: (parked == nil ? 1000 : Self.parkedTop) - 350)
            if let line { stroke(line, in: box, c) }
            // A speed line can look like a road.
            if line?.isRoute == false { pen.text("SPEED OVER THE RIDE", x: Pen.edge, y: box.maxY + 48, pen.label(style.ink2, 22)) }
            parked?.draw(right: PictureCard.size.width - 92, floor: 1071, width: 552)
            style.ink.withAlphaComponent(0.16).setFill()
            UIRectFill(CGRect(x: Pen.edge, y: 1070, width: Pen.inner, height: 2))
            pen.tiles(tiles, across: tiles.count, top: 1100, rowStep: 0, size: 66, labelSize: 24)
            if let fuel { pen.text(fuel, x: Pen.edge, y: 1250, pen.type(30, style.ink, width: 100, weight: 500)) }
        }
    }

    /// Faint contours, as on a map of hills.
    private func rings(_ c: CGContext, up: Double) {
        c.setStrokeColor(style.ink.withAlphaComponent(0.07).cgColor)
        c.setLineWidth(2)
        for (x, y, radii) in [(389.0, 680.0, [140.0, 230, 320]), (756, 750, [90, 160])] {
            for r in radii { c.strokeEllipse(in: CGRect(x: x - r, y: y - up - r, width: r * 2, height: r * 2)) }
        }
    }

    private func stroke(_ line: RideOutline, in box: CGRect, _ c: CGContext) {
        let across = box.width / max(line.width, 1e-6), down = box.height / max(line.height, 1e-6)
        // A route is scaled the same both ways and centred; a speed line fills the box.
        let sx = line.isRoute ? min(across, down) : across, sy = line.isRoute ? sx : down
        let left = box.minX + (box.width - line.width * sx) / 2, top = box.minY + (box.height - line.height * sy) / 2
        let path = CGMutablePath()
        path.addLines(between: line.points.map { CGPoint(x: left + $0.x * sx, y: top + $0.y * sy) })
        func draw(_ width: CGFloat, _ alpha: CGFloat) {
            guard let colours = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: style.line.map(\.cgColor) as CFArray, locations: nil) else { return }
            c.saveGState()
            c.setAlpha(alpha)
            c.addPath(path)
            c.setLineWidth(width)
            c.setLineCap(.round)
            c.setLineJoin(.round)
            c.replacePathWithStrokedPath()
            c.clip()
            c.drawLinearGradient(colours, start: CGPoint(x: box.minX, y: box.minY), end: CGPoint(x: box.maxX, y: box.maxY),
                                 options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
            c.restoreGState()
        }
        if style.glows { draw(34, 0.18) }
        draw(12, 1)
    }
}
