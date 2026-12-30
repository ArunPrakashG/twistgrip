import ActivityKit
import Foundation
import Observation
import TwistgripProtocol
import UIKit

/// Keeps the ride in progress on the lock screen (an iOS Live Activity, drawn by the `RideWidget` target).
/// iOS only lets an app start one while it's open, so a ride that begins with Twistgrip in the background appears
/// the next time it's opened during that ride.
@MainActor
@Observable
final class LockScreenRide {
    /// iOS likes a few updates a minute. Each one also says the values are fresh for another minute.
    private static let every: TimeInterval = 15

    /// Whether iOS lets Twistgrip show Live Activities at all.
    private(set) var allowed = ActivityAuthorizationInfo().areActivitiesEnabled

    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let recorder: Recorder
    @ObservationIgnored private var activity: Activity<RideActivityAttributes>?
    /// The ride a start was tried for. Kept so that a refusal, or a rider who swiped it away, isn't asked again.
    @ObservationIgnored private weak var triedFor: Ride?
    @ObservationIgnored private var sentAt = Date.distantPast
    @ObservationIgnored private var observers: [NSObjectProtocol] = []

    private var on: Bool { UserDefaults.standard.object(forKey: Prefs.rideOnLockScreen) as? Bool ?? true }

    init(bike: BikeModel, recorder: Recorder) {
        self.bike = bike
        self.recorder = recorder
        // One left by a run of the app that iOS closed: carried on if the ride does, otherwise taken away.
        activity = Activity<RideActivityAttributes>.activities.first { $0.activityState == .active || $0.activityState == .stale }
        if activity != nil {
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(30))
                if let self, self.recorder.current == nil { self.remove() }
            }
        }
        bike.addTelemetryListener { [weak self] _, now, _ in self?.onTelemetry(now) }
        recorder.addFinishedListener { [weak self] ride in self?.finished(ride) }
        let nc = NotificationCenter.default
        observers.append(nc.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { if self?.activity == nil { self?.triedFor = nil } }
        })
        Task { [weak self] in
            for await ok in ActivityAuthorizationInfo().activityEnablementUpdates { self?.allowed = ok }
        }
    }

    /// The rider's switch in Settings. A ride in progress follows it straight away.
    func switched(on: Bool) {
        triedFor = nil
        if !on { remove() }
    }

    private func onTelemetry(_ now: Date) {
        guard on, let ride = recorder.current, now.timeIntervalSince(sentAt) >= Self.every else { return }
        if let activity {
            sentAt = now
            let c = content(ride, now)
            Task { await activity.update(c) }
        } else if triedFor !== ride {
            triedFor = ride
            if let a = try? Activity.request(attributes: RideActivityAttributes(), content: content(ride, now)) {
                activity = a
                sentAt = now
            }
        }
    }

    private func content(_ ride: Ride, _ now: Date) -> ActivityContent<RideActivityAttributes.ContentState> {
        .init(state: state(ride, readAt: now), staleDate: now.addingTimeInterval(RideActivityAttributes.staleAfter))
    }

    private func state(_ ride: Ride, readAt: Date) -> RideActivityAttributes.ContentState {
        .init(start: ride.start, stoppedS: ride.stoppedS > 0 ? ride.stoppedS : nil, readAt: readAt, distanceKm: ride.distanceKm, fuelPct: bike.fuel.pct ?? ride.endFuelPct,
              rangeKm: bike.fuel.rangeKm, fuelBars: bike.scooter == nil ? nil : bike.telemetry.value(Field.fuelBars),
              barsOf: bike.scooter?.fuelBars, demo: ride.demo)
    }

    /// The ride was kept (`ride`), or was too short to keep (nil).
    private func finished(_ ride: Ride?) {
        sentAt = .distantPast
        // The same ride can carry on after a break.
        triedFor = nil
        guard let activity else { return }
        guard let ride else { return remove() }
        self.activity = nil
        var s = state(ride, readAt: ride.end)
        s.saved = .init(end: ride.end, kmPerLitre: ride.kmPerLitre)
        let last = ActivityContent(state: s, staleDate: nil)
        let until = Date.now.addingTimeInterval(RideActivityAttributes.savedFor)
        finishInBackground { await activity.end(last, dismissalPolicy: .after(until)) }
    }

    private func remove() {
        guard let activity else { return }
        self.activity = nil
        sentAt = .distantPast
        finishInBackground { await activity.end(nil, dismissalPolicy: .immediate) }
    }

    /// A ride often ends in a pocket: ask iOS for the moment it takes to say so.
    private func finishInBackground(_ work: @escaping @Sendable () async -> Void) {
        let id = UIApplication.shared.beginBackgroundTask(withName: "ride-ended")
        Task {
            await work()
            UIApplication.shared.endBackgroundTask(id)
        }
    }
}
