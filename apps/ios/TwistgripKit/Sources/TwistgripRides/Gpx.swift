import Foundation
#if canImport(FoundationXML)
import FoundationXML
#endif

/// Why a file can't be followed, in words for the rider.
public struct GpxProblem: Error, Equatable {
    public let words: String
    public init(_ words: String) { self.words = words }
}

/// Reads a GPX file, by the rules of Android's `Gpx`. Its line is the longest track, or the route when it has no track. The
/// turns come from the route points, or failing those the waypoints, in the forms OsmAnd, BRouter, GraphHopper and the
/// like write them.
public enum Gpx {
    public static let maxBytes = 20 * 1024 * 1024
    static let maxPoints = 200_000
    /// Further apart than this on average, the points are places to visit and not the road between them.
    static let sparseM = 1_000.0
    static let minM = 200.0
    /// A turn has to sit this close to the line to belong to it.
    static let turnM = 40.0

    struct Point {
        let lat, lon: Double
        /// What each child element said, by its name without a prefix.
        var says: [String: String] = [:]
    }

    public static func read(_ data: Data, fallbackName: String) throws -> PlannedRoute {
        if data.count > maxBytes { throw GpxProblem("This file is too big. Twistgrip opens files up to 20 MB.") }
        let r = Reader(), x = XMLParser(data: data)
        x.shouldProcessNamespaces = false
        x.shouldResolveExternalEntities = false
        x.delegate = r
        let whole = x.parse()
        if r.tooMany { throw GpxProblem("This file has too many points to follow.") }
        guard whole else { throw GpxProblem("Twistgrip couldn't read this file. It may be damaged, or not a GPX file.") }
        guard r.gpx else { throw GpxProblem("This isn't a GPX file.") }

        func longest(_ all: [[Point]]) -> [Point]? { all.map { ($0, length($0)) }.max { $0.1 < $1.1 }.flatMap { $0.0.count > 1 ? $0.0 : nil } }
        guard let points = longest(r.tracks) ?? longest(r.routes) else { throw GpxProblem("There's no route in this file.") }
        let line = RouteLine(lats: points.map(\.lat), lons: points.map(\.lon))
        if line.lengthM < minM { throw GpxProblem("The route in this file is too short to follow.") }
        if line.lengthM / Double(points.count - 1) > sparseM {
            throw GpxProblem("This file only has places in it, not the road between them, so it can't be followed.")
        }
        let name = [r.lineName, r.fileName, fallbackName].lazy.compactMap { $0 }
            .map { String($0.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(60)) }.first { !$0.isEmpty } ?? "Route"

        // In the order they are ridden: the next one is looked for after the last.
        var after = 0.0
        var turns: [RouteTurn] = r.routes.joined().compactMap { p in
            guard let t = turn(p), let at = line.first(within: turnM, of: p.lat, p.lon, from: after) else { return nil }
            after = at.alongM
            return RouteTurn(alongM: at.alongM, kind: t.kind, label: t.label)
        }
        // A track's own points can carry them too, and some apps write them as waypoints, in any order.
        if turns.isEmpty {
            turns = zip(points, line.along).compactMap { p, along in turn(p).map { RouteTurn(alongM: along, kind: $0.kind, label: $0.label) } }
        }
        if turns.isEmpty {
            turns = r.places.compactMap { p -> RouteTurn? in
                guard let t = turn(p) else { return nil }
                let at = line.nearest(p.lat, p.lon)
                return at.offM <= turnM ? RouteTurn(alongM: at.alongM, kind: t.kind, label: t.label) : nil
            }.sorted { $0.alongM < $1.alongM }
        }
        return PlannedRoute(name: name, line: line, turns: turns)
    }

    private static func length(_ p: [Point]) -> Double {
        zip(p, p.dropFirst()).reduce(0) { $0 + RouteLine.metres($1.0.lat, $1.0.lon, $1.1.lat, $1.1.lon) }
    }

    // MARK: Turns

    typealias Turn = (kind: RouteTurn.Kind, label: String)

    /// The turn a point is marked with: a code first, then plain words. Nil for a point with none, and for "straight on".
    static func turn(_ p: Point) -> Turn? {
        if p.says.isEmpty { return nil }
        if let code = p.says["turn"] { return ofCode(code.uppercased()) }
        if let sign = p.says["sign"].flatMap(Int.init) { return ofSign(sign) }
        // Only the short fields may be a bare "Left": in a sentence that could be half of a place's name.
        for f in ["type", "sym"] {
            let word = String((p.says[f] ?? "").lowercased().unicodeScalars.filter { ("a"..."z").contains($0) })
            if let k = bare[word] { return (k, k.label) }
        }
        for f in ["desc", "cmt", "name", "type", "sym"] {
            if let said = p.says[f], let t = words(said.lowercased()) { return t }
        }
        return nil
    }

