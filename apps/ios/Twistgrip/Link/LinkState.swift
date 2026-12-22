/// How the Bluetooth link to the bike stands.
enum LinkState: Equatable {
    case noBike
    case bluetoothOff
    case bluetoothNotAllowed
    /// The rider asked to pair and the phone is scanning for a cluster.
    case searching
    /// The bike is there and the link is being set up.
    case connecting
    case connected
    /// A saved bike that isn't answering: asleep, or out of range. iOS connects when it comes back.
    case waiting
    /// Several tries in a row went wrong. Pairing stops here; a saved bike is still being retried.
    case failed(LinkTrouble)

    /// Working on it: asking again now would only start the same thing over.
    var busy: Bool { self == .searching || self == .connecting }

    var text: String {
        switch self {
        case .noBike: return "No bike paired"
        case .bluetoothOff: return "Bluetooth is off"
        case .bluetoothNotAllowed: return "Bluetooth not allowed"
        case .searching: return "Looking for your bike"
        case .connecting: return "Connecting"
        case .connected: return "Connected"
        case .waiting: return "Not connected"
        case .failed(let trouble): return trouble.title
        }
    }
}

/// What went wrong, as far as the phone can tell, and what a rider can try.
enum LinkTrouble: Equatable {
    /// The scan saw no cluster.
    case notFound
    /// The cluster is advertising, but iOS never finished connecting to it.
    case noAnswer
    /// Connected, then the bike or iOS ended it before any data came.
    case dropped
    /// iOS and the bike disagree about a Bluetooth pairing.
    case pairing
    /// Connected, but the cluster's data service didn't open.
    case noData

    var title: String {
        switch self {
        case .notFound: return "No bike found"
        case .noAnswer: return "Found your bike, but it didn't connect"
        case .dropped: return "The connection kept dropping"
        case .pairing: return "iPhone and the bike couldn't pair"
        case .noData: return "Connected, but no data came"
        }
    }

    var advice: String {
        switch self {
        case .notFound:
            return "Switch the ignition on, hold the phone next to the cluster and try again."
        case .noAnswer, .dropped, .noData:
            return "If you have TVS Connect, open it, close it fully, then try again here. If that doesn't help, turn Bluetooth off and on in iPhone Settings and switch the ignition off and on."
        case .pairing:
            return "If iPhone asks to pair, tap Pair. If it doesn't ask, open Bluetooth in iPhone Settings, forget the bike if it's listed, and try again."
        }
    }
}
