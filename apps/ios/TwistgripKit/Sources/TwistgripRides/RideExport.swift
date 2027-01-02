import Foundation

/// One ride sample as the files carry it. A nil field is written empty (CSV) or left out (GPX), never as a made-up zero.
public struct ExportSample: Equatable, Sendable {
    /// Wall-clock time, in milliseconds since 1970.
    public var tMs: Int64
    public var speedKmh: Int?
    public var rpm: Int?
    public var throttlePct: Int?
    public var gear: Int?
    public var brake: Bool?
    public var fuelPct: Int?
    public var odoKm: Double?
    public var lat: Double?
    public var lon: Double?
    public var altM: Double?

    public init(tMs: Int64, speedKmh: Int? = nil, rpm: Int? = nil, throttlePct: Int? = nil, gear: Int? = nil, brake: Bool? = nil,
                fuelPct: Int? = nil, odoKm: Double? = nil, lat: Double? = nil, lon: Double? = nil, altM: Double? = nil) {
        self.tMs = tMs; self.speedKmh = speedKmh; self.rpm = rpm; self.throttlePct = throttlePct; self.gear = gear
        self.brake = brake; self.fuelPct = fuelPct; self.odoKm = odoKm; self.lat = lat; self.lon = lon; self.altM = altM
    }
}

/// GPX and CSV for one ride, written exactly as the Android app writes them (`ui/logbook/RideFiles.kt`), so a
/// rider's files from either phone open the same way in other tools.
public enum RideExport {
    public static let csvHeader = "t_ms,speed_kmh,rpm,throttle_pct,gear,brake,fuel_pct,odo_km,lat,lon,alt_m"

    public static func hasRoute(_ samples: [ExportSample]) -> Bool { samples.contains { $0.lat != nil && $0.lon != nil } }

    private static func xml(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;")
    }

    /// `bike` is the model the ride was on, such as "Apache RTR 310".
    public static func gpx(title: String, bike: String, startMs: Int64, samples: [ExportSample]) -> String {
        let title = xml(title)
        var w = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        w += "<gpx version=\"1.1\" creator=\"Twistgrip\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n"
        w += "  <metadata><name>\(title)</name><link href=\"https://twistgrip.arunprakashg.com\"><text>Twistgrip</text></link><time>\(instant(startMs))</time></metadata>\n"
        w += "  <trk>\n    <name>\(title)</name>\n    <desc>\(xml(bike)), logged with Twistgrip</desc>\n    <trkseg>\n"
        for s in samples {
            guard let lat = s.lat, let lon = s.lon else { continue }
            w += "      <trkpt lat=\"\(f("%.6f", lat))\" lon=\"\(f("%.6f", lon))\">"
            if let alt = s.altM { w += "<ele>\(f("%.1f", alt))</ele>" }
            w += "<time>\(instant(s.tMs))</time>"
            if let v = s.speedKmh { w += "<extensions><speed>\(f("%.2f", Double(v) / 3.6))</speed></extensions>" }
            w += "</trkpt>\n"
        }
        w += "    </trkseg>\n  </trk>\n</gpx>\n"
        return w
    }

    public static func csv(samples: [ExportSample]) -> String {
        var w = csvHeader + "\n"
        for s in samples {
            let cells: [String?] = [
                String(s.tMs), s.speedKmh.map(String.init), s.rpm.map(String.init), s.throttlePct.map(String.init),
                s.gear.map(String.init), s.brake.map { $0 ? "1" : "0" }, s.fuelPct.map(String.init),
                s.odoKm.map { f("%.1f", $0) }, s.lat.map { f("%.6f", $0) }, s.lon.map { f("%.6f", $0) }, s.altM.map { f("%.1f", $0) },
            ]
            w += cells.map { $0 ?? "" }.joined(separator: ",") + "\n"
        }
        return w
    }

    /// `twistgrip-ride-20261215-0810`, in the phone's time zone, as Android names the files.
    public static func baseName(start: Date, timeZone: TimeZone = .current) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let c = cal.dateComponents([.year, .month, .day, .hour, .minute], from: start)
        return String(format: "twistgrip-ride-%04d%02d%02d-%02d%02d", c.year!, c.month!, c.day!, c.hour!, c.minute!)
    }

    /// UTC, as Java's `Instant.toString()`: seconds always, milliseconds only when there are some.
    public static func instant(_ ms: Int64) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let secs = ms >= 0 ? ms / 1000 : (ms - 999) / 1000
        let milli = ms - secs * 1000
        let c = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(timeIntervalSince1970: TimeInterval(secs)))
        let base = String(format: "%04d-%02d-%02dT%02d:%02d:%02d", c.year!, c.month!, c.day!, c.hour!, c.minute!, c.second!)
        return milli == 0 ? base + "Z" : base + String(format: ".%03dZ", milli)
    }

    /// Fixed decimals as Java's `String.format(Locale.US, "%.Nf")` writes them: it rounds half up on the shortest
    /// decimal form of the number (920.25 gives 920.3), where C's printf rounds the binary value (920.2).
    static func fixed(_ v: Double, _ digits: Int) -> String {
        guard v.isFinite, var d = Decimal(string: "\(v)", locale: Locale(identifier: "en_US_POSIX")) else { return "\(v)" }
        var r = Decimal()
        NSDecimalRound(&r, &d, digits, .plain)
        var text = NSDecimalNumber(decimal: r).description(withLocale: Locale(identifier: "en_US_POSIX"))
        if digits > 0 {
            if !text.contains(".") { text += "." }
            let have = text.count - 1 - text.distance(from: text.startIndex, to: text.firstIndex(of: ".")!)
            text += String(repeating: "0", count: max(0, digits - have))
        }
        // Java keeps the sign of a negative number that rounds to zero: -0.04 is "-0.0".
        if v < 0, r == 0 { text = "-" + text }
        return text
    }

    private static func f(_ format: String, _ v: Double) -> String {
        switch format {
        case "%.6f": return fixed(v, 6)
        case "%.2f": return fixed(v, 2)
        default: return fixed(v, 1)
        }
    }
}
