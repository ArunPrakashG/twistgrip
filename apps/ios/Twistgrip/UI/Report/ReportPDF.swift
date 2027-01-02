import CoreTransferable
import SwiftUI
import TwistgripRides
import UIKit
import UniformTypeIdentifiers

/// The history report as A4 pages, black on white so it prints well. The same pages go into the PDF and onto the screen.
/// Each has the app's name and address at its foot.
/// Android's `report/ReportPdf.kt`; the board is `design/mockups/2026-12-history-report`.
@MainActor
final class ReportPDF {
    /// Who a figure comes from: the bike itself, or what the owner typed.
    private enum From: String {
        case bike = "Bike", owner = "Owner"
        var fill: UIColor { self == .bike ? Self.rgb(0xE4F2B8) : Self.rgb(0xE8E8EC) }
        var ink: UIColor { self == .bike ? Self.rgb(0x34470A) : Self.rgb(0x3A3D45) }
        static func rgb(_ v: UInt32) -> UIColor {
            UIColor(red: CGFloat(v >> 16 & 0xFF) / 255, green: CGFloat(v >> 8 & 0xFF) / 255, blue: CGFloat(v & 0xFF) / 255, alpha: 1)
        }
    }

    private struct Page {
        var draw: [(CGContext) -> Void] = []
        /// What it says, for VoiceOver.
        var words: [String] = []
    }

    private struct Style {
        let font: UIFont
        let color: UIColor
        var tracking: CGFloat = 0
        /// Joined letters can't be searched for in the PDF.
        func set(_ s: String) -> NSAttributedString {
            NSAttributedString(string: s, attributes: [.font: font, .foregroundColor: color, .kern: tracking, .ligature: 0])
        }
        func width(_ s: String) -> CGFloat { set(s).size().width }
    }

    /// A4 in points.
    static let size = CGSize(width: 595, height: 842)
    private static let margin: CGFloat = 48, rowHeight: CGFloat = 27
    private static let ink = From.rgb(0x101114), soft = From.rgb(0x5B5F68), hairline = From.rgb(0xD9DADF), line = From.rgb(0x5E7A00)
    private static let right = size.width - margin

    let made: CalendarDay
    private var pages = [Page()]
    private var y = margin

    var count: Int { pages.count }
    var name: String { "twistgrip-history-\(made.iso).pdf" }

    /// `bike` is the bike as it is painted in the app, `painted` when the owner did that.
    init(_ h: BikeHistory, _ pick: ReportChoice, bike: SharedBike.Still? = nil, painted: Bool = false, made: CalendarDay = CalendarDay(.now)) {
        self.made = made
        draw { Lockup.draw($0, x: Self.margin, top: Self.margin - 10, height: 19, ink: Self.ink) }
        y += 26
        text("TVS \(h.bike)", Self.margin, y + 22, Style(font: TGFont.variable(family: "Archivo", size: 25, width: 112, weight: 700), color: Self.ink))
        text("History report · made \(made.text)", Self.margin, y + 42, Self.body(11.5))
        y += 46
        if pick.name, !h.owner.isEmpty { text("Owner: \(h.owner)", Self.margin, y + 13, Self.body(11.5)); y += 18 }
        if let bike { portrait(bike, painted) }

        if pick.odometer, let first = h.readings.first, let last = h.readings.last { odometer(h, first, last) }
        if pick.services, !h.services.isEmpty {
            section("SERVICES")
            for s in h.services { row(s.day.text + (s.km.map { ", at \(Self.dist($0))" } ?? ""), s.what, .owner) }
        }
        if pick.economy, let kmpl = h.kmPerLitre {
            section("FUEL ECONOMY")
            row("Average over \(Self.dist(h.economyKm))", "\(Fmt.km(kmpl)) km/l", .owner)
        }
        if pick.spending, !h.spending.isEmpty {
            section("TYRES, REPAIRS AND PARTS")
            for e in h.spending { row("\(e.paid.text), \(e.note ?? e.kind.label)", Fmt.money(e.rupees), .owner) }
        }
        closing()
        let foot = Self.size.height - 26.5, name = Self.strong(9), small = Self.body(9, Self.soft)
        for i in pages.indices {
            pages[i].draw.append { Lockup.icon($0, x: Self.margin, top: foot - 10.5, size: 14) }
            write("Twistgrip", Self.margin + 20, foot, name, toLeft: false, on: i)
            write(Lockup.address, Self.margin + 26 + name.width("Twistgrip"), foot, small, toLeft: false, on: i)
            write("Page \(i + 1) of \(pages.count)", Self.right, foot, small, toLeft: true, on: i)
        }
    }

