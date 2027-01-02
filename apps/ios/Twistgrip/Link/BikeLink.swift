import CoreBluetooth
import TwistgripProtocol
import UIKit

/// One CoreBluetooth central for the rider's bikes. Everything inside runs on `queue`.
///
/// With no bike connected it waits for every paired one at once, and the first to wake is the one it talks to: the
/// others are let go of until that one is off again.
///
/// The cluster is silent until it gets a 5B 4A and stops streaming about 9 s after the last one, so the link sends
/// one every 2 s. Writes are only the 5B 4A keep-alive and two display frames, the rider's name and the next turn of a
/// planned route (hard rule 1). The display frames go only to a model they are known to be right for.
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
    /// Connected and set up, with what this phone knows the bike by, and whether the rider had just asked for one.
    /// Called before `onState` says connected, so the app is on the right bike when its data comes.
    var onReady: ((UUID, Bool) -> Void)?

    private let queue = DispatchQueue(label: "twistgrip.ble")
    private let defaults = UserDefaults.standard
    private var central: CBCentralManager!
    /// The bike being paired, set up or talked to.
    private var peripheral: CBPeripheral?
    /// Paired bikes with a connection asked for, which iOS completes when one comes in range.
    private var waiting: [UUID: CBPeripheral] = [:]
    /// Handed back by iOS after a relaunch, until Bluetooth reports on.
    private var restored: [CBPeripheral] = []
    /// Every bike met before, and the ones to connect to by itself.
    private var profiles: [UUID: ModelProfile]
    private var paired: Set<UUID>
    /// What a bike not met before is taken for.
    private var wanted = Models.default
    private var tx: CBCharacteristic?
    private var key: UInt8 = Frame.defaultKey
    private var layout: ModelProfile.StatusLayout = .callStateAt15
    private var takesDisplay = false
    private var lastSentAt: Date?
    private var writeInFlight = false
    private var chainScheduled = false
    /// The rider asked for a bike and hasn't got one yet.
    private var pairing = false
    /// It has to be another one than the bikes already paired.
    private var another = false
    private var phase = Phase.idle
    /// Tries since the link last held.
    private var failures = 0
    private var gotData = false
    /// The link held: data came, or it stayed up without any, as it does with the ignition off.
    private var settled = false
    /// The one thing waiting on the clock: the current step's limit, or the next try.
    private var pending: DispatchWorkItem?
    private var pendingDisplay: [[UInt8]] = []
    /// The next turn, for as long as there is one to show.
    private var turn: [UInt8]?
    private var turnSentAt: Date?
    private var turnInFlight = false
    /// The cluster was shown a turn and hasn't been told it is over.
    private var turnShown = false
    private var timer: DispatchSourceTimer?
    private var state: LinkState = .noBike { didSet { if state != oldValue { let s = state; onState?(s) } } }

    init(profiles: [UUID: ModelProfile], paired: Set<UUID>) {
        self.profiles = profiles
        self.paired = paired
        super.init()
        // Created at launch only when a bike is paired, so iOS can hand back a restored link and the Bluetooth
        // prompt doesn't show before the rider asks to pair.
        if !paired.isEmpty { queue.async { self.makeCentral() } }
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

    /// The bikes to wait for, and how each is talked to. Said again whenever that changes.
    func know(_ profiles: [UUID: ModelProfile], paired: Set<UUID>) {
        queue.async {
            self.profiles = profiles
            let gone = self.paired.subtracting(paired)
            self.paired = paired
            if !gone.isEmpty { LinkLog.add("forget") }
            for (id, p) in self.waiting where gone.contains(id) {
                self.waiting[id] = nil
                if self.central?.state == .poweredOn { self.central.cancelPeripheralConnection(p) }
            }
            guard !self.pairing else { return }
            if let p = self.peripheral {
                if paired.contains(p.identifier) { self.configure(p); return }
                self.drop()
                self.failures = 0
            }
            if paired.isEmpty {
                self.drop()
                self.failures = 0
                self.state = .noBike
            } else if self.central?.state == .poweredOn, self.pending == nil {
                self.waitForAll()
            }
        }
    }

    private func configure(_ p: CBPeripheral) {
        let m = (pairing && another ? nil : profiles[p.identifier]) ?? wanted
        key = m.key
        layout = m.statusLayout
        takesDisplay = m.clusterFeatures
    }

    /// Scan for a bike and remember the first one that connects. Asking again while that is under way changes
    /// nothing: starting over would throw away the connection being made.
    func pair(as profile: ModelProfile, another: Bool = false) {
        queue.async {
            guard !self.pairing, !self.state.busy, self.state != .connected else { return }
            LinkLog.add(another ? "pair another" : "pair")
            self.pairing = true
            self.another = another
            self.wanted = profile
            self.failures = 0
            guard self.central != nil else { self.makeCentral(); return }   // scans once Bluetooth reports on
            self.drop()
            if self.central.state == .poweredOn { self.scan() }
        }
    }

    /// The rider gave up on adding a bike: back to waiting for the ones they have.
    func stopPairing() {
        queue.async {
            guard self.phase != .ready else { return }
            LinkLog.add("pairing stopped")
            self.drop()
            self.pairing = false
            self.failures = 0
            guard self.central?.state == .poweredOn else { return }
            self.waitForAll()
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

    /// The next turn on the cluster, or nil when there is none to show. It is repeated until this changes.
    func showTurn(_ plain: [UInt8]?) {
        queue.async {
            guard plain != self.turn else { return }
            self.turn = plain
            self.sendTurn()
        }
    }

    // MARK: Writes

    private func write(_ plain: [UInt8]) {
        guard let p = peripheral, p.state == .connected, let tx else { return }
        precondition(ClusterFrames.mayWrite(plain))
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
        guard !pendingDisplay.isEmpty, phase == .ready, takesDisplay else { return }
        write(pendingDisplay.removeFirst())
        if !pendingDisplay.isEmpty {
            queue.asyncAfter(deadline: .now() + 0.4) { [weak self] in self?.drainDisplay() }
        }
    }

    /// Driven by the bike's own frames, about ten a second, so it goes on in the background and ends with the stream.
    /// One at a time: on a slow link the keep-alive must not wait behind a row of turns.
    private func sendTurn() {
        guard phase == .ready, takesDisplay, turn != nil || turnShown else { return }
        let since = turnSentAt.map { Date().timeIntervalSince($0) } ?? .infinity
        guard since >= (turnInFlight ? Self.ackTimeout : Nav.repeatInterval) else { return }
        write(turn ?? ClusterFrames.navOff)
        turnShown = turn != nil
        turnInFlight = true
        turnSentAt = Date()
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
        if failures == 0 { state = .searching }
        central.scanForPeripherals(withServices: [Self.service], options: nil)
        after(Self.scanLimit) { [weak self] in self?.failed(.notFound, "no cluster seen") }
    }

    /// Pairing: this is the bike.
    private func connect(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        phase = .connecting
        central.connect(p, options: nil)
        state = .connecting
        after(Self.connectLimit) { [weak self] in self?.failed(.noAnswer, "no answer to connect") }
    }

    /// Ask iOS for every paired bike. Each stays pending until that bike's cluster wakes in range. Safe to repeat.
    private func waitForAll() {
        guard peripheral == nil else { return }
        guard !paired.isEmpty else { state = .noBike; return }
        phase = .connecting
        let missing = paired.subtracting(waiting.keys)
        for p in central.retrievePeripherals(withIdentifiers: Array(missing)) { wait(for: p) }
        // One iOS no longer knows can still be seen when it is on.
        if paired.count > waiting.count { central.scanForPeripherals(withServices: [Self.service], options: nil) }
        if failures == 0 {
            state = .waiting
        } else {
            after(Self.connectLimit) { [weak self] in
                self?.pending = nil
                self?.failures = 0
                self?.state = .waiting
            }
        }
    }

    private func wait(for p: CBPeripheral) {
        waiting[p.identifier] = p
        p.delegate = self
        central.connect(p, options: nil)
    }

    /// Stop waiting for the bikes other than `p`.
    private func letGo(except p: CBPeripheral?) {
        for (id, w) in waiting where id != p?.identifier { central.cancelPeripheralConnection(w) }
        waiting = [:]
    }

    private func setUp(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        phase = .settingUp
        configure(p)
        if failures < Self.tries { state = .connecting }
        after(Self.setUpLimit) { [weak self] in self?.failed(.noData, "set-up not finished") }
        p.discoverServices([Self.service])
    }

    private func ready(_ p: CBPeripheral) {
        LinkLog.add("connected")
        phase = .ready
        let fresh = pairing
        pairing = false
        if fresh, another || profiles[p.identifier] == nil { profiles[p.identifier] = wanted }
        paired.insert(p.identifier)
        onReady?(p.identifier, fresh)
        writeInFlight = false
        lastSentAt = nil
        (turnSentAt, turnInFlight, turnShown) = (nil, false, false)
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
            self.pending = nil
            if self.central.state == .poweredOn {
                if self.pairing { self.scan() } else { self.waitForAll() }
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
            letGo(except: nil)
        }
        peripheral = nil
        waiting = [:]
        restored = []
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
        restored = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        for p in restored { p.delegate = self }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        LinkLog.add(central.state == .poweredOn ? "bluetooth on" : "bluetooth not ready, state \(central.state.rawValue)")
        switch central.state {
        case .poweredOn:
            if pairing {
                drop()
                failures = 0
                scan()
            } else {
                let back = restored             // handed back by iOS after a relaunch
                restored = []
                let live = back.first { $0.state == .connected && paired.contains($0.identifier) }
                for p in back where p !== live {
                    if live == nil, paired.contains(p.identifier) { wait(for: p) } else { central.cancelPeripheralConnection(p) }
                }
                if let live { setUp(live) } else { waitForAll() }
            }
        case .unauthorized:
            drop()
            state = .bluetoothNotAllowed
        default:
            drop()                              // its peripherals are no use once Bluetooth goes away
            state = paired.isEmpty && !pairing ? .noBike : .bluetoothOff
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData ad: [String: Any], rssi: NSNumber) {
        if pairing {
            guard phase == .scanning, !(another && paired.contains(p.identifier)) else { return }
            LinkLog.add("found, signal \(rssi)")
            central.stopScan()
            connect(p)
        } else if phase == .connecting, peripheral == nil, paired.contains(p.identifier), waiting[p.identifier] == nil {
            // A paired bike iOS had lost track of.
            LinkLog.add("found, signal \(rssi)")
            wait(for: p)
            if waiting.count == paired.count { central.stopScan() }
        }
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        // The first paired bike to answer.
        if !pairing, phase == .connecting, peripheral == nil, waiting[p.identifier] != nil {
            LinkLog.add("link up")
            central.stopScan()
            letGo(except: p)
            setUp(p)
            return
        }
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
        guard isOurs(p) || waiting[p.identifier] != nil, phase == .connecting else { return }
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
        pending = nil
        peripheral = nil
        tx = nil
        writeInFlight = false
        chainScheduled = false
        waitForAll()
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
        guard error == nil, isOurs(p), c.uuid == Self.rxUUID, var f = c.value.map(Array.init), f.count == Frame.size else { return }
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
        sendTurn()
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor c: CBCharacteristic, error: Error?) {
        guard isOurs(p) else { return }
        if let error, !settled { LinkLog.add("write refused, \(describe(error))") }
        writeInFlight = false
        turnInFlight = false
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
