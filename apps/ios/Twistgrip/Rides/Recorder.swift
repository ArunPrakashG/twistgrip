import Foundation
import Observation
import SwiftData
import TwistgripProtocol
import TwistgripRides

/// Records rides from whichever source is live, the bike or the demo bike. Mirrors the Android `Recorder`:
/// a ride starts when the bike moves and ends after 2 minutes standing still with the engine off, 30 s without frames,
/// or when the source goes away. One that starts where the last ended, within the break the rider allows, carries it on.
/// Every frame goes to its `RideCounts`; one sample a second goes to the store. Rides too short to matter are dropped.
@MainActor
@Observable
final class Recorder {
    static let idleEnd: TimeInterval = 120
    static let silentEnd: TimeInterval = 30
    static let sampleEvery: TimeInterval = 1

    private(set) var current: Ride?
    /// Every ride but the one being recorded, oldest first. Lists read this and not a `@Query`, which would draw them
    /// again with every frame, because the ride being recorded changes ten times a second.
    private(set) var finished: [Ride] = []
    /// Called when a ride ends, with the ride, or nil when it was too short to keep.
    private var finishedListeners: [(Ride?) -> Void] = []
    func addFinishedListener(_ f: @escaping (Ride?) -> Void) { finishedListeners.append(f) }
    /// Whether to keep a ride that is too short for the logbook. Set by the crash check.
    var keepsShort: ((Ride) -> Bool)?
    private let context: ModelContext
    private let bike: BikeModel
    private let location: LocationKeeper
    private var lastSampleAt: Date?
    /// When the bike last moved or its engine last ran.
    private var lastActiveAt: Date?
    private var lastFrameAt: Date?
    private var lastOdo: Int?
    private var counts = RideCounts()
    /// The legs before the break this ride was carried on after, with its distance and shifts up to there.
    private var before: (legs: [RideLeg], km: Double, shifts: Int) = ([], 0, 0)
    /// When the ride was carried on, in seconds from its start.
    private var resumedAt = 0.0
    /// The highest speed since the ride started or was carried on.
    private var legTopKmh = 0
    private var watchdog: Timer?

