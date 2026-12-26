import AudioToolbox
import CoreLocation
import Foundation
import Network
import Observation
import SwiftData
import TwistgripGroups
import TwistgripProtocol

/// This iPhone's side of a live group ride. Everything is offline first: positions go to a queue in the store, the
/// socket drains it when it can, and when the room comes back it says what it already has. The ride itself is recorded
/// as normal and uploaded afterwards, so nothing here can lose a ride. Mirrors Android's `GroupRide`.
@MainActor
@Observable
final class GroupRide {
    private static let tick: TimeInterval = 2
    /// The room sends a frame every 2 s; this long with nothing means the connection is dead.
    private static let silent: TimeInterval = 15
    private static let trailSpacingM = 100.0
    private static let fixFresh: TimeInterval = 10
    private static let fuelLowPct = 15
    private static let keepSessions: TimeInterval = 60 * 86_400

    private(set) var session: GroupSession?
    private(set) var connected = false
    private(set) var ended = false
    private(set) var riders: [LiveRider] = []
    private(set) var signals = SignalBook()
    /// False once a server from before signals has answered.
    private(set) var takesSignals = true

    /// The cockpit is on screen and shows signals itself, so they buzz without a notification on top of it.
    @ObservationIgnored var cockpitShowing = false

    @ObservationIgnored private let context: ModelContext
    @ObservationIgnored private let account: GroupAccount
    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let alerts: AlertCenter
    @ObservationIgnored private let network = NWPathMonitor()
    @ObservationIgnored private var runner: Task<Void, Never>?
    @ObservationIgnored private var sleeper: Task<Void, Never>?
    @ObservationIgnored private var socket: URLSessionWebSocketTask?
    @ObservationIgnored private var roster: [LiveFrames.Member] = []
    @ObservationIgnored private var rideAlerts = RideAlerts()
    @ObservationIgnored private var you: UInt8?
    @ObservationIgnored private var acked: UInt32 = 0
    @ObservationIgnored private var inFlight = false
    @ObservationIgnored private var heardAt = Date.distantPast
    @ObservationIgnored private var lastSeq = 0
    @ObservationIgnored private var lastTrail: (lat: Double, lon: Double)?
    @ObservationIgnored private var fix: (lat: Double, lon: Double, at: Date)?
    /// The last speed the bike gave, which outlives the link that gave it.
    @ObservationIgnored private var lastKmh = 0

