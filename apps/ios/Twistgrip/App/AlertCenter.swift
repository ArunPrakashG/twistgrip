import Foundation
import Observation
import SwiftData
import TwistgripProtocol
import TwistgripRides
import UserNotifications

/// The rider's alert switches, under Android's preference keys and defaults.
enum AlertPrefs {
    static let indicator = "alert_indicator"
    static let indicatorS = "indicator_alert_s"
    static let fuel = "alert_fuel"
    static let lowFuelPct = "low_fuel_alert_pct"
    static let lowFuelBars = "alert_low_fuel_bars"
    static let stand = "alert_stand"
    static let battery = "alert_battery"
    static let mil = "alert_mil"
    static let engine = "alert_engine"
    static let tyre = "alert_tyre"
    static let tyreLowPsi = "tyre_low_psi"
    static let walkedAway = "alert_walked_away"
    static let service = "alert_service"
    static let breaks = "alert_break"
    static let breakMin = "alert_break_min"
    /// 0 is off. `speedLastKmh` is the last speed it was set to while on.
    static let speedKmh = "speed_alert_kmh"
    static let speedLastKmh = "speed_alert_last_kmh"
    /// The cluster's own over-speed limit, as the bike last sent it. Only the bike can change it.
    static let clusterLimit = "cluster_speed_limit"

    static func load(_ d: UserDefaults = .standard) -> AlertSettings {
        func on(_ k: String) -> Bool { d.object(forKey: k) as? Bool ?? true }
        var s = AlertSettings()
        s.indicator = on(indicator)
        s.indicatorS = d.object(forKey: indicatorS) as? Int ?? s.indicatorS
        s.fuel = on(fuel)
        s.lowFuelPct = d.object(forKey: lowFuelPct) as? Int ?? s.lowFuelPct
        s.lowFuelBars = d.object(forKey: lowFuelBars) as? Int ?? s.lowFuelBars
        s.stand = on(stand)
        s.battery = on(battery)
        s.mil = on(mil)
        s.engine = on(engine)
        s.tyre = on(tyre)
        s.tyreLowPsi = d.object(forKey: tyreLowPsi) as? Int ?? s.tyreLowPsi
        s.walkedAway = on(walkedAway)
        s.service = on(service)
        s.breaks = d.object(forKey: breaks) == nil ? s.breaks : d.bool(forKey: breaks)
        s.breakMin = d.object(forKey: breakMin) as? Int ?? s.breakMin
        s.speedKmh = d.object(forKey: speedKmh) as? Int ?? s.speedKmh
        return s
    }
}

/// Runs the alert rules on every frame, logs what fires, and posts a notification for the real bike. The demo bike's
/// alerts are logged with a Demo tag and never notify, as on Android.
@MainActor
@Observable
final class AlertCenter {
    /// The speed alert going off. The cockpit flashes for a fresh one.
    struct TooFast: Equatable { let at: Date; let kmh: Int }

    private(set) var notifications: UNAuthorizationStatus = .notDetermined
    private(set) var tooFast: TooFast?
    let voice = Voice()
    private var speedAlert = SpeedAlert()
    private var clusterLimit = 0
    private var breaks = BreakReminder()
    private let watch = AlertWatch()
    private let context: ModelContext
    private let bike: BikeModel
    private let recorder: Recorder
    private let fuels: FuelStore
    private var gauge = FuelJump()
    private let presenter = NotificationPresenter()
    private var lastSource: Source = .none
    private var settings = AlertPrefs.load()
    private var walkedAlert: AlertEvent?
    private var askedForNotifications = false
    private var prefsObserver: NSObjectProtocol?
    /// A tap on a chain or service reminder asked for Bike health. The app clears it once it has gone there.
    var openHealth = false
    /// A tap on a document's reminder, or on its "Remind me in a week".
    var onDocument: ((_ id: String, _ again: Bool) -> Void)?
    /// A tap on the crash check's question, or on one of its answers.
    var onCrash: ((_ id: Int64, _ action: String) -> Void)?

