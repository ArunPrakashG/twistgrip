import CoreBluetooth
import TwistgripProtocol
import UIKit

/// One CoreBluetooth central for the bike. Everything inside runs on `queue`.
///
/// The cluster is silent until it gets a 5B 4A and stops streaming about 9 s after the last one, so the link sends
/// one every 2 s. Writes are only the 5B 4A keep-alive and the rider-name display frame (hard rule 1).
///
/// In the background the next keep-alive is chained off the ack of the last one, and background location (opt-in,
/// only while a ride records) keeps the app awake. Neither has been checked on a real bike with an iPhone yet.
final class BikeLink: NSObject {
    static let restoreID = "twistgrip.central"
    static let service = CBUUID(string: Frame.serviceUUID)
    static let rxUUID = CBUUID(string: Frame.rxUUID)   // notify
    static let txUUID = CBUUID(string: Frame.txUUID)   // write with response
    /// A write with no ack after this is given up on, so the cadence never stalls.
    static let ackTimeout: TimeInterval = 3
    /// How long a pairing looks for a cluster.
    static let scanLimit: TimeInterval = 30
    /// iOS never gives up on a connection by itself, so a bike that was just seen gets this long to answer.
    static let connectLimit: TimeInterval = 12
    /// From connected to notifications on. Long enough to read and accept a pairing request from iOS.
    static let setUpLimit: TimeInterval = 30
    /// Tries in a row before the rider is told it isn't working.
    static let tries = 3

    /// How far the link has got. `idle` is also the pause before another try.
    private enum Phase { case idle, scanning, connecting, settingUp, ready }

    /// Plain (un-XORed) frames, on the Bluetooth queue.
    var onFrame: (([UInt8]) -> Void)?
    var onState: ((LinkState) -> Void)?

    private let queue = DispatchQueue(label: "twistgrip.ble")
    private let defaults = UserDefaults.standard
    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    private var tx: CBCharacteristic?
    private var key: UInt8 = Frame.defaultKey
    private var layout: ModelProfile.StatusLayout = .callStateAt15
    private var lastSentAt: Date?
    private var writeInFlight = false
    private var chainScheduled = false
    /// The rider asked for a bike and hasn't got one yet.
    private var pairing = false
    private var phase = Phase.idle
    /// Tries since the link last held.
    private var failures = 0
    private var gotData = false
    /// The link held: data came, or it stayed up without any, as it does with the ignition off.
    private var settled = false
    /// The one thing waiting on the clock: the current step's limit, or the next try.
    private var pending: DispatchWorkItem?
    private var pendingDisplay: [[UInt8]] = []
    private var timer: DispatchSourceTimer?
    private var state: LinkState = .noBike { didSet { if state != oldValue { let s = state; onState?(s) } } }

    private var savedID: UUID? {
        get { defaults.string(forKey: "bikeID").flatMap(UUID.init(uuidString:)) }
        set { defaults.set(newValue?.uuidString, forKey: "bikeID") }
    }

    var hasSavedBike: Bool { savedID != nil }

    override init() {
        super.init()
        let saved = savedID != nil
        // Created at launch only when a bike is saved, so iOS can hand back a restored link and the Bluetooth
        // prompt doesn't show before the rider asks to pair.
        if saved { queue.async { self.makeCentral() } }
    }

