import Foundation
import Observation
import SwiftData
import TwistgripProtocol
import TwistgripRides

/// Records rides from whichever source is live, the bike or the demo bike. Mirrors the Android `Recorder`:
/// a ride starts when the bike moves and ends after 2 minutes standing still with the engine off, 30 s without frames,
/// or when the source goes away. Every frame goes to its `RideCounts`; one sample a second goes to the store. Rides
/// too short to matter are dropped.
@MainActor
@Observable
final class Recorder {
    static let idleEnd: TimeInterval = 120
    static let silentEnd: TimeInterval = 30
    static let sampleEvery: TimeInterval = 1

    private(set) var current: Ride?
    /// Called when a ride ends, with the ride, or nil when it was too short to keep.
    private var finishedListeners: [(Ride?) -> Void] = []
    func addFinishedListener(_ f: @escaping (Ride?) -> Void) { finishedListeners.append(f) }
    private let context: ModelContext
    private let bike: BikeModel
    private let location: LocationKeeper
    private var lastSampleAt: Date?
    /// When the bike last moved or its engine last ran.
    private var lastActiveAt: Date?
    private var lastFrameAt: Date?
    private var lastOdo: Int?
    private var counts = RideCounts()
    private var watchdog: Timer?

    init(context: ModelContext, bike: BikeModel, location: LocationKeeper) {
        self.context = context
        self.bike = bike
        self.location = location
        bike.addTelemetryListener { [weak self] t, now, live in self?.onTelemetry(t, now, live) }
        bike.onSourceEnded = { [weak self] in self?.finish() }
        watchdog = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, self.current != nil, let last = self.lastFrameAt else { return }
                if Date().timeIntervalSince(last) > Self.silentEnd { self.finish() }
            }
        }
    }

    var recording: Bool { current != nil }

    private func onTelemetry(_ t: Telemetry, _ now: Date, _ live: Bool) {
        lastFrameAt = now
        let speed = t.value(Field.speedKmh) ?? 0
        if speed > 0 || (t.value(Field.rpm) ?? 0) > 0 { lastActiveAt = now }

        if current == nil {
            guard speed > 0 else { return }
            let r = Ride(start: now, demo: bike.source == .demo && !LaunchArgs.has("-demoInGroup"), startOdoDeciKm: t.value(Field.odoDeciKm),
                         startFuelPct: bike.fuel.pct)
            r.shifts = []
            if !r.demo { r.bikeKey = bike.bikes.active?.key }
            context.insert(r)
            current = r
            lastOdo = t.value(Field.odoDeciKm)
            lastSampleAt = nil
            counts = RideCounts()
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
            if r.samples.count % 10 == 0 { try? context.save() }
        }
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
        let keep = r.duration >= Ride.minDuration && r.distanceKm >= Ride.minDistanceKm
        if !keep { context.delete(r) }
        try? context.save()
        for f in finishedListeners { f(keep ? r : nil) }
    }
}