    init(context: ModelContext, bike: BikeModel, recorder: Recorder, fuels: FuelStore) {
        self.context = context
        self.bike = bike
        self.recorder = recorder
        self.fuels = fuels
        presenter.onAnswer = { [weak self] in self?.answered($0, kind: $1) }
        presenter.onDocument = { [weak self] in self?.onDocument?($0, $1) }
        presenter.onCrash = { [weak self] in self?.onCrash?($0, $1) }
        UNUserNotificationCenter.current().delegate = presenter
        // Every kind of notification with a button has to be in this one call: the next call replaces it.
        UNUserNotificationCenter.current().setNotificationCategories([
            UNNotificationCategory(identifier: AlertKind.chainLube.rawValue, actions: [
                UNNotificationAction(identifier: Self.lubed, title: "Lubed it"),
                UNNotificationAction(identifier: Self.lubeAgain, title: "Remind me in \(Upkeep.km(Upkeep.againKm))"),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: DocumentStore.againCategory,
                                   actions: [UNNotificationAction(identifier: DocumentStore.again, title: "Remind me in a week")], intentIdentifiers: []),
            UNNotificationCategory(identifier: CrashChecks.category, actions: [
                UNNotificationAction(identifier: CrashChecks.fine, title: "I'm fine"),
                UNNotificationAction(identifier: CrashChecks.cameOff, title: "Yes, I came off"),
            ], intentIdentifiers: []),
        ])
        bike.addTelemetryListener { [weak self] t, now, _ in self?.onFrame(t, now) }
        bike.onLinkLost = { [weak self] in self?.onLinkLost() }
        prefsObserver = NotificationCenter.default.addObserver(forName: UserDefaults.didChangeNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.settings = AlertPrefs.load() }
        }
        Task { await refreshNotifications() }
    }

    var canNotify: Bool { [.authorized, .provisional, .ephemeral].contains(notifications) }

    func refreshNotifications() async {
        notifications = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    /// Asked the first time the real bike streams, so the rider sees why. Also from the alert settings.
    func requestNotifications() {
        Task { await askForNotifications() }
    }

    /// Comes back once the rider has answered. iOS asks only once, and answers for them after that.
    func askForNotifications() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        await refreshNotifications()
    }

    /// For what's worth nothing without notifications, such as a group ride.
    func askOnce() { if notifications == .notDetermined { requestNotifications() } }