    init(context: ModelContext, bike: BikeModel, location: LocationKeeper) {
        self.context = context
        self.bike = bike
        self.location = location
        bike.addTelemetryListener { [weak self] t, now, live in self?.onTelemetry(t, now, live) }
        bike.onSourceEnded = { [weak self] in self?.finish() }
        reread()
        watchdog = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, self.current != nil, let last = self.lastFrameAt else { return }
                if Date().timeIntervalSince(last) > Self.silentEnd { self.finish() }
            }
        }
    }

    var recording: Bool { current != nil }

    /// Reads the finished rides again. Call it after adding or deleting one anywhere else.
    func reread() {
        let all = (try? context.fetch(FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start)]))) ?? []
        finished = all.filter { $0 !== current }
    }

    private func onTelemetry(_ t: Telemetry, _ now: Date, _ live: Bool) {
        lastFrameAt = now
        let speed = t.value(Field.speedKmh) ?? 0
        if speed > 0 || (t.value(Field.rpm) ?? 0) > 0 { lastActiveAt = now }

        if current == nil {
            guard speed > 0 else { return }
            if let prev = resumable(t, now) { resume(prev, t, now) } else { begin(t, now) }
            lastOdo = t.value(Field.odoDeciKm)
            lastSampleAt = nil
            if bike.source == .bike { location.start() }
        }
        guard let r = current else { return }

        if let active = lastActiveAt, now.timeIntervalSince(active) > Self.idleEnd {
            finish()
            return
        }

        // Distance from the odometer, the bike's own count.
        if let odo = t.value(Field.odoDeciKm) {
            if let prev = lastOdo, odo > prev, odo - prev < 50 { r.distanceKm += Double(odo - prev) / 10 }
            lastOdo = odo
        }
        counts.push(t, live: live, atMs: Int64(now.timeIntervalSince1970 * 1000))
        r.topSpeedKmh = counts.topKmh
        r.maxRpm = counts.maxRpm
        legTopKmh = max(legTopKmh, counts.kmh ?? 0)
        if let fuel = bike.fuel.pct { r.endFuelPct = fuel }
        if counts.shifts.count != r.upshifts {
            r.upshifts = counts.shifts.count
            r.shifts = counts.shifts
        }
        r.end = now

        if lastSampleAt.map({ now.timeIntervalSince($0) >= Self.sampleEvery }) ?? true {
            lastSampleAt = now
            var lat: Double?, lon: Double?, alt: Double?
            if bike.source == .demo, let d = bike.demoLocation {
                (lat, lon) = (d.lat, d.lon)
            } else if let l = location.last, now.timeIntervalSince(l.timestamp) < 5 {
                (lat, lon) = (l.coordinate.latitude, l.coordinate.longitude)
                // A negative vertical accuracy means iOS has no altitude for this fix.
                if l.verticalAccuracy >= 0 { alt = l.altitude }
            }
            let s = RideSample(t: now.timeIntervalSince(r.start), speedKmh: counts.kmh ?? speed, rpm: counts.rpm ?? t.value(Field.rpm) ?? 0,
                               gear: t.gear ?? 0, throttlePct: t.value(Field.throttlePct) ?? 0, lat: lat, lon: lon)
            s.fill(from: t, braked: counts.braked())
            s.altM = alt
            s.ride = r
            context.insert(s)
            if r.samples.count % 10 == 0 {
                noteLegs(r)
                try? context.save()
            }
        }
    }

    private func begin(_ t: Telemetry, _ now: Date) {
        let r = Ride(start: now, demo: demo, startOdoDeciKm: t.value(Field.odoDeciKm), startFuelPct: bike.fuel.pct)
        r.shifts = []
        if !r.demo { r.bikeKey = bike.bikes.active?.key }
        context.insert(r)
        current = r
        counts = RideCounts()
        before = ([], 0, 0)
        legTopKmh = 0
    }

    private var demo: Bool { bike.source == .demo && !LaunchArgs.has("-demoInGroup") }

    // MARK: Carrying on after a break

    /// The ride this one carries on: the bike moved off again from a short stop, or the link dropped while it was riding.
    private func resumable(_ t: Telemetry, _ now: Date) -> Ride? {
        let window = (UserDefaults.standard.object(forKey: Prefs.joinStopMin) as? Int ?? RideLegs.usualWindow) * 60
        guard window > 0 else { return nil }
        var latest = FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])
        latest.fetchLimit = 1
        // One without its shifts is from a version that didn't keep them, and can't be added to.
        guard let prev = try? context.fetch(latest).first, prev.demo == demo, prev.shifts != nil,
              demo || prev.bikeKey == bike.bikes.active?.key, let last = lastSample(of: prev),
              RideLegs.continues(gapS: now.timeIntervalSince(prev.end), windowS: Double(window), lastKmh: last.speedKmh, lastOdoKm: last.odoKm,
                                 odoKm: t.value(Field.odoDeciKm).map { Double($0) / 10 }),
              // What was ridden with a group goes to that group, so it never shares a ride with what wasn't.
              groupRide(at: prev.end) == groupRide(at: now) else { return nil }
        return prev
    }

    /// Reopens `r`, so what follows goes on the same ride.
    private func resume(_ r: Ride, _ t: Telemetry, _ now: Date) {
        var legs = r.legs.isEmpty ? [r.asLeg] : r.legs
        let last = lastSample(of: r), odo = t.value(Field.odoDeciKm).map { Double($0) / 10 }
        legs[legs.count - 1].unheardKm = RideLegs.unheardKm(gapS: now.timeIntervalSince(r.end), lastKmh: last?.speedKmh ?? 0, lastOdoKm: last?.odoKm, odoKm: odo)
        before = (legs, r.distanceKm, r.upshifts)
        if let a = last?.odoKm, let odo { r.distanceKm += max(0, odo - a) }
        counts = RideCounts(topKmh: r.topSpeedKmh, maxRpm: r.maxRpm ?? 0, shifts: r.shifts ?? [])
        legTopKmh = 0
        resumedAt = now.timeIntervalSince(r.start)
        r.end = now
        if r.uploadID != nil { r.rev += 1 }
        r.uploadedAt = nil
        current = r
        reread()
        noteLegs(r)
        RidePlaces.shared.refresh()
    }

    /// Keeps the legs up to now with the ride, so they are there even if iOS closes the app on the way.
    private func noteLegs(_ r: Ride) {
        guard !before.legs.isEmpty else { return }
        let from = resumedAt
        r.legs = before.legs + [RideLeg(fromS: from, toS: max(from, r.end.timeIntervalSince(r.start)), km: max(0, r.distanceKm - before.km),
                                        topKmh: legTopKmh, upshifts: max(0, r.upshifts - before.shifts))]
    }

    private func lastSample(of ride: Ride) -> RideSample? {
        let id = ride.persistentModelID
        var d = FetchDescriptor<RideSample>(predicate: #Predicate { $0.ride?.persistentModelID == id }, sortBy: [SortDescriptor(\.t, order: .reverse)])
        d.fetchLimit = 1
        return try? context.fetch(d).first
    }

    /// The group ride the rider was in at that time.
    private func groupRide(at: Date) -> String? {
        ((try? context.fetch(FetchDescriptor<GroupSession>())) ?? []).first { $0.joinedAt <= at && ($0.leftAt ?? .distantFuture) >= at }?.id
    }

    /// End the ride in progress, keeping it only if it was long enough.
    func finish() {
        location.stop()
        guard let r = current else { return }
        current = nil
        lastActiveAt = nil
        // Trim the standing-still tail so the duration is riding time plus stops, not the wait for the timeout.
        if let moving = r.sortedSamples.last(where: { $0.speedKmh > 0 }) {
            r.end = r.start.addingTimeInterval(moving.t + 1)
        }
        noteLegs(r)
        let keep = !before.legs.isEmpty || r.duration >= Ride.minDuration && r.distanceKm >= Ride.minDistanceKm || keepsShort?(r) == true
        before = ([], 0, 0)
        if !keep { context.delete(r) }
        try? context.save()
        reread()
        for f in finishedListeners { f(keep ? r : nil) }
    }
}
