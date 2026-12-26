import Foundation

/// How long a signal stands. A call for help stands until it's taken back or the ride ends.
private func stands(_ kind: SignalKind, _ at: Date, _ now: Date) -> Bool { kind == .help || now.timeIntervalSince(at) < SignalBook.standsS }

/// Another rider's signal.
public struct RiderSignal: Equatable, Sendable {
    public let kind: SignalKind
    public let id: UInt32
    public let at: Date
    public init(kind: SignalKind, id: UInt32, at: Date) { self.kind = kind; self.id = id; self.at = at }
    public func stands(_ now: Date) -> Bool { TwistgripGroups.stands(kind, at, now) }
}

/// This rider's own signal. `sent` once the room has it; `gotBy` of `outOf` other phones have it too.
public struct MySignal: Equatable, Sendable {
    public let kind: SignalKind
    public let id: UInt32
    public let at: Date
    public var sent = false
    public var gotBy = 0, outOf = 0
    public func stands(_ now: Date) -> Bool { TwistgripGroups.stands(kind, at, now) }
}

/// A signal that has just come in, for the cockpit to show for a while.
public struct SignalNews: Equatable, Sendable {
    public static let shownS: TimeInterval = 12
    public let short: UInt8
    public let name: String
    public let kind: SignalKind
    public let id: UInt32
    public let at: Date
    public func fresh(_ now: Date) -> Bool { now.timeIntervalSince(at) < Self.shownS }
}

/// Everything the riders of a live ride have told each other, and which frames that calls for. The rules are Android's
/// (`GroupRide.onSignals`): a signal made with no connection waits and goes when the phone is back, one lost in a
/// server restart is sent again, and one taken back stays taken back.
public struct SignalBook: Sendable {
    public static let standsS: TimeInterval = 300

    public private(set) var others: [UInt8: RiderSignal] = [:]
    public private(set) var mine: MySignal?
    public private(set) var news: SignalNews?
    /// The room has sent its signals on this connection, so it takes them too. An older server would hang up on one.
    public private(set) var ready = false
    private var gotSent: UInt32 = 0
    private var takenBack: UInt32?
    private var heard: Set<UInt32> = []

    public init() {}

    /// A new connection: nothing is known about the room yet.
    public mutating func connecting() { ready = false; gotSent = 0 }

    /// The rider tells the group something. Returns the frames to send now, none while there's no connection.
    public mutating func tell(_ kind: SignalKind, id: UInt32, now: Date) -> [Data] {
        let m = MySignal(kind: kind, id: id, at: now)
        takenBack = nil
        mine = m
        return ready ? [Self.frame(m, now)] : []
    }

    public mutating func takeBack() -> [Data] {
        guard let m = mine else { return [] }
        takenBack = m.id
        mine = nil
        return ready ? [LiveFrames.signal(nil, id: m.id, ageS: 0)] : []
    }

    /// Lets go of this rider's own signal once it has stood its time.
    public mutating func expire(_ now: Date) { if let m = mine, !m.stands(now) { mine = nil } }

    /// The room's list. Returns the frames to send, and the signals this phone hears for the first time.
    public mutating func heard(upto: UInt32, _ list: [LiveFrames.Signal], me: UInt8?, name: (UInt8) -> String?, now: Date) -> (send: [Data], fresh: [SignalNews]) {
        var send: [Data] = []
        let first = !ready
        ready = true
        let own = list.first { $0.short == me }
        if let own, own.id == takenBack {
            if first { send.append(LiveFrames.signal(nil, id: own.id, ageS: 0)) }
        } else if let m = mine {
            if let own, own.id == m.id {
                mine?.sent = true
                mine?.gotBy = own.gotBy
                mine?.outOf = own.outOf
            } else if first {
                // Made while there was no connection, or lost when the server restarted.
                if m.stands(now) { mine?.sent = false; send.append(Self.frame(m, now)) } else { mine = nil }
            } else if m.sent {
                mine = nil
            }
        } else if first, let own {
            mine = MySignal(kind: own.kind, id: own.id, at: now.addingTimeInterval(-Double(own.ageS)), sent: true, gotBy: own.gotBy, outOf: own.outOf)
        }
        if own == nil { takenBack = nil }

        let rest = list.filter { $0.short != me }
        let fresh = rest.filter { heard.insert($0.id).inserted }
            .map { SignalNews(short: $0.short, name: name($0.short) ?? "A rider", kind: $0.kind, id: $0.id, at: now) }
        others = Dictionary(rest.map { ($0.short, RiderSignal(kind: $0.kind, id: $0.id, at: now.addingTimeInterval(-Double($0.ageS)))) }) { $1 }

        if let n = news, !rest.contains(where: { $0.id == n.id }) { news = nil }
        // The call for help first, and nothing lesser on top of one that's still showing.
        if let next = fresh.first(where: { $0.kind == .help }) ?? fresh.first {
            let helpShowing = news.map { $0.kind == .help && $0.fresh(now) } ?? false
            if !helpShowing || next.kind == .help { news = next }
        }
        if upto > gotSent { gotSent = upto; send.append(LiveFrames.got(upto: upto)) }
        return (send, fresh)
    }

    private static func frame(_ m: MySignal, _ now: Date) -> Data { LiveFrames.signal(m.kind, id: m.id, ageS: max(0, Int(now.timeIntervalSince(m.at)))) }
}
