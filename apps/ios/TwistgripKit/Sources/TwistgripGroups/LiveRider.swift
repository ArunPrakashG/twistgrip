import Foundation

/// A rider as the live screen shows them. A nil gap means there's nothing to measure yet.
public struct LiveRider: Equatable, Identifiable, Sendable {
    public let user, name: String
    public let lead, sweep, me: Bool
    public let place: LiveFrames.Place
    public var id: UInt8 { place.short }

    public init(_ m: LiveFrames.Member, _ p: LiveFrames.Place, me: Bool) {
        user = m.user; name = m.name; lead = m.lead; sweep = m.sweep; self.me = me; place = p
    }

    /// "1.2 km ahead". Another road gets no direction: there's no shared line to be ahead on. With no signal the
    /// distance is to where they were last heard from, so it says how long ago that was.
    public var gapText: String {
        guard place.status == .noSignal, place.gapM != nil, let age = place.ageS else { return placeText }
        return "Last seen \(Self.ageText(age)) ago, " + placeText.prefix(1).lowercased() + placeText.dropFirst()
    }

    private static func ageText(_ s: Int) -> String { s >= 60 ? "\(s / 60) min" : "\(s) s" }

    private var placeText: String {
        guard let gap = place.gapM else { return place.ageS == nil ? "Waiting for a position" : "Distance not known yet" }
        let a = abs(gap)
        let size = a >= 1000 ? String(format: a >= 100_000 ? "%.0f km" : "%.1f km", Double(a) / 1000) : "\(a) m"
        if place.otherRoad { return "On another road, about \(size) away" }
        return gap > 0 ? "\(size) ahead" : gap < 0 ? "\(size) behind" : "Right with you"
    }

    /// The same, said to the rider: "240 m behind you". Nil when there's nothing to measure.
    public var whereText: String? {
        guard place.gapM != nil else { return nil }
        let t = gapText
        return t.hasSuffix(" behind") ? t + " you" : t.hasSuffix(" ahead") ? t + " of you" : t
    }

    /// No signal says when they were last heard from, so it can't be read as stopped.
    public var statusText: String {
        switch place.status {
        case .moving: return "\(place.speedKmh) km/h"
        case .stopped: return "Stopped"
        case .engineOff: return "Engine off"
        case .noSignal:
            guard let age = place.ageS else { return "Not connected yet" }
            // The line with the distance says since when.
            return place.gapM == nil ? "No signal for \(Self.ageText(age))" : "No signal"
        }
    }
}

/// The few things worth saying to a rider while riding: someone has stopped for a while, fallen well behind, or is low
/// on fuel. One at a time, and never about no signal, which usually means a tunnel or a dead zone.
public struct RideAlerts: Sendable {
    private static let stoppedS: TimeInterval = 120
    private static let behindM = 2_000
    private var stoppedSince: [UInt8: Date] = [:]
    private var saidStopped: Set<UInt8> = [], saidBehind: Set<UInt8> = [], saidFuel: Set<UInt8> = []

    public init() {}

    public mutating func onRoom(_ riders: [LiveRider], now: Date) -> String? {
        var out: String?
        for r in riders where !r.me {
            switch r.place.status {
            case .stopped, .engineOff:
                let since = stoppedSince[r.id] ?? now
                stoppedSince[r.id] = since
                if now.timeIntervalSince(since) >= Self.stoppedS, saidStopped.insert(r.id).inserted { out = out ?? "\(r.name) stopped" }
            case .moving:
                stoppedSince[r.id] = nil
                saidStopped.remove(r.id)
            case .noSignal: break
            }
            if let gap = r.place.gapM, !r.place.otherRoad {
                if gap <= -Self.behindM, saidBehind.insert(r.id).inserted { out = out ?? "\(r.name) fell behind" }
                else if abs(gap) < Self.behindM / 2 { saidBehind.remove(r.id) }
            }
            if r.place.fuelLow, saidFuel.insert(r.id).inserted { out = out ?? "\(r.name) low fuel" }
        }
        return out
    }
}
