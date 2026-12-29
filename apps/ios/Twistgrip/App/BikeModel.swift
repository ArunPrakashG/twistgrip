import Foundation
import Observation
import TwistgripProtocol
import TwistgripRides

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
    private(set) var link: LinkState = .noBike
    private(set) var lastFrameAt: Date?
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
        EngineTemp.load()
        tellLink()
    }

    private func tellLink() { ble.know(bikes.profiles, paired: bikes.pairedIDs) }

    private func endSource() {
        if source != .none { onSourceEnded?() }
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
        guard FrameDecoder.decode(plain, into: &telemetry, at: now, model: profile) else { return }
        if source != src { source = src }
        lastFrameAt = now
        fuel.push(telemetry)
        chargeRule.push(volts: telemetry[Field.batteryV], rpm: telemetry[Field.rpm], nowMs: Int64(now.timeIntervalSince1970 * 1000))
        if src == .bike, plain[1] == Frame.idTPMS { tyreMemory.take(telemetry, at: now) }
        let live = plain[1] == Frame.idLive
        frameTimes.append(now)
        frameTimes.removeAll { now.timeIntervalSince($0) > 2 }
        framesPerSecond = Double(frameTimes.count) / 2
        if let thr = telemetry.value(Field.throttlePct), live {
            throttleTrace.append((now, thr, telemetry[Field.brake] == 1))
            throttleTrace.removeAll { now.timeIntervalSince($0.t) > 10 }
        }
        for f in telemetryListeners { f(telemetry, now, live) }
    }
}

extension EngineTemp {
    static let prefKey = "engineTempOffset"
    static func load() { offset = UserDefaults.standard.object(forKey: prefKey) as? Int ?? offsetA }
}

enum Prefs {
    static let modelID = "modelID"
    static let riderName = "riderName"
    static let backgroundLocation = "backgroundLocation"
    static let firstRunDone = "firstRunDone"
    static let fuelPrice = "fuelPrice"
    static let sendTime = "sendClusterTime"
    /// Night or Sunlight, named as Android's `CockpitTheme`.
    static let cockpitTheme = "cockpitTheme"
    /// Keep the phone awake while the cockpit is open. On by default, as on Android.
    static let keepScreenOn = "keepScreenOn"
    /// The ride in progress on the lock screen. On by default: it shows no route, place or name.
    static let rideOnLockScreen = "rideOnLockScreen"
}
