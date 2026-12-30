import CoreMotion
import Foundation
import Observation
import SwiftData
import TwistgripProtocol
import TwistgripRides
import UIKit
import UserNotifications

/// Asks "Did you come off?" after the phone feels a hard knock and the bike comes to a sudden stop and stays there, by
/// Android's rules (`CrashCheck`). It only asks and logs the answer; it tells nobody. Off until the rider turns it on.
///
/// The motion sensor runs only while a ride records from the bike. Its readings are compared and dropped, never kept.
/// What was asked and answered is kept on this phone, in its own backup. Each is also an alert, which ties it to its ride.
@MainActor
@Observable
final class CrashChecks {
    static let pref = "crash_check"
    private static let listKey = "crash_checks"
    /// The notification's category, its buttons and which knock it is about.
    nonisolated static let category = "crash", fine = "crash_fine", cameOff = "crash_came_off", idKey = "crash"

    private(set) var on = UserDefaults.standard.bool(forKey: CrashChecks.pref)
    private(set) var all: [CrashRecord] = []
    /// The knock whose question or note is on screen.
    private(set) var showing: Int64?

    @ObservationIgnored private let context: ModelContext
    @ObservationIgnored private let bike: BikeModel
    @ObservationIgnored private let recorder: Recorder
    @ObservationIgnored private let window = CrashWindow()
    @ObservationIgnored private let motion = CMMotionManager()
    @ObservationIgnored private let readings = OperationQueue()
    @ObservationIgnored private var check = CrashCheck()
    /// Feeling for knocks right now.
    @ObservationIgnored private var armed = false
    /// The ride and the bike the knock in progress was on.
    @ObservationIgnored private var knockRide: Ride?
    @ObservationIgnored private var knockBike: String?
    @ObservationIgnored private var waiting: Task<Void, Never>?
    /// The question still open, and how long the bike has ridden since.
    @ObservationIgnored private var asked: RodeOn?
    /// A preview keeps nothing on the phone.
    @ObservationIgnored private let keeps = !LaunchArgs.has("-uiPreview")

    init(context: ModelContext, bike: BikeModel, recorder: Recorder) {
        self.context = context
        self.bike = bike
        self.recorder = recorder
        readings.maxConcurrentOperationCount = 1
        if keeps, let d = UserDefaults.standard.data(forKey: Self.listKey), let l = try? JSONDecoder().decode([CrashRecord].self, from: d) { all = l }
        // After the recorder's own, so the ride has begun by the time this looks.
        bike.addTelemetryListener { [weak self] t, now, _ in self?.onFrame(t, now) }
        recorder.addFinishedListener { [weak self] _ in self?.arm(false) }
        recorder.keepsShort = { [weak self] in self?.keepsRide($0) ?? false }
    }

    func set(_ on: Bool) {
        self.on = on
        UserDefaults.standard.set(on, forKey: Self.pref)
        guard !on else { return }
        arm(false)
        forgetKnock()
    }

    func of(_ id: Int64) -> CrashRecord? { all.first { $0.id == id } }
    func of(_ a: AlertEvent) -> CrashRecord? { a.kind == AlertKind.crash.rawValue ? of(CrashRecord.id(at: a.at)) : nil }

    // MARK: Feeling for a knock

    private func onFrame(_ t: Telemetry, _ now: Date) {
        guard bike.source == .bike else { return }
        arm(on && recorder.current != nil)
        guard armed else { return }
        let ms = Self.ms(now), speed = t.value(Field.speedKmh)
        if let speed { rideOn(speed, ms) }
        if let r = check.onFrame(speedKmh: speed, gear: t.gear, nowMs: ms) { ask(r) }
    }

