import Foundation
import Observation
import TwistgripProtocol

/// Where telemetry comes from right now.
enum Source: Equatable {
    case none
    case bike
    case demo
}

/// How the Bluetooth link to the saved bike stands.
enum LinkState: Equatable {
    case noBike
    case bluetoothOff
    case bluetoothNotAllowed
    case searching
    case connecting
    case connected

    var text: String {
        switch self {
        case .noBike: return "No bike paired"
        case .bluetoothOff: return "Bluetooth is off"
        case .bluetoothNotAllowed: return "Bluetooth not allowed"
        case .searching: return "Looking for your bike"
        case .connecting: return "Connecting"
        case .connected: return "Connected"
        }
    }
}

/// The app's one view of the bike: telemetry from whichever source is live, and the link's state.
/// Main actor; the Bluetooth queue and the demo bike hand frames over here.
@MainActor
@Observable
final class BikeModel {
    private(set) var telemetry = Telemetry()
    private(set) var source: Source = .none
    private(set) var link: LinkState = .noBike
    private(set) var lastFrameAt: Date?
    private(set) var framesPerSecond: Double = 0
    /// Throttle and brake over the last 10 seconds, newest last, for the cockpit trace.
    private(set) var throttleTrace: [(t: Date, pct: Int, brake: Bool)] = []

    var profile: ModelProfile = Models.byID(UserDefaults.standard.string(forKey: Prefs.modelID)) {
        didSet { UserDefaults.standard.set(profile.id, forKey: Prefs.modelID) }
    }

    /// Called for every decoded frame, after the telemetry is updated, in the order added: the recorder first, so
    /// an alert knows which ride it belongs to.
    private var telemetryListeners: [(Telemetry, Date) -> Void] = []
    func addTelemetryListener(_ f: @escaping (Telemetry, Date) -> Void) { telemetryListeners.append(f) }
    /// Called when a connected bike's link drops, before its source ends: the walk-away check.
    var onLinkLost: (() -> Void)?
    /// Called when the source goes away, so a ride in progress can end.
    var onSourceEnded: (() -> Void)?

    let ble = BikeLink()
    private var demo: DemoBike?
    private var frameTimes: [Date] = []

    init() {
        ble.onFrame = { [weak self] f in Task { @MainActor in self?.feed(f, from: .bike) } }
        ble.onState = { [weak self] s in Task { @MainActor in self?.linkChanged(s) } }
    }

    var hasPairedBike: Bool { ble.hasSavedBike }

    /// True while frames keep arriving. A stale reading must look stale (hard rule 6).
    func isLive(at now: Date = .now) -> Bool {
        guard let last = lastFrameAt else { return false }
        return now.timeIntervalSince(last) < 3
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

    func pair() { ble.pair() }

    func forgetBike() {
        ble.forget()
        if source == .bike { endSource() }
    }

    private func endSource() {
        if source != .none { onSourceEnded?() }
        source = .none
        telemetry.reset()
        lastFrameAt = nil
        throttleTrace = []
        framesPerSecond = 0
    }

    private func linkChanged(_ s: LinkState) {
        if link == .connected, s != .connected { onLinkLost?() }
        link = s
        if s != .connected, source == .bike { endSource() }
    }

    // MARK: Frames

    private func feed(_ plain: [UInt8], from src: Source) {
        if src == .bike, demo != nil { return }          // the demo bike holds the screen until it's stopped
        let now = Date()
        guard FrameDecoder.decode(plain, into: &telemetry, at: now, model: profile) else { return }
        if source != src { source = src }
        lastFrameAt = now
        frameTimes.append(now)
        frameTimes.removeAll { now.timeIntervalSince($0) > 2 }
        framesPerSecond = Double(frameTimes.count) / 2
        if let thr = telemetry.value(Field.throttlePct), plain[1] == Frame.idLive {
            throttleTrace.append((now, thr, telemetry[Field.brake] == 1))
            throttleTrace.removeAll { now.timeIntervalSince($0.t) > 10 }
        }
        for f in telemetryListeners { f(telemetry, now) }
    }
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
}
