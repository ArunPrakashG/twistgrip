import CoreLocation
import Foundation
import Observation
import TwistgripProtocol
import TwistgripRides

/// One opened route file: what the list says about it without reading it again.
struct RouteFile: Codable, Identifiable, Hashable, Sendable {
    let id: Int64
    let name: String
    let km: Double
    let turns: Int
}

/// The route files the rider has opened, copied into the app's own storage so that they open again offline. Out of the
/// phone's backup, as on Android.
actor RouteShelf {
    /// Older ones make room for new ones.
    private static let keep = 20
    private let dir: URL
    private var index: URL { dir.appending(path: "index.json") }
    private func file(_ id: Int64) -> URL { dir.appending(path: "\(id).gpx") }

    init(dir: URL) { self.dir = dir }

    /// Newest first.
    func list() -> [RouteFile] {
        (try? Data(contentsOf: index)).flatMap { try? JSONDecoder().decode([RouteFile].self, from: $0) } ?? []
    }

    private func save(_ files: [RouteFile]) throws { try JSONEncoder().encode(files).write(to: index, options: .atomic) }

    /// Reads and keeps a file from another app, and says which it became. `following` is never dropped to make room.
    func open(_ url: URL, following: Int64?) throws -> RouteFile {
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped { url.stopAccessingSecurityScopedResource() }
            // iOS puts its copy of a file from another app here, and leaves it for the app to clear.
            if url.deletingLastPathComponent().lastPathComponent == "Inbox", url.path.hasPrefix(URL.documentsDirectory.path) { try? FileManager.default.removeItem(at: url) }
        }
        // Its size first, so that a film picked by mistake isn't read into memory.
        guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize else { throw GpxProblem("Twistgrip couldn't open this file.") }
        if size > Gpx.maxBytes { throw GpxProblem("This file is too big. Twistgrip opens files up to 20 MB.") }
        guard let data = try? Data(contentsOf: url) else { throw GpxProblem("Twistgrip couldn't open this file.") }
        return try keep(data, Gpx.read(data, fallbackName: url.deletingPathExtension().lastPathComponent), following)
    }

    func keep(_ data: Data, _ route: PlannedRoute, _ following: Int64?) throws -> RouteFile {
        do {
            var to = dir
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try to.setResourceValues(values)
            let old = list()
            // The same file opened twice is one entry, back at the top.
            let same = old.first { f in
                (try? file(f.id).resourceValues(forKeys: [.fileSizeKey]).fileSize) == data.count && (try? Data(contentsOf: file(f.id))) == data
            }
            let id = same?.id ?? max(Int64(Date.now.timeIntervalSince1970 * 1000), (old.map(\.id).max() ?? 0) + 1)
            if same == nil { try data.write(to: file(id), options: .atomic) }
            let entry = RouteFile(id: id, name: route.name, km: route.lengthM / 1000, turns: route.turns.count)
            let all = [entry] + old.filter { $0.id != id }
            let kept = all.enumerated().filter { $0.offset < Self.keep || $0.element.id == following }.map(\.element)
            try save(kept)
            for f in all where !kept.contains(f) { try? FileManager.default.removeItem(at: file(f.id)) }
            return entry
        } catch {
            throw GpxProblem("Twistgrip couldn't keep this file. Your phone may be out of space.")
        }
    }

    /// Nil when it was removed since.
    func read(_ id: Int64) -> PlannedRoute? {
        guard let f = list().first(where: { $0.id == id }), let data = try? Data(contentsOf: file(id)) else { return nil }
        return try? Gpx.read(data, fallbackName: f.name)
    }

    func remove(_ id: Int64) {
        try? save(list().filter { $0.id != id })
        try? FileManager.default.removeItem(at: file(id))
    }
}

/// Follows one route file during a ride, by Android's rules. It only listens to positions that the ride being recorded
/// already reads, so it never turns the GPS on itself.
@MainActor
@Observable
final class PlannedRide {
    struct Following { let id: Int64; let reversed: Bool; let route: PlannedRoute }

