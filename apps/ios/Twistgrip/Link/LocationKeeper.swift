import CoreLocation
import Observation

/// GPS for a ride's route. Runs only while a ride records (hard rule 2), never otherwise.
/// With the rider's opt-in it keeps running in the background, which is also what keeps the bike link awake.
@MainActor
@Observable
final class LocationKeeper: NSObject, CLLocationManagerDelegate {
    @ObservationIgnored private let manager = CLLocationManager()
    @ObservationIgnored private var session: CLBackgroundActivitySession?
    private(set) var last: CLLocation?
    private(set) var running = false
    @ObservationIgnored private var fixListeners: [(CLLocation) -> Void] = []
    /// Called for every fix that's kept.
    func addFixListener(_ f: @escaping (CLLocation) -> Void) { fixListeners.append(f) }

    override init() {
        super.init()
        manager.delegate = self
        manager.pausesLocationUpdatesAutomatically = false
        manager.activityType = .automotiveNavigation
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = 5
        authorization = manager.authorizationStatus
    }

    var background: Bool { UserDefaults.standard.bool(forKey: Prefs.backgroundLocation) }

    private(set) var authorization: CLAuthorizationStatus = .notDetermined

    func requestWhenInUse() { manager.requestWhenInUseAuthorization() }
    func requestAlways() { manager.requestAlwaysAuthorization() }

    func start() {
        guard !running else { return }
        switch manager.authorizationStatus {
        case .authorizedAlways, .authorizedWhenInUse: break
        default: return   // a ride without a route, rather than a prompt in the middle of riding
        }
        running = true
        last = nil
        if background {
            manager.allowsBackgroundLocationUpdates = true
            manager.showsBackgroundLocationIndicator = true
            session = CLBackgroundActivitySession()
        }
        manager.startUpdatingLocation()
    }

    func stop() {
        guard running else { return }
        running = false
        manager.stopUpdatingLocation()
        manager.allowsBackgroundLocationUpdates = false
        session?.invalidate()
        session = nil
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let l = locations.last, l.horizontalAccuracy >= 0, l.horizontalAccuracy < 50 else { return }
        MainActor.assumeIsolated {
            self.last = l
            for f in self.fixListeners { f(l) }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let s = manager.authorizationStatus
        MainActor.assumeIsolated { self.authorization = s }
    }
}
