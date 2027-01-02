import Foundation
import Observation
import TwistgripProtocol
import TwistgripRides
import UIKit

/// Where telemetry comes from right now.
enum Source: Equatable {
    case none
    case bike
    case demo
}

/// The app's one view of the bike: telemetry from whichever source is live, and the link's state.
/// Main actor; the Bluetooth queue and the demo bike hand frames over here.
@MainActor
@Observable
final class BikeModel {
    private(set) var telemetry = Telemetry()
    /// Fuel and range as last read upright. Everything that shows or keeps them reads these, not the raw values.
    private(set) var fuel = UprightFuel()
    /// What the battery reading says, judged on every frame.
    var charge: Charge { chargeRule.shown }
    private var chargeRule = ChargeRule()
    private(set) var source: Source = .none
    private var tyreMemory = TyreMemory()
    /// The active bike's chain, service and odometer.
    let upkeep = UpkeepStore()
    /// The launch timer, and the active bike's best times.
    let launch = LaunchStore()
    private(set) var link: LinkState = .noBike
    private(set) var lastFrameAt: Date?
    /// The key has gone off, whatever still arrives: the gauge no longer reads true.
    private(set) var keyOff = false
    /// The rider's own bike was switched on: its first frame, or the first after its key went off or a long quiet.
    @ObservationIgnored var onSwitchOn: (() -> Void)?
    /// The bike that is on, and when it last sent something. A link that drops for a moment isn't a switch-on.
    @ObservationIgnored private var onBike: (key: String, at: Date)?
    private(set) var framesPerSecond: Double = 0
    /// Throttle and brake over the last 10 seconds, newest last, for the cockpit trace.
    private(set) var throttleTrace: [(t: Date, pct: Int, brake: Bool)] = []

    let bikes: Bikes
    /// The active bike's model, which the rider can change. Before there is a bike, the one it will be paired as.
    var profile: ModelProfile {
        didSet {
            guard profile != oldValue else { return }
            UserDefaults.standard.set(profile.id, forKey: Prefs.modelID)
            bikes.setModel(profile)
            tellLink()
        }
    }
    /// The active bike's model when it is a scooter, which sends its fuel in bars and no gear. Nil for the others, and
    /// while the demo, an Apache, plays.
    var scooter: ModelProfile? { profile.sendsBars && source != .demo ? profile : nil }
    /// Whether to tell a group this rider will need to fill up soon.
    var fuelLow: Bool {
        if scooter != nil { return telemetry.value(Field.fuelBars).map { $0 <= FuelBars.low } ?? false }
        return fuel.pct.map { $0 <= 15 } ?? false
    }
    /// A scooter's battery to 0.1 V, or the whole volts the other bikes send.
    var voltsText: String? {
        if scooter != nil, let d = telemetry.value(Field.batteryDeciV) { return "\(d / 10).\(d % 10)" }
        return telemetry.value(Field.batteryV).map(String.init)
    }
    /// The bike the rider is adding, until it has connected or they leave the page.
    private(set) var adding: (name: String, model: ModelProfile)?

    /// Called for every decoded frame, after the telemetry is updated, in the order added: the recorder first, so
    /// an alert knows which ride it belongs to. `live` says the frame carried speed and revs.
    typealias TelemetryListener = (_ t: Telemetry, _ now: Date, _ live: Bool) -> Void
    private var telemetryListeners: [TelemetryListener] = []
    func addTelemetryListener(_ f: @escaping TelemetryListener) { telemetryListeners.append(f) }
    /// Called when a connected bike's link drops, before its source ends: the walk-away check.
    var onLinkLost: (() -> Void)?
    /// Called when the source goes away, so a ride in progress can end.
    var onSourceEnded: (() -> Void)?

    let ble: BikeLink
    private var demo: DemoBike?
    private var frameTimes: [Date] = []