    /// A knock with the bike already stopped after it waits on, because a crash can take the cluster and with it the ride.
    private func arm(_ on: Bool) {
        guard on != armed else { return }
        armed = on
        guard on else {
            motion.stopAccelerometerUpdates()
            if !check.stopped { forgetKnock() }
            return
        }
        if !check.stopped { check.reset() }   // the link can come back while the last knock still waits
        guard motion.isAccelerometerAvailable else { return }
        motion.accelerometerUpdateInterval = 1.0 / 50
        motion.startAccelerometerUpdates(to: readings) { [weak self] d, _ in
            guard let d else { return }
            let a = d.acceleration
            guard a.x * a.x + a.y * a.y + a.z * a.z >= CrashCheck.knockG * CrashCheck.knockG else { return }
            // It can be handed over late. Both count from when the phone started.
            let at = Date.now.addingTimeInterval(-min(max(ProcessInfo.processInfo.systemUptime - d.timestamp, 0), 10))
            Task { @MainActor in self?.onKnock(at) }
        }
    }

    /// The phone felt a knock over the limit.
    func onKnock(_ at: Date) {
        guard armed, check.onKnock(atMs: Self.ms(at)) else { return }
        knockRide = recorder.current
        knockBike = bike.bikes.active?.key
        waiting?.cancel()
        // The cluster can go dark now, and iOS stops an app that has nothing more to hear.
        let time = UIApplication.shared.beginBackgroundTask()
        waiting = Task { [weak self] in
            while let self, check.waiting, !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(500))
                if !Task.isCancelled, let r = check.onQuiet(nowMs: Self.ms(.now)) { ask(r) }
            }
            UIApplication.shared.endBackgroundTask(time)
        }
    }

    private func forgetKnock() {
        check.reset()
        waiting?.cancel()
        knockRide = nil
    }

    // MARK: Asking

    private func ask(_ r: CrashRecord) {
        // One that ended in the meantime is still there: a short one is kept while its knock waits.
        let ride = knockRide.flatMap { $0.modelContext == nil ? nil : $0 }
        knockRide = nil
        all.append(r)
        save()
        let e = AlertEvent(at: r.at, kind: AlertKind.crash.rawValue, source: AlertSource.twistgrip.rawValue, title: r.answer.title, detail: "From \(r.speed)", demo: false, ride: ride)
        e.bikeKey = knockBike
        context.insert(e)
        try? context.save()
        asked = RodeOn(id: r.id, askedMs: Self.ms(.now))
        // On screen or in a notification, not both.
        if UIApplication.shared.applicationState == .active { show(r.id) } else { notify(r) }
    }

    private func rideOn(_ speed: Int, _ ms: Int64) {
        guard var q = asked else { return }
        guard !q.old(nowMs: ms), of(q.id)?.answer == .asked else { asked = nil; return }
        let news = q.onFrame(speedKmh: speed, nowMs: ms)
        asked = q
        switch news {
        case .moved: change(q.id) { $0.moved = true }
        case .falseAlarm: answer(q.id, .falseAlarm)
        case nil: break
        }
    }

    private func notify(_ r: CrashRecord) {
        let c = UNMutableNotificationContent()
        c.title = "Did you come off?"
        c.body = "A hard knock at \(r.time), and the bike stopped."
        c.sound = .default
        c.categoryIdentifier = Self.category
        c.userInfo = [Self.idKey: r.id]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.notice(r.id), content: c, trigger: nil))
    }

    private static func notice(_ id: Int64) -> String { "crash-\(id)" }

    /// The notification or one of its buttons, which work without opening the app.
    func tapped(_ id: Int64, _ action: String) {
        switch action {
        case Self.fine: answer(id, .falseAlarm)
        case Self.cameOff: answer(id, .cameOff)
        case UNNotificationDefaultActionIdentifier: show(id)
        default: break
        }
    }

    /// The question, or what happened once the rider has said they came off. Over whatever page is open.
    func show(_ id: Int64) {
        guard of(id) != nil else { return }
        showing = id
        present()
    }

    func close() {
        showing = nil
        window.hide()
    }

    /// Called again once the app has a screen: a tap on the notification can come before that.
    func present() { if let id = showing { window.show(CrashView(id: id).environment(self)) } }

    // MARK: The answers

    func answer(_ id: Int64, _ a: CrashAnswer) {
        change(id) { $0.answer = a }
        alert(id)?.title = a.title
        try? context.save()
        clearNotice(id)
        if a == .falseAlarm, showing == id { close() }
    }

    func note(_ id: Int64, _ text: String) { change(id) { $0.note = text } }

    /// Takes one off its ride and out of Alerts.
    func remove(_ id: Int64) {
        alert(id).map(context.delete)
        try? context.save()
        forget([id])
    }

    /// Call before a ride is deleted: what was logged on it goes with it.
    func willDelete(_ ride: Ride) {
        let mine = alerts(on: ride)
        mine.forEach(context.delete)
        forget(mine.map { CrashRecord.id(at: $0.at) })
    }

    /// The whole history was deleted.
    func forgetAll() {
        forgetKnock()
        asked = nil
        forget(all.map(\.id))
    }

    /// A ride too short for the logbook stays all the same when the rider came off on it, or hasn't said yet.
    private func keepsRide(_ ride: Ride) -> Bool {
        (check.stopped && knockRide === ride) || alerts(on: ride).contains { a in of(a).map { $0.answer != .falseAlarm } ?? false }
    }

    private func change(_ id: Int64, _ edit: (inout CrashRecord) -> Void) {
        guard let i = all.firstIndex(where: { $0.id == id }) else { return }
        var r = all[i]
        edit(&r)
        guard r != all[i] else { return }
        all[i] = r
        save()
    }

    private func forget(_ ids: [Int64]) {
        guard !ids.isEmpty else { return }
        all.removeAll { ids.contains($0.id) }
        save()
        ids.forEach(clearNotice)
        if let s = showing, ids.contains(s) { close() }
    }

    private func save() {
        guard keeps, let d = try? JSONEncoder().encode(all) else { return }
        UserDefaults.standard.set(d, forKey: Self.listKey)
    }

    private func clearNotice(_ id: Int64) { UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.notice(id)]) }

    private func alert(_ id: Int64) -> AlertEvent? {
        let kind = AlertKind.crash.rawValue
        return ((try? context.fetch(FetchDescriptor<AlertEvent>(predicate: #Predicate { $0.kind == kind }))) ?? []).first { CrashRecord.id(at: $0.at) == id }
    }

    private func alerts(on ride: Ride) -> [AlertEvent] {
        let kind = AlertKind.crash.rawValue, id = ride.persistentModelID
        return (try? context.fetch(FetchDescriptor<AlertEvent>(predicate: #Predicate { $0.kind == kind && $0.ride?.persistentModelID == id }))) ?? []
    }

    private static func ms(_ d: Date) -> Int64 { CrashRecord.id(at: d) }

    #if DEBUG
    /// `-previewCrash asked|fine|off`: a knock two minutes into the newest seeded ride, which stops there.
    func preview(_ how: String) {
        var latest = FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])
        latest.fetchLimit = 1
        guard let ride = try? context.fetch(latest).first,
              let hit = ride.sortedSamples.first(where: { $0.t > 120 && $0.speedKmh > 40 }) else { return }
        for s in ride.sortedSamples where s.t > hit.t { if s.t > hit.t + 25 { context.delete(s) } else { s.speedKmh = 0; s.rpm = 0 } }
        ride.end = ride.start.addingTimeInterval(hit.t + 25)
        var r = CrashRecord(atMs: Self.ms(ride.start.addingTimeInterval(hit.t + 0.4)), speedKmh: hit.speedKmh, gear: hit.gear, stopMs: 800)
        r.answer = ["off": .cameOff, "fine": .falseAlarm][how] ?? .asked
        if how == "off" { r.note = "Gravel on a left turn. Scratched the crash guard." }
        all.append(r)
        context.insert(AlertEvent(at: r.at, kind: AlertKind.crash.rawValue, source: AlertSource.twistgrip.rawValue, title: r.answer.title, detail: "From \(r.speed)", demo: false, ride: ride))
        try? context.save()
        if LaunchArgs.has("-openCrash") { show(r.id) }
    }
    #endif
}

extension CrashRecord {
    /// The number and its unit stay on one line.
    var speed: String { "\(speedKmh)\u{00A0}km/h" }
    var time: String { at.formatted(date: .omitted, time: .shortened) }
    /// "5:42 PM, from 46 km/h".
    var summary: String { "\(time), from \(speed)" }
}