    private func makeCentral() {
        guard central == nil else { return }
        central = CBCentralManager(delegate: self, queue: queue, options: [
            CBCentralManagerOptionRestoreIdentifierKey: Self.restoreID,
        ])
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + Frame.keepAliveInterval, repeating: Frame.keepAliveInterval)
        t.setEventHandler { [weak self] in self?.sendKeepAlive() }
        t.resume()
        timer = t
    }

    // MARK: Controls (any thread)

    func configure(profile: ModelProfile) {
        queue.async {
            self.key = profile.key
            self.layout = profile.statusLayout
        }
    }

    /// Scan for the bike and remember the first one that connects. Asking again while that is under way changes
    /// nothing: starting over would throw away the connection being made.
    func pair() {
        queue.async {
            guard !self.pairing, !self.state.busy, self.state != .connected else { return }
            LinkLog.add("pair")
            self.pairing = true
            self.failures = 0
            guard self.central != nil else { self.makeCentral(); return }   // scans once Bluetooth reports on
            self.drop()
            if self.central.state == .poweredOn { self.scan() }
        }
    }

    func forget() {
        queue.async {
            LinkLog.add("forget")
            self.drop()
            self.savedID = nil
            self.pairing = false
            self.failures = 0
            self.state = .noBike
        }
    }

    /// Show `name` under WELCOME on the cluster: TVS sends it five times, 400 ms apart.
    func sendRiderName(_ name: String) {
        let text = ClusterFrames.clusterText(name)
        guard !text.isEmpty else { return }
        queue.async {
            self.pendingDisplay = Array(repeating: ClusterFrames.riderName(text), count: 5)
            self.drainDisplay()
        }
    }

    // MARK: Writes

    private func write(_ plain: [UInt8]) {
        guard let p = peripheral, p.state == .connected, let tx else { return }
        // Only these two frame types ever reach the bike.
        precondition(plain[0] == Frame.startCluster && (plain[1] == Frame.idPhoneStatus || plain[1] == ClusterFrames.idRiderName))
        var f = plain
        Frame.xor(&f, key: key)
        p.writeValue(Data(f), for: tx, type: .withResponse)
    }

    private func sendKeepAlive() {
        guard phase == .ready else { return }
        let now = Date()
        if writeInFlight, let s = lastSentAt, now.timeIntervalSince(s) < Self.ackTimeout { return }
        if let s = lastSentAt, now.timeIntervalSince(s) < Frame.keepAliveInterval - 0.3 { return }
        write(Frame.phoneStatus(at: now, layout: layout))
        writeInFlight = true
        lastSentAt = now
    }

    private func drainDisplay() {
        guard !pendingDisplay.isEmpty, phase == .ready else { return }
        write(pendingDisplay.removeFirst())
        if !pendingDisplay.isEmpty {
            queue.asyncAfter(deadline: .now() + 0.4) { [weak self] in self?.drainDisplay() }
        }
    }

    /// In the background a timer doesn't fire, so each ack wakes the app to send the next keep-alive.
    private func scheduleChain() {
        guard !chainScheduled else { return }
        chainScheduled = true
        BackgroundTime.begin("keepalive")
        queue.asyncAfter(deadline: .now() + Frame.keepAliveInterval) { [weak self] in
            guard let self else { return }
            self.chainScheduled = false
            self.sendKeepAlive()
            BackgroundTime.end("keepalive")
        }
    }

    // MARK: Plumbing

    /// Run `f` on the queue after `delay`, unless the link moves on first.
    private func after(_ delay: TimeInterval, _ f: @escaping () -> Void) {
        pending?.cancel()
        let item = DispatchWorkItem(block: f)
        pending = item
        queue.asyncAfter(deadline: .now() + delay, execute: item)
    }

    private func scan() {
        phase = .scanning
        // A retry keeps saying "Connecting", so the text doesn't flicker between tries.
        if failures == 0 { state = pairing ? .searching : .waiting }
        central.scanForPeripherals(withServices: [Self.service], options: nil)
        if pairing { after(Self.scanLimit) { [weak self] in self?.failed(.notFound, "no cluster seen") } }
    }

    private func connect(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        phase = .connecting
        central.connect(p, options: nil)
        if pairing {
            state = .connecting
            after(Self.connectLimit) { [weak self] in self?.failed(.noAnswer, "no answer to connect") }
        } else if failures == 0 {
            // Pending until the bike is in range: iOS completes it when the cluster wakes.
            state = .waiting
        } else {
            after(Self.connectLimit) { [weak self] in
                self?.failures = 0
                self?.state = .waiting
            }
        }
    }

    private func reconnectSaved() {
        guard peripheral == nil, let id = savedID else { return }
        if let p = central.retrievePeripherals(withIdentifiers: [id]).first {
            connect(p)
        } else {
            scan()
        }
    }

    private func setUp(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        phase = .settingUp
        if failures < Self.tries { state = .connecting }
        after(Self.setUpLimit) { [weak self] in self?.failed(.noData, "set-up not finished") }
        p.discoverServices([Self.service])
    }

    private func ready(_ p: CBPeripheral) {
        LinkLog.add("connected")
        phase = .ready
        pairing = false
        savedID = p.identifier
        writeInFlight = false
        lastSentAt = nil
        gotData = false
        settled = false
        state = .connected
        after(Self.connectLimit) { [weak self] in
            LinkLog.add("no data yet")
            self?.settled = true
            self?.failures = 0
        }
        sendKeepAlive()
        if let name = defaults.string(forKey: Prefs.riderName), !name.isEmpty {
            pendingDisplay = Array(repeating: ClusterFrames.riderName(name), count: 5)
            queue.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.drainDisplay() }
        }
    }

    /// This try is over. Let go of it, then start another after a pause, or tell the rider.
    private func failed(_ trouble: LinkTrouble, _ why: String) {
        failures += 1
        LinkLog.add("try \(failures) failed: \(why)")
        drop()
        if pairing, trouble == .notFound || failures >= Self.tries {
            pairing = false
            state = .failed(trouble)
            return
        }
        if failures >= Self.tries { state = .failed(trouble) }
        BackgroundTime.begin("retry")
        after(min(pow(2, Double(failures - 1)), 8)) { [weak self] in
            guard let self else { return }
            if self.central.state == .poweredOn {
                if self.pairing { self.scan() } else { self.reconnectSaved() }
            }
            BackgroundTime.end("retry")
        }
    }

    /// Let go of the current try, if there is one. The disconnect iOS then reports is ours, and is ignored.
    private func drop() {
        pending?.cancel()
        pending = nil
        BackgroundTime.end("retry")
        if let central, central.state == .poweredOn {
            central.stopScan()
            if let p = peripheral { central.cancelPeripheralConnection(p) }
        }
        peripheral = nil
        tx = nil
        writeInFlight = false
        chainScheduled = false
        phase = .idle
    }

    /// iOS can hand back a different object for the same bike, so compare identifiers.
    private func isOurs(_ p: CBPeripheral) -> Bool { peripheral?.identifier == p.identifier }

    /// What an error from iOS means for the rider, or nil when it says nothing more than "it failed".
    private func trouble(in error: Error?) -> LinkTrouble? {
        switch error {
        case let e as CBError where [.peerRemovedPairingInformation, .encryptionTimedOut].contains(e.code): return .pairing
        case let e as CBATTError where [.insufficientAuthentication, .insufficientEncryption].contains(e.code): return .pairing
        default: return nil
        }
    }

    private func describe(_ error: Error?) -> String {
        guard let e = error as NSError? else { return "no error given" }
        return "\(e.domain) \(e.code)"
    }
}