    init(bikes: Bikes) {
        self.bikes = bikes
        profile = bikes.active?.model ?? Models.byID(UserDefaults.standard.string(forKey: Prefs.modelID))
        ble = BikeLink(profiles: bikes.profiles, paired: bikes.pairedIDs)
        EngineTemp.load()
        ble.onReady = { [weak self] id, fresh in Task { @MainActor in self?.reached(id, fresh: fresh) } }
        ble.onFrame = { [weak self] f in Task { @MainActor in self?.feed(f, from: .bike) } }
        ble.onState = { [weak self] s in Task { @MainActor in self?.linkChanged(s) } }
        switch LaunchArgs.value("-previewLink") {      // the simulator has no Bluetooth to get here with
        case "waiting": link = .waiting
        case "connected": link = .connected
        case "searching": link = .searching
        case "connecting": link = .connecting
        case "failed": link = .failed(.noAnswer)
        case "notfound": link = .failed(.notFound)
        default: break
        }
    }

    var hasPairedBike: Bool { !bikes.paired.isEmpty }

    /// Whether a ride goes into sums and averages. The demo's count only while there is no bike, to show what the
    /// screens do, as on Android.
    func counts(_ r: Ride) -> Bool { bikes.own(r.bikeKey) && (!r.demo || !hasPairedBike) }

    /// True while frames keep arriving. A stale reading must look stale (hard rule 6).
    func isLive(at now: Date = .now) -> Bool {
        guard let last = lastFrameAt else { return false }
        return now.timeIntervalSince(last) < 3
    }

    /// The front or rear tyre: live, or the last the bike gave. The demo never shows the rider's own bike's.
    func tyre(rear: Bool, at now: Date) -> Tyre? {
        if isLive(at: now), let t = TyreMemory.live(telemetry, rear: rear, at: now) { return t }
        return source == .demo ? nil : tyreMemory[rear: rear]
    }

    // MARK: Sources

    func startDemo() {
        guard demo == nil else { return }
        endSource()
        let d = DemoBike()
        d.onFrame = { [weak self] f in self?.feed(f, from: .demo) }
        demo = d
        source = .demo
        d.start()
    }

    func stopDemo() {
        guard demo != nil else { return }
        demo?.stop()
        demo = nil
        endSource()
    }

    var demoRunning: Bool { demo != nil }

    /// The demo bike's position, standing in for GPS while it runs.
    var demoLocation: (lat: Double, lon: Double)? { demo?.location }

    // MARK: Bikes

    func pair() { ble.pair(as: profile) }

    /// Looks for another bike than the ones already paired.
    func add(name: String, model: ModelProfile) {
        guard link != .connected else { return }
        adding = (name.trimmingCharacters(in: .whitespaces), model)
        ble.pair(as: model, another: true)
    }

    func stopAdding() {
        guard adding != nil else { return }
        adding = nil
        ble.stopPairing()
    }

    /// Shows another bike. Not while one is connected: a ride belongs to the bike that sent it.
    func switchTo(_ bike: Bike) {
        guard link != .connected, bike !== bikes.active else { return }
        bikes.pick(bike)
        follow()
    }

    func forgetBike() {
        if source == .bike { endSource() }
        upkeep.saveOdo()
        if link == .connected {         // let go on purpose: not a link lost, so no walk-away alert
            bikes.wentOff()
            link = bikes.nextAfterForgetting == nil ? .noBike : .waiting
        }
        tyreMemory.clear()
        bikes.forgetActive()
        follow()
    }

    private func reached(_ id: UUID, fresh: Bool) {
        bikes.reached(id, fresh: fresh, new: fresh ? adding : nil, model: profile)
        adding = nil
        follow()
    }

    /// Everything held here about one bike, read for the active one.
    private func follow() {
        if let m = bikes.active?.model { profile = m }
        tyreMemory = TyreMemory()
        upkeep.reload()
        launch.reload()
        EngineTemp.load()
        tellLink()
    }

    private func tellLink() { ble.know(bikes.profiles, paired: bikes.pairedIDs) }