    private static let lostAfter: Duration = .seconds(10)
    /// Followed yesterday and forgotten: don't start giving turns for it today.
    private static let forgetAfter: TimeInterval = 18 * 3600
    private static let idKey = "planned_route_id", reversedKey = "planned_route_reversed", sinceKey = "planned_route_since"

    private(set) var files: [RouteFile] = []
    private(set) var following: Following?
    private(set) var now = RouteNow.waiting
    /// What the bike's display is told now; nil when there is no turn to show, or that is switched off.
    private(set) var step: TurnStep?
    /// Off until the rider turns it on: nobody has seen it work on a bike yet.
    var turnsOnBike = UserDefaults.standard.bool(forKey: Prefs.turnsOnBike) {
        didSet {
            UserDefaults.standard.set(turnsOnBike, forKey: Prefs.turnsOnBike)
            tellBike()
        }
    }
    /// A file another app handed over, until the page has read it.
    var incoming: URL?

    @ObservationIgnored private let shelf: RouteShelf
    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let recorder: Recorder
    @ObservationIgnored private let remembers = !LaunchArgs.has("-uiPreview")
    @ObservationIgnored private var follower: RouteFollower?
    @ObservationIgnored private var lost: Task<Void, Never>?
    @ObservationIgnored private var demoAt = Date.distantPast

    init(bike: BikeModel, recorder: Recorder, location: LocationKeeper) {
        self.bike = bike
        self.recorder = recorder
        let dir = remembers ? URL.applicationSupportDirectory : URL.temporaryDirectory
        shelf = RouteShelf(dir: dir.appending(path: "planned-routes"))
        location.addFixListener { [weak self] l in self?.place(l.coordinate.latitude, l.coordinate.longitude, l.horizontalAccuracy) }
        // The demo bike has invented positions, for a look at how this works.
        bike.addTelemetryListener { [weak self] _, now, _ in
            guard let self, self.follower != nil, self.recorder.current != nil, self.bike.source == .demo,
                  now.timeIntervalSince(self.demoAt) >= 1, let d = self.bike.demoLocation else { return }
            self.demoAt = now
            self.place(d.lat, d.lon, 8)
        }
        Task {
            #if DEBUG
            if !remembers { await preview() }
            #endif
            files = await shelf.list()
            await pickUp()
        }
    }

    // MARK: Files

    func open(_ url: URL) async throws -> RouteFile {
        let f = try await shelf.open(url, following: following?.id)
        files = await shelf.list()
        return f
    }

    func read(_ id: Int64) async -> PlannedRoute? { await shelf.read(id) }

    func remove(_ id: Int64) async {
        if following?.id == id { stop() }
        await shelf.remove(id)
        files = await shelf.list()
    }

    // MARK: Following

    func follow(_ id: Int64, _ route: PlannedRoute, reversed: Bool) {
        begin(.init(id: id, reversed: reversed, route: reversed ? route.reversed() : route))
        guard remembers else { return }
        let d = UserDefaults.standard
        d.set(id, forKey: Self.idKey)
        d.set(reversed, forKey: Self.reversedKey)
        d.set(Date.now, forKey: Self.sinceKey)
    }

    func stop() {
        forget()
        lost?.cancel()
        (following, follower, now) = (nil, nil, .waiting)
        tellBike()
    }

    /// The demo bike's turns are for the phone only, whatever is connected.
    private func tellBike() {
        let s = turnsOnBike && bike.profile.clusterFeatures ? following.flatMap { TurnStep(now, on: $0.route) } : nil
        if s != step { step = s }
        bike.ble.showTurn(bike.source == .bike ? s?.frame : nil)
    }

    /// Goes on with the route a ride was following when the app was last closed.
    private func pickUp() async {
        let d = UserDefaults.standard
        guard remembers, following == nil, let id = d.object(forKey: Self.idKey) as? Int64, let since = d.object(forKey: Self.sinceKey) as? Date else { return }
        guard Date.now.timeIntervalSince(since) < Self.forgetAfter, let route = await shelf.read(id) else { return forget() }
        guard following == nil else { return }
        let reversed = d.bool(forKey: Self.reversedKey)
        begin(.init(id: id, reversed: reversed, route: reversed ? route.reversed() : route))
    }

