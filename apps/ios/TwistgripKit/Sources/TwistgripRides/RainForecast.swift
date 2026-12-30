import Foundation

/// The chance of rain over the next six hours, from Open-Meteo, by the rules of Android's `RainCheck`.
public struct RainForecast: Codable, Equatable, Sendable {
    /// The hour from `start`; `pct` is nil when the service gave no chance for it.
    public struct Hour: Codable, Equatable, Sendable {
        public let start: Date
        public let pct: Int?
        public init(start: Date, pct: Int?) { self.start = start; self.pct = pct }
    }

    /// From this chance on, in percent, rain counts as likely.
    public static let likely = 50
    public static let hourS = 3600.0
    static let count = 6

    public let at: Date
    public let hours: [Hour]
    public init(at: Date, hours: [Hour]) { self.at = at; self.hours = hours }

    /// The first hour rain is likely in, or nil.
    public var rain: Hour? { hours.first { ($0.pct ?? 0) >= Self.likely } }

    /// Too old to go by after an hour.
    public func fresh(at now: Date) -> Bool { (0..<Self.hourS).contains(now.timeIntervalSince(at)) }

    /// To 0.1 of a degree, about 10 km, whatever the phone's own way of writing numbers.
    public static func rough(_ degrees: Double) -> String { String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), degrees) }

    /// The question for the area around a place. Nothing in it but the rounded place.
    public static func question(lat: Double, lon: Double, service: String = "https://api.open-meteo.com") -> URL? {
        URL(string: "\(service)/v1/forecast?latitude=\(rough(lat))&longitude=\(rough(lon))"
            + "&hourly=precipitation_probability&forecast_hours=\(count + 1)&timeformat=unixtime&timezone=auto")
    }

    /// The six hours from `now`, or nil when the answer can't be read. Each value is for the hour before its time.
    public init?(answer: Data, at now: Date) {
        struct Answer: Decodable {
            struct Hourly: Decodable { let time: [Double]; let precipitation_probability: [Double?] }
            let hourly: Hourly
        }
        guard let a = try? JSONDecoder().decode(Answer.self, from: answer).hourly, a.time.count == a.precipitation_probability.count else { return nil }
        let all = zip(a.time, a.precipitation_probability).map { t, p in
            Hour(start: Date(timeIntervalSince1970: t - Self.hourS), pct: p.map { Int(min(100, max(0, $0)).rounded()) })
        }
        let next = Array(all.filter { $0.start.addingTimeInterval(Self.hourS) > now }.prefix(Self.count))
        guard next.contains(where: { $0.pct != nil }) else { return nil }
        self.init(at: now, hours: next)
    }
}