    private func endSource() {
        if source != .none { onSourceEnded?() }
        launch.lost()
        source = .none
        telemetry.reset()
        fuel = UprightFuel()
        chargeRule = ChargeRule()
        lastFrameAt = nil
        throttleTrace = []
        framesPerSecond = 0
    }

    private func linkChanged(_ s: LinkState) {
        if link == .connected, s != .connected {
            onLinkLost?()
            upkeep.saveOdo()
            bikes.wentOff()
        }
        link = s
        if s != .connected, source == .bike { endSource() }
    }

    // MARK: Frames

    private func feed(_ plain: [UInt8], from src: Source) {
        // The demo bike holds the screen until it's stopped, and a frame can still be on its way from a bike let go of.
        if src == .bike, demo != nil || link != .connected { return }
        let now = Date()
        guard FrameDecoder.decode(plain, into: &telemetry, at: now, model: src == .demo ? Models.rtr310 : profile) else { return }
        if source != src { source = src }
        if src == .bike { readKey(plain, at: now) }
        lastFrameAt = now
        fuel.push(telemetry)
        chargeRule.push(volts: telemetry[Field.batteryV], rpm: telemetry[Field.rpm], nowMs: Int64(now.timeIntervalSince1970 * 1000))
        if src == .bike, plain[1] == Frame.idTPMS { tyreMemory.take(telemetry, at: now) }
        if src == .bike, let odo = telemetry.odoKm { upkeep.read(odo, at: now) }
        let live = plain[1] == Frame.idLive
        launch.push(kmh: live ? telemetry.value(Field.speedKmh) : nil, braking: telemetry[Field.brake] == 1, at: now,
                    clusterDeciS: telemetry.value(Field.zeroTo60DeciS), demo: src == .demo)
        frameTimes.append(now)
        frameTimes.removeAll { now.timeIntervalSince($0) > 2 }
        framesPerSecond = Double(frameTimes.count) / 2
        if let thr = telemetry.value(Field.throttlePct), live {
            throttleTrace.append((now, thr, telemetry[Field.brake] == 1))
            throttleTrace.removeAll { now.timeIntervalSince($0.t) > 10 }
        }
        for f in telemetryListeners { f(telemetry, now, live) }
    }

    /// The cluster says when the key goes off, then streams on for up to a minute. It is on again once the engine runs, or
    /// when frames come back after a quiet spell. On a scooter that byte holds the mode.
    private func readKey(_ plain: [UInt8], at now: Date) {
        if telemetry[Field.rpm] > 0 || !isLive(at: now) {
            keyOff = false
        } else if scooter == nil, plain[0] == Frame.startBike, plain[1] == Frame.idLive, plain[11] == Frame.keyOffEvent {
            keyOff = true
        }
        let key = bikes.active?.key ?? ""
        let wasOn = onBike.map { $0.key == key && now.timeIntervalSince($0.at) < 180 } ?? false
        onBike = keyOff ? nil : (key, now)
        if !keyOff, !wasOn { onSwitchOn?() }
    }