    /// Something from the group ride. Not logged: it's about another rider, not this bike.
    func group(_ text: String, id: String) {
        let c = UNMutableNotificationContent()
        c.title = "Group ride"
        c.body = text
        c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "group-\(id)", content: c, trigger: nil))
    }

    /// A ride set a record while the app was out of sight. The app shows it in full when it's next open.
    func newRecord(_ r: NewRecord<PersistentIdentifier>) {
        let c = UNMutableNotificationContent()
        c.title = "New record: \(r.kind.label.lowercased()), \(RecordText.value(r.kind, r.value))\u{00A0}\(RecordText.unit(r.kind, r.value))"
        c.body = "\(RecordText.gain(r.kind, r.value, r.old.value)) past your old best."
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "record", content: c, trigger: nil))
    }

    private func onFrame(_ t: Telemetry, _ now: Date) {
        let src = bike.source
        if src != lastSource { watch.reset(); gauge.reset(); speedAlert.reset(); clusterLimit = 0; lastSource = src }
        let ms = Self.ms(now)
        let fromBike = src == .bike
        if fromBike {
            if notifications == .notDetermined, !askedForNotifications, !LaunchArgs.has("-uiPreview") { askedForNotifications = true; requestNotifications() }
            if let back = watch.backAfterWalkAway(nowMs: ms), let a = walkedAlert {
                a.detail = back
                walkedAlert = nil
                try? context.save()
            }
            readGauge(t, ms)
            if let minutes = breaks.onFrame(speed: t.value(Field.speedKmh) ?? 0, nowMs: ms, on: settings.breaks, afterMin: settings.breakMin) {
                notify(BreakReminder.alert(minutes: minutes, atMs: ms))
            }
            // Kept for the alert settings, which show it beside the speed alert.
            if let limit = t.value(Field.overspeedLimit), limit > 0, limit != clusterLimit {
                clusterLimit = limit
                UserDefaults.standard.set(limit, forKey: AlertPrefs.clusterLimit)
            }
        }
        let speed = t.value(Field.speedKmh) ?? 0
        if speedAlert.onFrame(speed: speed, limit: settings.speedKmh) {
            tooFast = TooFast(at: now, kmh: speed)
            if fromBike {
                voice.chime()
                voice.alert(.speed, Says.over(settings.speedKmh))
            }
        }
        for a in watch.onFrame(t, nowMs: ms, fromBike: fromBike, settings: settings) { log(a, demo: !fromBike) }
        // Counted on the bike's own odometer, so the demo never uses up a reminder.
        if fromBike, settings.service, let odo = t.odoKm {
            for a in bike.upkeep.reminders(at: odo, now: now, hasChain: bike.scooter == nil) { log(a, demo: false) }
        }
    }

    /// A scooter's bars are too coarse to tell a fill-up from.
    private func readGauge(_ t: Telemetry, _ ms: Int64) {
        guard bike.scooter == nil, !bike.keyOff else { return gauge.reset() }
        let held = gauge.onFrame(fuelPct: t.value(Field.fuelPct), sideStandDown: t.value(Field.sideStandDown).map { $0 == 1 },
                                 speedKmh: t.value(Field.speedKmh) ?? 0, nowMs: ms)
        if let held { fuels.settled(held, odoKm: t.odoKm, bikeKey: bike.bikes.active?.key) }
    }

    // MARK: The chain reminder's buttons

    private static let lubed = "lubed", lubeAgain = "lube_again"

    /// The two buttons work without opening the app. A tap on the reminder itself opens Bike health.
    private func answered(_ action: String, kind: String) {
        switch action {
        case Self.lubed: bike.upkeep.lubedNow()
        case Self.lubeAgain: bike.upkeep.remindLubeAgain()
        case UNNotificationDefaultActionIdentifier where [AlertKind.chainLube, .service].map(\.rawValue).contains(kind): openHealth = true
        default: break
        }
    }

    /// Takes a reminder off the lock screen once it no longer holds.
    static func clear(_ kind: AlertKind) {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["alert-\(kind.rawValue)"])
    }

    private func onLinkLost() {
        gauge.reset()
        guard let a = watch.onLinkLost(nowMs: Self.ms(.now), settings: settings) else { return }
        walkedAlert = log(a, demo: false)
    }

    @discardableResult
    private func log(_ a: FiredAlert, demo: Bool) -> AlertEvent {
        let e = AlertEvent(at: Date(timeIntervalSince1970: Double(a.atMs) / 1000), kind: a.kind.rawValue, source: a.source.rawValue,
                           title: a.title, detail: a.detail, demo: demo, ride: recorder.current)
        if !demo { e.bikeKey = bike.bikes.active?.key }
        context.insert(e)
        try? context.save()
        if !demo, !a.quiet {
            notify(a)
            if let words = a.say, let says = Says.of(a.kind) { voice.alert(says, words) }
        }
        return e
    }

    private func notify(_ a: FiredAlert) {
        let c = UNMutableNotificationContent()
        c.title = a.title
        c.body = a.detail
        c.sound = .default
        c.categoryIdentifier = a.kind.rawValue
        // One per kind, so a repeat replaces the last rather than stacking.
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "alert-\(a.kind.rawValue)", content: c, trigger: nil))
    }

    private static func ms(_ d: Date) -> Int64 { Int64(d.timeIntervalSince1970 * 1000) }
}

/// Shows alerts as banners while Twistgrip is open too: the rider is likely on the cockpit when one fires.
private final class NotificationPresenter: NSObject, UNUserNotificationCenterDelegate {
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async
        -> UNNotificationPresentationOptions { [.banner, .list, .sound] }

