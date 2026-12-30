import Foundation
import Observation
import SwiftData
import TwistgripRides
import UserNotifications

/// Says at switch-on when rain is likely in the next few hours, by Android's rules. Off until the rider turns it on,
/// because it sends something: the end of the last ride, rounded to about 10 km, goes to Open-Meteo and the forecast
/// comes back. No name, account or bike goes with it, and the location is never read for it. At most one question an hour.
@MainActor
@Observable
final class RainCheck {
    /// Why the latest check brought nothing.
    enum Miss: String, Codable { case noInternet, noAnswer, noArea }

    /// `forecast` is the last one that came; `miss` is set when a check at `missAt`, after it, brought none.
    struct Last: Codable, Equatable {
        var forecast: RainForecast?
        var miss: Miss?
        var missAt: Date?
        /// When the service was last asked.
        var asked: Date?
    }

    static let pref = "rain_check"
    private static let notice = "rain"
    /// In the caches, so it stays out of the phone's backup: a forecast is worth nothing on another phone.
    private static let file = URL.cachesDirectory.appending(path: "rain.json")
    /// Nothing about the phone or the app goes along: no cookies, no language.
    private static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.httpAdditionalHeaders = ["User-Agent": "app", "Accept-Language": "en"]
        c.timeoutIntervalForRequest = 10
        c.timeoutIntervalForResource = 20
        return URLSession(configuration: c)
    }()

    private(set) var last = Last()
    private(set) var on = UserDefaults.standard.bool(forKey: RainCheck.pref)
    @ObservationIgnored private var asking: Task<Void, Never>?
    @ObservationIgnored private let context: ModelContext
    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let recorder: Recorder
    /// A preview keeps nothing on the phone.
    @ObservationIgnored private let keeps = !LaunchArgs.has("-uiPreview")

    init(context: ModelContext, bike: BikeModel, recorder: Recorder) {
        self.context = context
        self.bike = bike
        self.recorder = recorder
        if keeps, on, let d = try? Data(contentsOf: Self.file), let l = try? JSONDecoder().decode(Last.self, from: d) { last = l }
        if headsUp(at: .now) == nil { clearNotice() }
        bike.onSwitchOn = { [weak self] in self?.switchedOn() }
        #if DEBUG
        if let w = LaunchArgs.value("-previewRain") { preview(w) }
        #endif
    }

    func set(_ on: Bool) {
        self.on = on
        UserDefaults.standard.set(on, forKey: Self.pref)
        guard !on else { return }
        asking?.cancel()
        asking = nil
        last = Last()
        try? FileManager.default.removeItem(at: Self.file)
        clearNotice()
    }

    /// The forecast to show: rain is likely in it, and it is less than an hour old.
    func headsUp(at now: Date) -> RainForecast? {
        guard on, last.miss == nil, let f = last.forecast, f.rain != nil, f.fresh(at: now) else { return nil }
        return f
    }

    /// "Rain likely from 5 PM".
    static func title(_ f: RainForecast) -> String {
        guard let r = f.rain else { return "" }
        return r.start <= f.at ? "Rain likely now" : "Rain likely from \(hour(r.start))"
    }

    /// "70% · around where your last ride ended".
    static func whereText(_ f: RainForecast) -> String { "\(f.rain?.pct ?? 0)% · around where your last ride ended" }

    /// "5 PM", or "5:30 PM" where the service's hours don't start on the phone's.
    static func hour(_ d: Date) -> String {
        let c = Calendar.current.dateComponents([.hour, .minute], from: d)
        let h = c.hour ?? 0, m = c.minute ?? 0
        return m == 0 && !Hour.twentyFour ? Hour.name(h) : Hour.minute(h * 60 + m)
    }

    // MARK: Asking

    /// The rider's own bike was switched on.
    private func switchedOn() {
        let now = Date.now
        guard on, asking == nil else { return }
        if let asked = last.asked, (0..<RainForecast.hourS).contains(now.timeIntervalSince(asked)) { return }
        asking = Task { [weak self] in
            await self?.check(now)
            if !Task.isCancelled { self?.asking = nil }
        }
    }

    private func check(_ now: Date) async {
        var service = "https://api.open-meteo.com"
        #if DEBUG
        service = LaunchArgs.value("-rainService") ?? service
        #endif
        guard let end = lastEnd(), let url = RainForecast.question(lat: end.lat, lon: end.lon, service: service) else { return missed(.noArea, now) }
        // Noted before asking, so a crash or a flat battery can't turn into asking again and again.
        let before = last.asked
        last.asked = now
        save()
        do {
            let (data, answer) = try await Self.session.data(from: url)
            // Turned off while the answer was on its way: it is dropped.
            guard !Task.isCancelled, on else { return }
            guard (answer as? HTTPURLResponse)?.statusCode == 200, let f = RainForecast(answer: data, at: now) else { return missed(.noAnswer, now) }
            last = Last(forecast: f, asked: now)
            save()
            if f.rain != nil { tell(f) }
        } catch {
            guard !Task.isCancelled, on else { return }
            // These never reached the service, so the next switch-on may ask.
            let offline: Set<URLError.Code> = [.notConnectedToInternet, .cannotFindHost, .cannotConnectToHost, .dnsLookupFailed, .dataNotAllowed,
                                               .internationalRoamingOff]
            let unreached = (error as? URLError).map { offline.contains($0.code) } ?? false
            if unreached { last.asked = before }
            missed(unreached ? .noInternet : .noAnswer, now)
        }
    }

    private func missed(_ why: Miss, _ now: Date) {
        last.miss = why
        last.missAt = now
        save()
        clearNotice()
    }

    /// Where the bike's own last ride has its last position. An older ride's would be the wrong place.
    private func lastEnd() -> (lat: Double, lon: Double)? {
        var latest = FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])
        latest.fetchLimit = 60
        let ride = ((try? context.fetch(latest)) ?? []).first { $0 !== recorder.current && !$0.demo && bike.bikes.own($0.bikeKey) }
        guard let s = ride?.samples.filter({ $0.lat != nil && $0.lon != nil }).max(by: { $0.t < $1.t }), let lat = s.lat, let lon = s.lon else { return nil }
        return (lat, lon)
    }

    private func save() {
        guard keeps, let d = try? JSONEncoder().encode(last) else { return }
        try? d.write(to: Self.file, options: .atomic)
    }

    // MARK: The notification

    /// Without a sound, and gone when the forecast is too old to go by.
    private func tell(_ f: RainForecast) {
        let c = UNMutableNotificationContent()
        c.title = Self.title(f)
        c.body = Self.whereText(f)
        c.interruptionLevel = .passive
        c.categoryIdentifier = Self.notice
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.notice, content: c, trigger: nil))
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(RainForecast.hourS))
            if self?.headsUp(at: .now) == nil { self?.clearNotice() }
        }
    }

    private func clearNotice() { UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.notice]) }

    #if DEBUG
    /// `-previewRain likely|dry|offline|noarea|new`, to look at in the simulator.
    private func preview(_ what: String) {
        on = true
        guard what != "new" else { return }
        let now = Date.now, first = Calendar.current.dateInterval(of: .hour, for: now)!.start
        let chances: [Int?] = what == "likely" ? [10, 20, 40, 70, nil, 60] : [0, 10, 20, 10, 0, 0]
        let f = RainForecast(at: now, hours: chances.enumerated().map { .init(start: first.addingTimeInterval(Double($0.offset) * 3600), pct: $0.element) })
        last = Last(forecast: what == "noarea" ? nil : f, asked: now)
        if what == "offline" { last.miss = .noInternet; last.missAt = now }
        if what == "noarea" { last.miss = .noArea; last.missAt = now }
    }
    #endif
}