    /// The bike, marked as the owner's word: a buyer mustn't take it for proof of the real paint.
    private func portrait(_ bike: SharedBike.Still, _ painted: Bool) {
        let width: CGFloat = 250, floor = y + 14 + bike.height(width)
        draw { _ in bike.draw(right: (Self.size.width + width) / 2, floor: floor, width: width) }
        y = floor + 16
        let says = painted ? "As the owner painted it in Twistgrip" : "A drawing of this model, not a photo of this bike"
        let style = Self.body(10, Self.soft), wide = style.width(says) + (painted ? 7 + Self.markWidth(.owner) : 0), x = (Self.size.width - wide) / 2
        text(says, x, y + 11, style)
        if painted { _ = mark(.owner, x + style.width(says) + 7, y) }
        y += 15
    }

    private func odometer(_ h: BikeHistory, _ first: BikeHistory.Reading, _ last: BikeHistory.Reading) {
        section("ODOMETER")
        let km = h.readings.map(\.km), low = km.min()!, high = km.max()!, span = last.at.timeIntervalSince(first.at)
        if span > 0, high > low {
            let top = y + 18, bottom = top + 104
            func at(_ r: BikeHistory.Reading) -> CGPoint {
                CGPoint(x: Self.margin + r.at.timeIntervalSince(first.at) / span * (Self.right - Self.margin),
                        y: bottom - 4 - (r.km - low) / (high - low) * (bottom - top - 8))
            }
            let path = CGMutablePath()
            path.addLines(between: h.readings.map(at))
            draw {
                $0.addPath(path)
                $0.setStrokeColor(Self.line.cgColor)
                $0.setLineWidth(2.2)
                $0.setLineJoin(.round)
                $0.setLineCap(.round)
                $0.strokePath()
            }
            text(Self.whole(last.km), Self.right, at(last).y - 7, Self.strong(10), toLeft: true)
            rule(bottom)
            text(h.day(first).text, Self.margin, bottom + 13, Self.body(9.5, Self.soft))
            text(h.day(last).text, Self.right, bottom + 13, Self.body(9.5, Self.soft), toLeft: true)
            y = bottom + 20
        }
        row("First reading, \(h.day(first).text)", Self.dist(first.km), .bike)
        row("Last reading, \(h.day(last).text)", Self.dist(last.km), .bike)
        let gap = h.longestGapDays
        row("Longest gap between readings", gap == 1 ? "1 day" : "\(gap) days", .bike)
        for d in h.drops { row("The reading went down on \(h.day(d).text)", "to \(Self.dist(d.km))", .bike) }
    }

    /// What the marks mean, and what this isn't.
    private func closing() {
        room(92)
        y += 24
        for (from, says) in [(From.bike, "read from the bike over Bluetooth."), (.owner, "typed in by the owner, not checked.")] {
            let w = mark(from, Self.margin, y)
            text(says, Self.margin + w + 6, y + 11, Self.body(10.5, Self.soft))
            y += 19
        }
        y += 10
        for says in ["Made with Twistgrip, which is not made by or affiliated with TVS.", "This is not an official service record."] {
            text(says, Self.margin, y + 11, Self.body(10.5, Self.soft))
            y += 15
        }
    }

    private func section(_ name: String) {
        room(70)        // never a heading alone at the foot of a page
        y += 26
        text(name, Self.margin, y + 9, Style(font: TGFont.variable(family: "Archivo", size: 9.5, width: 87, weight: 600), color: Self.soft, tracking: 0.95))
        y += 18
    }

    private func row(_ what: String, _ value: String, _ from: From) {
        room(Self.rowHeight)
        rule(y)
        let style = Self.body(11.5), strong = Self.strong(11.5), markWidth = Self.markWidth(from)
        let end = Self.right - markWidth - 8
        // The words on the left give way first; a long note is cut, and never runs into the mark beside it.
        let v = Self.fit(value, strong, (Self.right - Self.margin) * 0.5)
        text(Self.fit(what, style, end - strong.width(v) - 12 - Self.margin), Self.margin, y + 17, style)
        text(v, end, y + 17, strong, toLeft: true)
        _ = mark(from, Self.right - markWidth, y + 6)
        y += Self.rowHeight
    }