    init(context: ModelContext, account: GroupAccount, bike: BikeModel, location: LocationKeeper, alerts: AlertCenter) {
        self.context = context
        self.account = account
        self.bike = bike
        self.alerts = alerts
        location.onFix = { [weak self] l in self?.onFix(l.coordinate.latitude, l.coordinate.longitude) }
        bike.addTelemetryListener { [weak self] t, _, live in
            guard let self, live else { return }
            self.lastKmh = t.value(Field.speedKmh) ?? 0
            // The demo bike's invented route is never shared, except to look at these screens in the simulator.
            if LaunchArgs.has("-demoInGroup"), let d = self.bike.demoLocation { self.onFix(d.lat, d.lon) }
        }
        network.pathUpdateHandler = { [weak self] path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in self?.retryNow() }
        }
        network.start(queue: .main)
    }

    // MARK: The rider's side

    var on: Bool { session != nil && !ended }

    /// This rider's own signal, while it stands.
    var mine: MySignal? { signals.mine.flatMap { $0.stands(.now) ? $0 : nil } }

    func rider(_ short: UInt8) -> LiveRider? { riders.first { $0.id == short } }

    /// The other riders' standing signals: calls for help first, then the newest.
    func standing(_ now: Date) -> [(name: String, signal: RiderSignal)] {
        signals.others.filter { $0.value.stands(now) }
            .map { (rider($0.key)?.name ?? "A rider", $0.value) }
            .sorted { ($0.1.kind == .help ? 1 : 0, $0.1.at) > ($1.1.kind == .help ? 1 : 0, $1.1.at) }
    }

    /// Starts feeding a ride the rider has already joined on the server.
    func begin(session id: String, groupID: String, title: String) {
        let old = Date.now.addingTimeInterval(-Self.keepSessions)
        try? context.delete(model: GroupSession.self, where: #Predicate { $0.joinedAt < old })
        let s = current().flatMap { $0.id == id ? $0 : nil } ?? {
            // One ride at a time: any other that was left open is over for this rider.
            for other in open() { other.leftAt = .now }
            let s = GroupSession(id: id, groupID: groupID, title: title, joinedAt: .now)
            context.insert(s)
            return s
        }()
        try? context.save()
        alerts.askOnce()
        run(s)
    }

    /// Picks a ride back up after iOS closed the app, or hurries a waiting reconnect.
    func resume() {
        guard account.exists, let s = current() else { return }
        if session?.id != s.id || runner == nil { run(s) } else { retryNow() }
    }

    /// The rider has left, or the ride is over: stop, and clear the queue.
    func finish() {
        stop()
        if let s = session { close(s) }
        session = nil
        riders = []
        signals = SignalBook()
        ended = false
        connected = false
    }

    /// With no connection it waits, and goes when the iPhone is back.
    func tell(_ kind: SignalKind) {
        guard on else { return }
        send(signals.tell(kind, id: .random(in: 1...UInt32.max), now: .now))
    }

    func takeBack() { send(signals.takeBack()) }

    // MARK: Sessions in the store

    private func open() -> [GroupSession] {
        (try? context.fetch(FetchDescriptor<GroupSession>(predicate: #Predicate { $0.leftAt == nil }, sortBy: [SortDescriptor(\.joinedAt, order: .reverse)]))) ?? []
    }

    private func current() -> GroupSession? { open().first }

    private func close(_ s: GroupSession) {
        if s.leftAt == nil { s.leftAt = .now }
        let id = s.id
        try? context.delete(model: TrailPoint.self, where: #Predicate { $0.session == id })
        try? context.save()
    }

    private func trail(_ session: String, after seq: UInt32) -> [TrailPoint] {
        let after = Int(seq)
        var d = FetchDescriptor<TrailPoint>(predicate: #Predicate { $0.session == session && $0.seq > after }, sortBy: [SortDescriptor(\.seq)])
        d.fetchLimit = LiveFrames.maxTrailBatch
        return (try? context.fetch(d)) ?? []
    }

    // MARK: The connection

    private enum End { case over, refused(Int), dropped }

    private func run(_ s: GroupSession) {
        stop()
        session = s
        connected = false
        ended = false
        riders = []
        roster = []
        signals = SignalBook()
        takesSignals = true
        rideAlerts = RideAlerts()
        acked = 0
        fix = nil
        let id = s.id
        var newest = FetchDescriptor<TrailPoint>(predicate: #Predicate { $0.session == id }, sortBy: [SortDescriptor(\.seq, order: .reverse)])
        newest.fetchLimit = 1
        let last = (try? context.fetch(newest))?.first
        lastSeq = last?.seq ?? 0
        lastTrail = last.map { ($0.lat, $0.lon) }
        runner = Task { [weak self] in
            await self?.connectLoop(id)
            if !Task.isCancelled { self?.runner = nil }
        }
    }

    private func stop() {
        runner?.cancel()
        runner = nil
        sleeper?.cancel()
        socket?.cancel()
        socket = nil
    }

    private func retryNow() { sleeper?.cancel() }

    private func connectLoop(_ id: String) async {
        var backoff = 1.0
        var renewed = false
        while !Task.isCancelled, let token = account.keys?.token, let url = URL(string: "\(account.base)/live/\(id)".replacing(/^http/, with: "ws")) {
            var r = URLRequest(url: url)
            r.timeoutInterval = 15
            r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            let ws = URLSession.shared.webSocketTask(with: r)
            socket = ws
            you = nil
            inFlight = false
            signals.connecting()
            ws.resume()
            let ticker = Task { [weak self] in await self?.ticker(ws) }
            let end = await listen(ws)
            ticker.cancel()
            ws.cancel()
            if Task.isCancelled { return }
            if you != nil { backoff = 1; renewed = false }
            socket = nil
            connected = false
            switch end {
            // Not riding any more, or the ride is over. Nothing to retry.
            case .over, .refused(403), .refused(404), .refused(409):
                ended = true
                if let session { close(session) }
                return
            // The session lapsed: a new one from the secret, then straight back in. Refused again with a fresh one
            // means something else is wrong.
            case .refused(401):
                if renewed { return }
                if (try? await account.renew()) != nil { renewed = true; continue }
                if !account.exists { return }
            default: break
            }
            // With jitter so a whole group doesn't return at once, but straight away when the network does.
            let wait = backoff / 2 + .random(in: 0...backoff / 2)
            let nap = Task<Void, Never> { try? await Task.sleep(for: .seconds(wait)) }
            sleeper = nap
            await nap.value
            backoff = min(backoff * 2, 30)
        }
    }

    private func listen(_ ws: URLSessionWebSocketTask) async -> End {
        heardAt = .now
        while true {
            do {
                guard case .data(let d) = try await ws.receive(), ws === socket else { continue }
                heardAt = .now
                if let m = LiveFrames.read(d), !handle(m) { return .over }
            } catch {
                if ws === socket, let code = (ws.response as? HTTPURLResponse)?.statusCode, code != 101 { return .refused(code) }
                return .dropped
            }
        }
    }

    /// False when the ride is over.
    private func handle(_ m: LiveFrames.Message) -> Bool {
        switch m {
        case .welcome(let a, let short):
            you = short
            acked = a
            inFlight = false
            connected = true
            pump()
        case .ack(let seq):
            acked = seq
            inFlight = false
            pump()
        case .roster(let r): roster = r
        case .room(let places): show(places)
        case .signals(let upto, let list):
            let (frames, fresh) = signals.heard(upto: upto, list, me: you, name: { s in roster.first { $0.short == s }?.name }, now: .now)
            send(frames)
            takesSignals = true
            guard !fresh.isEmpty else { break }
            if cockpitShowing { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
            else { for n in fresh { alerts.group("\(n.name) \(n.kind.says)", id: "signal-\(n.id)") } }
        case .ended: return false
        }
        return true
    }

    private func show(_ places: [LiveFrames.Place]) {
        riders = places.compactMap { p in roster.first { $0.short == p.short }.map { LiveRider($0, p, me: p.short == you) } }
        // The room sends its signals before its first room frame, so none by now means it's from before signals.
        takesSignals = signals.ready
        if let say = rideAlerts.onRoom(riders, now: .now) { alerts.group(say, id: "ride") }
    }

    // MARK: Sending

    private func ticker(_ ws: URLSessionWebSocketTask) async {
        while true {
            try? await Task.sleep(for: .seconds(Self.tick))
            guard !Task.isCancelled, ws === socket else { return }
            signals.expire(.now)
            if Date.now.timeIntervalSince(heardAt) > Self.silent { ws.cancel(); return }
            sendState()
        }
    }

    private func sendState() {
        guard you != nil else { return }
        defer { pump() }
        let live = bike.isLive()
        // Not knowing is not standing still: say nothing, and the others see "No signal", as when the iPhone drops out.
        if !live, lastKmh > 0 { return }
        let t = bike.telemetry
        let kmh = live ? t.value(Field.speedKmh) ?? 0 : 0
        let running = live && (t.value(Field.rpm) ?? 0) > 0
        let status: LiveFrames.Status = !running ? .engineOff : kmh >= 3 ? .moving : .stopped
        // A position only once the queue is empty: the line needs them in order.
        let caughtUp = !inFlight && Int(acked) >= lastSeq
        let here = fix.flatMap { caughtUp && Date.now.timeIntervalSince($0.at) < Self.fixFresh ? (lat: $0.lat, lon: $0.lon) : nil }
        send([LiveFrames.state(speedKmh: kmh, status: status, fuelLow: bike.fuel.pct.map { $0 <= Self.fuelLowPct } ?? false, fix: here)])
    }

    /// A position from the ride's GPS, which runs only while a ride records.
    private func onFix(_ lat: Double, _ lon: Double) {
        guard on, let session else { return }
        fix = (lat, lon, .now)
        if let l = lastTrail, hypot((lat - l.lat) * 110_540, (lon - l.lon) * 111_320 * cos(lat * .pi / 180)) < Self.trailSpacingM { return }
        lastTrail = (lat, lon)
        lastSeq += 1
        context.insert(TrailPoint(session: session.id, seq: lastSeq, lat: lat, lon: lon))
        try? context.save()
        pump()
    }

    /// Sends the next batch of the queue, one frame at a time, each after the last was acknowledged.
    private func pump() {
        guard let session, you != nil, !inFlight, Int(acked) < lastSeq else { return }
        let points = trail(session.id, after: acked)
        guard !points.isEmpty else { return }
        inFlight = true
        send([LiveFrames.trail(points.map { .init(seq: UInt32($0.seq), lat: $0.lat, lon: $0.lon) })])
    }

    /// A failed send needs no handling here: the connection is gone, and `listen` finds out.
    private func send(_ frames: [Data]) {
        for f in frames { socket?.send(.data(f)) { _ in } }
    }
}
