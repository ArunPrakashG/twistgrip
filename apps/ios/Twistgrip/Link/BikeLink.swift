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
    private var pairing = false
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

    /// Scan for the bike and remember the first one that advertises the cluster's service.
    func pair() {
        queue.async {
            self.pairing = true
            if self.central == nil { self.makeCentral(); return }   // scans once Bluetooth reports on
            self.startPairScan()
        }
    }

    func forget() {
        queue.async {
            if let p = self.peripheral { self.central?.cancelPeripheralConnection(p) }
            self.central?.stopScan()
            self.peripheral = nil
            self.tx = nil
            self.savedID = nil
            self.pairing = false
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
        guard tx != nil else { return }
        let now = Date()
        if writeInFlight, let s = lastSentAt, now.timeIntervalSince(s) < Self.ackTimeout { return }
        if let s = lastSentAt, now.timeIntervalSince(s) < Frame.keepAliveInterval - 0.3 { return }
        write(Frame.phoneStatus(at: now, layout: layout))
        writeInFlight = true
        lastSentAt = now
    }

    private func drainDisplay() {
        guard !pendingDisplay.isEmpty, tx != nil else { return }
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

    private func startPairScan() {
        guard central.state == .poweredOn else { return }
        state = .searching
        central.scanForPeripherals(withServices: [Self.service], options: nil)
    }

    private func connect(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        // Pending until the bike is in range: iOS completes it when the cluster wakes.
        central.connect(p, options: [CBConnectPeripheralOptionEnableAutoReconnect: true])
        state = .connecting
    }

    private func reconnectSaved() {
        guard peripheral == nil, let id = savedID else { return }
        if let p = central.retrievePeripherals(withIdentifiers: [id]).first {
            connect(p)
        } else {
            state = .searching
            central.scanForPeripherals(withServices: [Self.service], options: nil)
        }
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
        switch central.state {
        case .poweredOn:
            if pairing { startPairScan(); return }
            if let p = peripheral {
                if p.state == .connected { state = .connected; p.discoverServices([Self.service]) } else { connect(p) }
            } else {
                reconnectSaved()
            }
        case .unauthorized:
            state = .bluetoothNotAllowed
        default:
            tx = nil
            writeInFlight = false
            state = savedID == nil && !pairing ? .noBike : .bluetoothOff
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData ad: [String: Any], rssi: NSNumber) {
        // A scan only runs while pairing, or when iOS no longer knows the saved bike.
        if pairing || savedID == p.identifier || savedID == nil {
            pairing = false
            central.stopScan()
            savedID = p.identifier
            connect(p)
        }
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        p.discoverServices([Self.service])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        connect(p)
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral,
                        timestamp: CFAbsoluteTime, isReconnecting: Bool, error: Error?) {
        tx = nil
        writeInFlight = false
        chainScheduled = false
        guard peripheral === p, savedID != nil else { return }
        if isReconnecting { state = .connecting } else { connect(p) }
    }
}

extension BikeLink: CBPeripheralDelegate {
    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let s = p.services?.first(where: { $0.uuid == Self.service }) else { return }
        p.discoverCharacteristics([Self.rxUUID, Self.txUUID], for: s)
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        let chars = s.characteristics ?? []
        tx = chars.first { $0.uuid == Self.txUUID }
        guard let rx = chars.first(where: { $0.uuid == Self.rxUUID }), tx != nil else { return }
        p.setNotifyValue(true, for: rx)
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor c: CBCharacteristic, error: Error?) {
        guard error == nil else { return }
        state = .connected
        writeInFlight = false
        lastSentAt = nil
        sendKeepAlive()
        if let name = defaults.string(forKey: Prefs.riderName), !name.isEmpty {
            pendingDisplay = Array(repeating: ClusterFrames.riderName(name), count: 5)
            queue.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.drainDisplay() }
        }
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        guard error == nil, c.uuid == Self.rxUUID, var f = c.value.map(Array.init), f.count == Frame.size else { return }
        Frame.xor(&f, key: key)
        onFrame?(f)
        // The stream is itself a wake-up: keep the cadence from here too.
        if lastSentAt.map({ Date().timeIntervalSince($0) >= Frame.keepAliveInterval }) ?? true { sendKeepAlive() }
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor c: CBCharacteristic, error: Error?) {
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