    /// Which button, or the notification itself, and the kind of alert it was on.
    @MainActor var onAnswer: ((_ action: String, _ kind: String) -> Void)?
    @MainActor var onDocument: ((_ id: String, _ again: Bool) -> Void)?
    @MainActor var onCrash: ((_ id: Int64, _ action: String) -> Void)?

    /// Not the async form of this call: that one can answer iOS off the main thread, and the app then stops when the tap opened it.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler done: @escaping () -> Void) {
        let content = response.notification.request.content
        let action = response.actionIdentifier, kind = content.categoryIdentifier, document = content.userInfo[DocumentStore.idKey] as? String
        let knock = content.userInfo[CrashChecks.idKey] as? Int64
        Task { @MainActor in
            if let document {
                if action == DocumentStore.again || action == UNNotificationDefaultActionIdentifier { onDocument?(document, action == DocumentStore.again) }
            } else if let knock {
                onCrash?(knock, action)
            } else {
                onAnswer?(action, kind)
            }
            done()
        }
    }
}

/// Names and descriptions for the alert settings, in Android's order and words.
struct AlertRule: Identifiable {
    let kind: AlertKind
    let name: String
    let desc: String
    let cluster: Bool
    let key: String?
    var onByDefault = true
    var id: String { kind.rawValue }

    static let all: [AlertRule] = [
        .init(kind: .walkedAway, name: "Walked away, ignition on", desc: "The link drops with the key on", cluster: false, key: AlertPrefs.walkedAway),
        .init(kind: .breakReminder, name: "Break reminder", desc: "Riding this long without a stop of 10\u{00A0}min", cluster: false, key: AlertPrefs.breaks, onByDefault: false),
        .init(kind: .indicator, name: "Indicator left on", desc: "Blinking above 15 km/h", cluster: false, key: AlertPrefs.indicator),
        .init(kind: .fuelLow, name: "Low fuel", desc: "Tank below this level, read upright", cluster: false, key: AlertPrefs.fuel),
        .init(kind: .stand, name: "Side stand down", desc: "Still down once the bike is moving", cluster: false, key: AlertPrefs.stand),
        .init(kind: .batteryLow, name: "Weak battery", desc: "Not charging, or 11\u{00A0}V or less for 15\u{00A0}s, engine off", cluster: false, key: AlertPrefs.battery),
        .init(kind: .engineHot, name: "Engine hot", desc: "105\u{00A0}°C or more for 20\u{00A0}s", cluster: false, key: AlertPrefs.engine),
        .init(kind: .tyreLow, name: "Low tyre pressure", desc: "On a bike with tyre sensors, while you ride", cluster: false, key: AlertPrefs.tyre),
        .init(kind: .service, name: "Service due", desc: "1,500\u{00A0}km before it's due, and when the chain needs lube", cluster: false, key: AlertPrefs.service),
        .init(kind: .overspeed, name: "Over speed", desc: "Logged when you pass the cluster's own limit", cluster: true, key: nil),
        .init(kind: .mil, name: "Engine light", desc: "When it stays on with the engine running", cluster: true, key: AlertPrefs.mil),
        .init(kind: .sensor, name: "Sensor faults", desc: "The cluster flags a sensor", cluster: true, key: nil),
    ]

    static func icon(_ kind: String) -> String {
        switch AlertKind(rawValue: kind) {
        case .walkedAway: return "key"
        case .indicator: return "arrow.left.arrow.right"
        case .fuelLow: return "fuelpump"
        case .stand: return "exclamationmark.triangle"
        case .batteryLow, .notCharging: return "minus.plus.batteryblock"
        case .engineHot: return "thermometer.high"
        case .tyreLow: return "circle.dashed"
        case .overspeed: return "speedometer"
        case .mil: return "engine.combustion"
        case .sensor: return "sensor"
        case .service: return "wrench.and.screwdriver"
        case .chainLube: return "drop"
        case .breakReminder: return "cup.and.saucer"
        case .crash: return "exclamationmark.triangle"
        default: return "bell"
        }
    }
}
