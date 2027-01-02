import TwistgripProtocol

public extension RouteTurn.Kind {
    /// The cluster's arrow for it, the codes Android's `Maneuver` has.
    var pictogram: UInt8 {
        switch self {
        case .left: 0
        case .right: 16
        case .sharpLeft: 1
        case .sharpRight: 17
        case .slightLeft: 2
        case .slightRight: 18
        case .keepLeft: 7
        case .keepRight: 23
        case .uTurnLeft: 9
        case .uTurnRight: 25
        // Which way round depends on the country, and the file doesn't say.
        case .roundabout: Nav.unknown
        }
    }

    var side: Nav.Side {
        switch self {
        case .left, .sharpLeft, .slightLeft, .keepLeft, .uTurnLeft: .left
        case .right, .sharpRight, .slightRight, .keepRight, .uTurnRight: .right
        case .roundabout: .none
        }
    }
}

/// What the bike's display is told about a planned route.
public struct TurnStep: Equatable, Sendable {
    public let distanceM: Int
    /// Nil when no turn is left in the file, and the distance is to the end.
    public let turn: RouteTurn.Kind?
    public let remainingM: Int

    public init(distanceM: Int, turn: RouteTurn.Kind?, remainingM: Int) { self.distanceM = distanceM; self.turn = turn; self.remainingM = remainingM }

    /// Nil when there is no turn to show: off the line, no position, at the end, or a file that is only a line.
    public init?(_ now: RouteNow, on route: PlannedRoute) {
        guard !route.turns.isEmpty, case .on(_, let left, let next) = now else { return nil }
        self.init(distanceM: Int(next?.toM ?? left), turn: next?.turn.kind, remainingM: Int(left))
    }

    public var arriving: Bool { remainingM <= Nav.arrivingM }

    public var frame: [UInt8] {
        ClusterFrames.nav(distanceToTurnM: distanceM, remainingS: 0, remainingM: remainingM,
                          pictogram: arriving ? Nav.arrived : turn?.pictogram ?? Nav.destination,
                          prefix: arriving ? Nav.prefixNone : Nav.prefix(distanceM: distanceM, side: turn?.side ?? .none),
                          navigating: remainingM > Nav.arrivedM)
    }
}