    private static func markWidth(_ from: From) -> CGFloat { strong(9.5, from.ink).width(from.rawValue) + 12 }

    private func mark(_ from: From, _ x: CGFloat, _ top: CGFloat) -> CGFloat {
        let w = Self.markWidth(from), box = CGPath(roundedRect: CGRect(x: x, y: top, width: w, height: 15), cornerWidth: 3, cornerHeight: 3, transform: nil)
        draw { $0.addPath(box); $0.setFillColor(from.fill.cgColor); $0.fillPath() }
        text(from.rawValue, x + 6, top + 11, Self.strong(9.5, from.ink))
        return w
    }

    private static func fit(_ s: String, _ style: Style, _ width: CGFloat) -> String {
        guard style.width(s) > width else { return s }
        // The longest start that still has room for the dots.
        var low = 0, high = s.count
        while low < high {
            let mid = (low + high + 1) / 2
            if style.width(s.prefix(mid) + "…") <= width { low = mid } else { high = mid - 1 }
        }
        return s.prefix(low).trimmingCharacters(in: .whitespaces) + "…"
    }

    private func room(_ height: CGFloat) {
        guard y + height > Self.size.height - Self.margin else { return }
        pages.append(Page())
        y = Self.margin
    }

    private func draw(_ what: @escaping (CGContext) -> Void) { pages[pages.count - 1].draw.append(what) }

    private func text(_ s: String, _ x: CGFloat, _ base: CGFloat, _ style: Style, toLeft: Bool = false) {
        write(s, x, base, style, toLeft: toLeft, on: pages.count - 1)
    }

    /// `x` is where it starts, or where it ends with `toLeft`; `base` is the line the letters stand on.
    private func write(_ s: String, _ x: CGFloat, _ base: CGFloat, _ style: Style, toLeft: Bool, on page: Int) {
        let set = style.set(s), from = toLeft ? x - set.size().width : x
        pages[page].words.append(s)
        pages[page].draw.append { _ in set.draw(at: CGPoint(x: from, y: base - style.font.ascender)) }
    }

    private func rule(_ at: CGFloat) {
        draw {
            $0.setStrokeColor(Self.hairline.cgColor)
            $0.setLineWidth(0.8)
            $0.strokeLineSegments(between: [CGPoint(x: Self.margin, y: at), CGPoint(x: Self.right, y: at)])
        }
    }

    private static func body(_ size: CGFloat, _ color: UIColor = ink) -> Style { Style(font: TGFont.variable(family: "Archivo", size: size, width: 100, weight: 400), color: color) }
    private static func strong(_ size: CGFloat, _ color: UIColor = ink) -> Style { Style(font: TGFont.variable(family: "Archivo", size: size, width: 100, weight: 700), color: color) }
    private static func whole(_ km: Double) -> String { Fmt.int(Int(km.rounded())) ?? "" }
    private static func dist(_ km: Double) -> String { "\(whole(km)) km" }

    // MARK: Out

    var data: Data {
        let format = UIGraphicsPDFRendererFormat()
        format.documentInfo = [kCGPDFContextTitle as String: "History report", kCGPDFContextCreator as String: "Twistgrip"]
        return UIGraphicsPDFRenderer(bounds: CGRect(origin: .zero, size: Self.size), format: format).pdfData { pdf in
            for p in pages {
                pdf.beginPage()
                p.draw.forEach { $0(pdf.cgContext) }
            }
        }
    }

    /// One page as a picture, at `scale` pixels a point.
    func picture(_ page: Int, scale: CGFloat = 2) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = true
        return UIGraphicsImageRenderer(size: Self.size, format: format).image { c in
            UIColor.white.setFill()
            c.fill(CGRect(origin: .zero, size: Self.size))
            pages[page].draw.forEach { $0(c.cgContext) }
        }
    }

    func words(_ page: Int) -> String { pages[page].words.joined(separator: ". ") }
}

/// The finished PDF, to share.
struct ReportFile: Transferable {
    let name: String
    let data: Data

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .pdf) { try RideRows.file($0.name, $0.data) }
    }
}

/// The finished PDF, to save where the rider picks. Saving a `Transferable` crashes iOS when it suggests no file name.
struct SavedPDF: FileDocument {
    static let readableContentTypes: [UTType] = [.pdf]
    let data: Data

    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}