    #if DEBUG
    /// The bike on its stand at the pump, to look at in the simulator: `-previewPump`. The gauge holds 29%, reads nonsense
    /// after the key goes off, and holds 83% once the engine runs again. The fill-up is there after some 50 seconds.
    func previewPump() {
        link = .connected
        Task { [weak self] in
            for s in 0..<600 {
                guard let self else { return }
                let off = (23..<27).contains(s)
                var live = FrameBuilder.live(speedKmh: 0, odoDeciKm: 122_010, fuelPct: s < 23 ? 29 : off ? 5 : 83, topSpeedKmh: 0, throttlePct: 0,
                                             zeroTo60DeciS: -1, avgKmpl: 34, rpm: s < 27 ? 0 : 1_400)
                if off { live[11] = Frame.keyOffEvent; live[18] &-= Frame.keyOffEvent }   // the checksum still holds
                feed(FrameBuilder.status(gear: 0, engineTempC: 30, batteryV: 12, sideStandDown: true), from: .bike)
                feed(live, from: .bike)
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    /// The bike ridden for so many seconds, then a hard knock and a stop, to try the crash check in the simulator:
    /// `-previewKnock 20`. The link drops after 25 s, or after 2 with `-previewDark`; with `-previewRideOn` it rides away instead.
    func previewKnock(after s: Int, _ knock: @escaping () -> Void) {
        link = .connected
        // The simulator would stop the app soon after it is out of sight; a real ride keeps it going.
        let time = UIApplication.shared.beginBackgroundTask()
        Task { [weak self] in
            var metres = 12_201_000.0
            let on = LaunchArgs.has("-previewRideOn"), end = s * 10 + (LaunchArgs.has("-previewDark") ? 20 : on ? 750 : 250)
            for n in 0..<end {
                guard let self else { break }
                let since = n - s * 10, kmh = since < 0 ? 46 : on && since > 80 ? 32 : 0
                metres += Double(kmh) / 36
                feed(FrameBuilder.status(gear: 3, engineTempC: 80, batteryV: 14, sideStandDown: false), from: .bike)
                feed(FrameBuilder.live(speedKmh: kmh, odoDeciKm: Int(metres / 100), fuelPct: 60, topSpeedKmh: 60, throttlePct: 10,
                                       zeroTo60DeciS: -1, avgKmpl: 34, rpm: kmh > 0 ? 4_000 : 0), from: .bike)
                if since == -1 { knock() }
                try? await Task.sleep(for: .milliseconds(100))
            }
            self?.linkChanged(.searching)
            try? await Task.sleep(for: .seconds(10))
            UIApplication.shared.endBackgroundTask(time)
        }
    }

    /// A scooter riding along with this many bars left, to look at in the simulator: `-previewScooter 4`.
    func previewScooter(bars: Int) {
        link = .connected
        Task { [weak self] in
            var odo = 81_240.0, n = 0
            while let self {
                let o = Int(odo)
                feed([0x5A, 0x10, 42, UInt8(o >> 16 & 0xFF), UInt8(o >> 8 & 0xFF), UInt8(o & 0xFF), UInt8(bars), 0, 0, 71, 60, 0, 0, 92,
                      0, 0, 0, 0x14, 0x50, 0xFF], from: .bike)
                if n % 4 == 0 { feed([0x5A, 0x18, 0, 0, 0, 0, 0, 0, 0, 0, 0, 141, 0, 0, 0, 0, 0, 0, 0, 0xFF], from: .bike) }
                n += 1
                odo += 42.0 / 3600 / 4 * 10
                try? await Task.sleep(for: .milliseconds(250))
            }
        }
    }
    #endif
}

extension EngineTemp {
    static let prefKey = "engineTempOffset"
    static func load() { offset = UserDefaults.standard.object(forKey: prefKey) as? Int ?? offsetA }
}

enum Prefs {
    static let modelID = "modelID"
    static let riderName = "riderName"
    static let turnsOnBike = "turnsOnBike"
    static let backgroundLocation = "backgroundLocation"
    static let firstRunDone = "firstRunDone"
    static let sendTime = "sendClusterTime"
    /// Night or Sunlight, named as Android's `CockpitTheme`.
    static let cockpitTheme = "cockpitTheme"
    /// Keep the phone awake while the cockpit is open. On by default, as on Android.
    static let keepScreenOn = "keepScreenOn"
    /// The ride in progress on the lock screen. On by default: it shows no route, place or name.
    static let rideOnLockScreen = "rideOnLockScreen"
    /// The longest break that stays one ride, in minutes. 0 is never.
    static let joinStopMin = "joinStopMin"
    /// Where the cockpit's shift lights flash, in rpm.
    static let shiftRpm = "shift_rpm"
}

/// The rpm the rider's cluster lights its shift light at. The bike doesn't send it. The cockpit's lights flash there and
/// fill over the `fill` below it, as on Android.
enum ShiftLight {
    static let usual = 9_100, fill = 2_660, step = 100
    static let range = 4_000...9_500
    static func within(_ rpm: Int) -> Int { min(max(rpm, range.lowerBound), range.upperBound) }
}