    /// OsmAnd's and BRouter's codes.
    private static func ofCode(_ c: String) -> Turn? {
        if c.hasPrefix("RND") || c.hasPrefix("RNLB") {
            let exit = c.drop { !("0"..."9").contains($0) }.prefix { ("0"..."9").contains($0) }
            return (.roundabout, exit.isEmpty ? RouteTurn.Kind.roundabout.label : "Roundabout, exit \(exit)")
        }
        let codes: [String: RouteTurn.Kind] = ["TL": .left, "TR": .right, "TSLL": .slightLeft, "TSLR": .slightRight, "TSHL": .sharpLeft, "TSHR": .sharpRight,
                                               "KL": .keepLeft, "KR": .keepRight, "TU": .uTurnLeft, "TLU": .uTurnLeft, "TRU": .uTurnRight]
        return codes[c].map { ($0, $0.label) }
    }

    /// GraphHopper's numbers.
    private static func ofSign(_ n: Int) -> Turn? {
        let signs: [Int: RouteTurn.Kind] = [-98: .uTurnLeft, -8: .uTurnLeft, 8: .uTurnRight, -7: .keepLeft, 7: .keepRight, -3: .sharpLeft, 3: .sharpRight,
                                            -2: .left, 2: .right, -1: .slightLeft, 1: .slightRight, 6: .roundabout]
        return signs[n].map { ($0, $0.label) }
    }

    private static let bare: [String: RouteTurn.Kind] = ["left": .left, "right": .right, "slightleft": .slightLeft, "slightright": .slightRight,
                                                         "sharpleft": .sharpLeft, "sharpright": .sharpRight]

    private static func words(_ s: String) -> Turn? {
        func has(_ pattern: String) -> Bool { s.range(of: pattern, options: .regularExpression) != nil }
        if has(#"\b(u-?turn|make a u|turn around)\b"#) { return (.uTurnRight, RouteTurn.Kind.uTurnRight.label) }
        if has(#"\b(roundabout|rotary)\b"#) { return (.roundabout, RouteTurn.Kind.roundabout.label) }
        guard let r = s.range(of: #"\b(turn|go|make a|take a|slight|sharp|hard|keep|bear)[ -]?(slight|sharp|hard)?[ -]?(left|right)\b"#, options: .regularExpression)
        else { return nil }
        let said = s[r], left = said.hasSuffix("left")
        // "turn slight left" is slight; "keep left" has only its first word to go by.
        let k: RouteTurn.Kind = said.contains("slight") || said.hasPrefix("bear") && !said.contains("sharp") && !said.contains("hard") ? (left ? .slightLeft : .slightRight)
            : said.contains("sharp") || said.contains("hard") ? (left ? .sharpLeft : .sharpRight)
            : said.hasPrefix("keep") ? (left ? .keepLeft : .keepRight) : (left ? .left : .right)
        return (k, k.label)
    }

    // MARK: The file

    private final class Reader: NSObject, XMLParserDelegate {
        var tracks: [[Point]] = [], routes: [[Point]] = [], places: [Point] = []
        var fileName: String?, lineName: String?
        var gpx = false, tooMany = false
        private var count = 0
        private var path: [String] = []
        private var text = ""
        private var point: Point?

        private func bare(_ name: String) -> String { (name.split(separator: ":").last.map(String.init) ?? name).lowercased() }

        func parser(_ x: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes a: [String: String]) {
            let tag = bare(name)
            path.append(tag)
            text = ""
            switch tag {
            case "gpx": gpx = true
            case "trk": tracks.append([])
            case "rte": routes.append([])
            case "trkpt", "rtept", "wpt":
                guard let lat = a["lat"].flatMap(Double.init), let lon = a["lon"].flatMap(Double.init), abs(lat) <= 90, abs(lon) <= 180 else { return }
                count += 1
                if count > Gpx.maxPoints { tooMany = true; return x.abortParsing() }
                point = Point(lat: lat, lon: lon)
            default: break
            }
        }

        func parser(_ x: XMLParser, foundCharacters s: String) { text += s }
        func parser(_ x: XMLParser, foundCDATA d: Data) { text += String(decoding: d, as: UTF8.self) }

        func parser(_ x: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
            let tag = path.popLast() ?? "", said = text.trimmingCharacters(in: .whitespacesAndNewlines)
            text = ""
            switch tag {
            case "trkpt", "rtept", "wpt":
                guard let p = point else { return }
                point = nil
                if tag == "wpt" { places.append(p) }
                if tag == "trkpt", !tracks.isEmpty { tracks[tracks.count - 1].append(p) }
                if tag == "rtept", !routes.isEmpty { routes[routes.count - 1].append(p) }
            case _ where said.isEmpty: break
            case _ where point != nil: point?.says[tag] = said
            case "name" where path.last == "metadata": fileName = said
            case "name" where path.last == "trk" || path.last == "rte": lineName = lineName ?? said
            default: break
            }
        }
    }
}