    private func begin(_ f: Following) {
        lost?.cancel()
        (following, follower, now) = (f, RouteFollower(f.route), .waiting)
        tellBike()
    }

    private func forget() { [Self.idKey, Self.reversedKey, Self.sinceKey].forEach(UserDefaults.standard.removeObject) }

    private func place(_ lat: Double, _ lon: Double, _ accuracy: Double) {
        guard follower?.place(lat, lon, accuracyM: accuracy) == true, let n = follower?.now else { return }
        if n != now { now = n }
        tellBike()
        lost?.cancel()
        if case .arrived = n { return forget() }
        lost = Task { [weak self] in
            while true {
                try? await Task.sleep(for: Self.lostAfter)
                guard !Task.isCancelled, let self else { return }
                // iOS sends no position for a bike that hasn't moved 5 metres, so one that is standing hasn't lost it.
                if self.recorder.current != nil, self.bike.isLive(), self.bike.telemetry.value(Field.speedKmh) == 0 { continue }
                self.follower?.lost()
                if let n = self.follower?.now { self.now = n }
                self.tellBike()
                return
            }
        }
    }

    // MARK: For looking at the screens

    #if DEBUG
    /// Made-up files along the demo bike's invented loop. `-previewFollow turns|line|off|nofix|arrived|waiting` starts on one.
    private func preview() async {
        try? FileManager.default.removeItem(at: URL.temporaryDirectory.appending(path: "planned-routes"))
        guard LaunchArgs.has("-previewRoutes") || LaunchArgs.has("-previewFollow") else { return }
        func made(_ name: String, _ turns: [(Double, String)]) -> Data {
            func at(_ tag: String, _ m: Double, _ inside: String) -> String {
                let p = DemoRoute.at(m)
                return "<\(tag) lat=\"\(p.lat)\" lon=\"\(p.lon)\">\(inside)</\(tag)>"
            }
            let line = stride(from: 0.0, through: DemoRoute.lengthM - 1_000, by: 20).map { at("trkpt", $0, "") }.joined()
            let rte = turns.map { at("rtept", $0.0, "<extensions><turn>\($0.1)</turn></extensions>") }.joined()
            return Data("<gpx><rte>\(rte)</rte><trk><name>\(name)</name><trkseg>\(line)</trkseg></trk></gpx>".utf8)
        }
        let line = made("Sunday breakfast", []), loop = made("Ghat loop", [(400, "TL"), (1_000, "TSLR"), (1_900, "RNDB2"), (2_700, "TSHR"), (3_600, "TL")])
        guard let a = try? Gpx.read(line, fallbackName: ""), let b = try? Gpx.read(loop, fallbackName: ""),
              let first = try? await shelf.keep(line, a, nil), let second = try? await shelf.keep(loop, b, nil) else { return }
        guard let how = LaunchArgs.value("-previewFollow") else { return }
        how == "line" ? follow(first.id, a, reversed: false) : follow(second.id, b, reversed: false)
        func ride(_ m: Double, north: Double = 0) {
            let p = DemoRoute.at(m)
            place(p.lat + north / 111_320, p.lon, 8)
        }
        switch how {
        case "off": [700, 760].forEach { ride($0) }; [780, 800].forEach { ride($0, north: 340) }
        case "nofix": [700, 760].forEach { ride($0) }; follower?.lost(); now = follower?.now ?? .waiting; tellBike(); lost?.cancel()
        case "arrived": [3_900, 4_100, DemoRoute.lengthM - 1_005].forEach { ride($0) }
        case "waiting": break
        default: [700, 760].forEach { ride($0) }
        }
        if how != "ride" { follower = nil; lost?.cancel() }
    }
    #endif
}