extension BikeLink: CBCentralManagerDelegate {
    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        if let p = (dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first {
            peripheral = p
            p.delegate = self
        }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        LinkLog.add(central.state == .poweredOn ? "bluetooth on" : "bluetooth not ready, state \(central.state.rawValue)")
        switch central.state {
        case .poweredOn:
            if pairing {
                drop()
                failures = 0
                scan()
            } else if let p = peripheral {      // handed back by iOS after a relaunch
                if p.state == .connected { setUp(p) } else { connect(p) }
            } else {
                reconnectSaved()
            }
        case .unauthorized:
            drop()
            state = .bluetoothNotAllowed
        default:
            drop()                              // its peripherals are no use once Bluetooth goes away
            state = savedID == nil && !pairing ? .noBike : .bluetoothOff
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData ad: [String: Any], rssi: NSNumber) {
        // A scan only runs while pairing, or when iOS no longer knows the saved bike.
        guard phase == .scanning, pairing || savedID == p.identifier else { return }
        LinkLog.add("found, signal \(rssi)")
        central.stopScan()
        connect(p)
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        guard isOurs(p), phase == .connecting else {
            if !isOurs(p) {                     // it answered after being given up on
                LinkLog.add("answered too late")
                central.cancelPeripheralConnection(p)
            }
            return
        }
        LinkLog.add("link up")
        setUp(p)
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        guard isOurs(p), phase == .connecting else { return }
        failed(trouble(in: error) ?? .noAnswer, "connect refused, \(describe(error))")
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral,
                        timestamp: CFAbsoluteTime, isReconnecting: Bool, error: Error?) {
        guard isOurs(p), phase == .settingUp || phase == .ready else { return }
        guard phase == .ready, settled else {
            failed(trouble(in: error) ?? .dropped, "dropped, \(describe(error))")
            return
        }
        LinkLog.add("disconnected, \(describe(error))")
        pending?.cancel()
        tx = nil
        writeInFlight = false
        chainScheduled = false
        connect(p)
    }
}

extension BikeLink: CBPeripheralDelegate {
    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard isOurs(p), phase == .settingUp else { return }
        guard let s = p.services?.first(where: { $0.uuid == Self.service }) else {
            failed(trouble(in: error) ?? .noData, "no cluster service, \(describe(error))")
            return
        }
        p.discoverCharacteristics([Self.rxUUID, Self.txUUID], for: s)
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        guard isOurs(p), phase == .settingUp else { return }
        let chars = s.characteristics ?? []
        tx = chars.first { $0.uuid == Self.txUUID }
        guard let rx = chars.first(where: { $0.uuid == Self.rxUUID }), tx != nil else {
            failed(trouble(in: error) ?? .noData, "characteristics missing, \(describe(error))")
            return
        }
        // Already on after a relaunch: iOS has no change to report, so don't wait for one.
        if rx.isNotifying { ready(p) } else { p.setNotifyValue(true, for: rx) }
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor c: CBCharacteristic, error: Error?) {
        guard isOurs(p), phase == .settingUp, c.uuid == Self.rxUUID else { return }
        if c.isNotifying { ready(p) } else { failed(trouble(in: error) ?? .noData, "notifications refused, \(describe(error))") }
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        guard error == nil, c.uuid == Self.rxUUID, var f = c.value.map(Array.init), f.count == Frame.size else { return }
        if !gotData, phase == .ready {
            LinkLog.add("data")
            gotData = true
            settled = true
            failures = 0
            pending?.cancel()
        }
        Frame.xor(&f, key: key)
        onFrame?(f)
        // The stream is itself a wake-up: keep the cadence from here too.
        if lastSentAt.map({ Date().timeIntervalSince($0) >= Frame.keepAliveInterval }) ?? true { sendKeepAlive() }
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor c: CBCharacteristic, error: Error?) {
        if let error, !settled { LinkLog.add("write refused, \(describe(error))") }
        writeInFlight = false
        scheduleChain()
    }
}

/// Asks iOS for a little time so the next keep-alive fits inside one background wake. Main queue inside.
enum BackgroundTime {
    @MainActor private static var tasks: [String: UIBackgroundTaskIdentifier] = [:]

    static func begin(_ name: String) {
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                guard tasks[name] == nil else { return }
                tasks[name] = UIApplication.shared.beginBackgroundTask(withName: name) { end(name) }
            }
        }
    }

    static func end(_ name: String) {
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                if let id = tasks.removeValue(forKey: name) { UIApplication.shared.endBackgroundTask(id) }
            }
        }
    }
}
