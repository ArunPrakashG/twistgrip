import Foundation

/// A figure, or what it is still waiting for: there are `have` of the `of` it takes.
public enum Figure<T: Sendable>: Sendable {
    case known(T)
    case notYet(Need, have: Int, of: Int)

    public var value: T? { if case .known(let v) = self { return v }; return nil }
}

/// What a figure can be short of, and what its numbers count.
public enum Need: Sendable {
    /// Minutes ridden with the phone listening, and those with a position.
    case minutes, minutesPlaced
    /// Rides past a quarter of an hour, which show what this engine's warm is.
    case longRides
    case coldStarts
    case kmWithHeight
    /// Rides that went well into a second hour.
    case ridesPastAnHour
    /// Points off the fuel gauge, over rides with revs and throttle.
    case gaugePoints
    /// The fuel model and the gauge are too far apart on this bike to split anything.
    case fuelModel
    /// Kilometres with a route from before this month.
    case earlierKm
    case earlierMonths
    /// Enough of this riding this month.
    case thisMonth
}

/// One ride as `InsightFigures` counts it.
public struct FigureRide<ID: Hashable & Sendable>: Sendable {
    public let id: ID
    public let start: Date
    public let km: Double
    /// Nil when the gauge had nothing to say, and for a bike whose gauge is only bars.
    public let fuelUsedPct: Int?
    public let figures: RideFigures
    public init(id: ID, start: Date, km: Double, fuelUsedPct: Int?, figures: RideFigures) {
        self.id = id; self.start = start; self.km = km; self.fuelUsedPct = fuelUsedPct; self.figures = figures
    }
}

/// Six figures of a month's rides. The other two take older rides: `InsightTrends` and `NewRoads`. Android's `InsightFigures`.
public struct InsightFigures<ID: Hashable & Sendable>: Sendable {
    public let standing: Figure<Standing>
    public let cold: Figure<ColdEngine>
    public let hills: Figure<Hills>
    public let holding: Figure<[HoldingHour]>
    public let fuel: Figure<FuelSplit>
    public let night: Figure<Night>

    /// Standing with the key on, between setting off and arriving. Ten minutes in one place is the rider's own stop, and left out.
    public struct Standing: Sendable {
        public struct Hour: Sendable { public let hour: Int; public let standingS, riddenS: Double; public let pct: Int? }
        public let standingS: Double
        /// Standing and moving together: what `standingS` is a share of.
        public let riddenS: Double
        public let pct: Int
        /// Standstills of five seconds or more, and the longest.
        public let stops: Int
        public let longestS: Double
        /// All 24; an hour with little riding has no `pct`.
        public let byHour: [Hour]
        public let worst: Hour?
    }

    /// Warm is judged against the reading this engine settles at on longer rides, so it holds whatever the sensor's offset is.
    public struct ColdEngine: Sendable {
        public let starts: Int
        /// Of `starts`, how many ended before the engine was warm.
        public let endedCold: Int
        /// The middle time to warm, over the starts that got there; nil with fewer than three.
        public let minutesToWarm: Double?
        /// While still cold: average and highest rpm, and the time over 5,000.
        public let typicalRpm: Int?
        public let topRpm: Int?
        public let highRevS: Double
        public let coldS: Double
        /// A usual warm-up, and the longest start that never got there, as minutes from the start and how much of the way
        /// to warm. Either is empty when no start was like that.
        public let warmed, gaveUp: [CurvePoint]
    }
    public struct CurvePoint: Sendable { public let minutes, share: Double }

    public struct Hills: Sendable {
        public let climbM, descentM: Int
        /// What the climb was measured over; rides without heights are missing from it.
        public let km: Double
        public let highest: Highest?
        /// `aboveLowestM` is above the lowest point of the same ride. A GPS height itself can be 100 m off the real one, so it isn't given.
        public struct Highest: Sendable { public let rideID: ID; public let at: Date; public let aboveLowestM: Int }
    }

    /// `hour` is 2, 3 or 4 (4 and later): its smoothness score, and that of the same rides' first hour over the same mix of speeds.
    public struct HoldingHour: Sendable { public let hour, smooth, firstHour, rides: Int }

    /// An estimate: the gauge's litres, shared out by what the fuel model says each part of the riding burned.
    public struct FuelSplit: Sendable {
        /// `kmPerLitre` is nil when there was too little of this riding to divide by.
        public struct Part: Sendable { public let litres, km: Double; public let kmPerLitre: Double?; public let pct: Int }
        public struct ShortTrips: Sendable { public let rides: Int; public let km, kmPerLitre, restKmPerLitre: Double }
        public let litres: Double
        public let town, open: Part
        /// Over 6,000 rpm: its share of the fuel, and of the riding time.
        public let highRevFuelPct, highRevTimePct: Int
        /// Burned standing still.
        public let standingPct: Int
        /// Rides under 5 km, from the gauge alone.
        public let short: ShortTrips?
    }

    /// Riding between sunset and sunrise where the bike was, of the time with a position.
    public struct Night: Sendable { public let darkS: Double; public let pct: Int; public let placedS, unplacedS: Double }

    /// `earlier` are the settled readings of the bike's older rides, used only when this month can't say what warm is.
    public init(_ rides: [FigureRide<ID>], earlier: [Int] = [], litresPerPoint: Double) {
        let all = rides.map(\.figures)
        var settled = all.compactMap(\.settledRaw)
        if settled.count < Rule.longRides { settled += earlier.prefix(Rule.longRides - settled.count) }
        standing = Self.standing(all)
        cold = Self.cold(all, settled)
        hills = Self.hills(rides)
        holding = Self.holding(all)
        fuel = Self.fuel(rides, litresPerPoint)
        night = Self.night(all)
    }

    private static func standing(_ all: [RideFigures]) -> Figure<Standing> {
        let hours = (0..<24).map { h -> Standing.Hour in
            let stood = all.reduce(0) { $0 + $1.standS[h] }, ridden = stood + all.reduce(0) { $0 + $1.moveS[h] }
            return Standing.Hour(hour: h, standingS: stood, riddenS: ridden, pct: ridden >= Rule.hourS ? pct(stood, ridden) : nil)
        }
        let ridden = hours.reduce(0) { $0 + $1.riddenS }, stood = hours.reduce(0) { $0 + $1.standingS }
        guard ridden >= Rule.riddenS else { return .notYet(.minutes, have: Int(ridden / 60), of: Int(Rule.riddenS / 60)) }
        return .known(Standing(standingS: stood, riddenS: ridden, pct: pct(stood, ridden), stops: all.reduce(0) { $0 + $1.stands },
                               longestS: all.map(\.longestStandS).max() ?? 0, byHour: hours,
                               worst: hours.filter { $0.pct != nil && $0.standingS > 0 }.max { $0.standingS / $0.riddenS < $1.standingS / $1.riddenS }))
    }

    private static func cold(_ all: [RideFigures], _ settled: [Int]) -> Figure<ColdEngine> {
        guard settled.count >= Rule.longRides else { return .notYet(.longRides, have: settled.count, of: Rule.longRides) }
        let warm = Usual.middle(settled.map(Double.init)) - Rule.warmBelow
        var minutes: [Double] = [], cold: [RideFigures.Step] = []
        var warmed: [(RideFigures.WarmUp, Int)] = [], gaveUp: [RideFigures.WarmUp] = []
        for w in all.flatMap(\.warmUps) {
            guard Double(w.startRaw) <= warm - Rule.coldBelow, let end = w.steps.last, end.atS >= 60 else { continue }
            let at = w.steps.firstIndex { Double($0.raw) >= warm }
            // The phone lost the bike while it was warming up: nobody saw when it got there, or whether it did.
            if let silent = w.silentFromS, at.map({ w.steps[$0].atS > silent }) ?? true { continue }
            if let at { minutes.append(w.steps[at].atS / 60); warmed.append((w, at)); cold.append(w.steps[at]) } else { gaveUp.append(w); cold.append(end) }
        }
        guard cold.count >= Rule.coldStarts else { return .notYet(.coldStarts, have: cold.count, of: Rule.coldStarts) }
        let held = cold.reduce(0) { $0 + $1.heldS }, top = cold.map(\.topRpm).max() ?? 0
        let usual = warmed.sorted { $0.0.steps[$0.1].atS < $1.0.steps[$1.1].atS }.dropFirst(warmed.count / 2).first
        let longest = gaveUp.max { $0.steps.last!.atS < $1.steps.last!.atS }
        let from = Double([usual?.0.startRaw, longest?.startRaw].compactMap { $0 }.min() ?? 0)
        func line(_ steps: [RideFigures.Step]) -> [CurvePoint] {
            steps.map { CurvePoint(minutes: $0.atS / 60, share: min(max((Double($0.raw) - from) / (warm - from), 0), 1)) }
        }
        return .known(ColdEngine(starts: cold.count, endedCold: gaveUp.count, minutesToWarm: minutes.count >= Rule.warmed ? Usual.middle(minutes) : nil,
                                 typicalRpm: held > 0 ? Int((cold.reduce(0) { $0 + $1.rpmS } / held / 100).rounded()) * 100 : nil,
                                 topRpm: top > 0 ? top : nil, highRevS: cold.reduce(0) { $0 + $1.highS }, coldS: held,
                                 warmed: usual.map { line(Array($0.0.steps[...$0.1])) } ?? [], gaveUp: longest.map { line($0.steps) } ?? []))
    }

    private static func hills(_ rides: [FigureRide<ID>]) -> Figure<Hills> {
        let km = rides.reduce(0) { $0 + $1.figures.heightKm }
        guard km >= Rule.heightKm else { return .notYet(.kmWithHeight, have: Int(km), of: Int(Rule.heightKm)) }
        let top = rides.filter { $0.figures.highestM != nil }.max { $0.figures.highestM! < $1.figures.highestM! }
        return .known(Hills(climbM: Int(rides.reduce(0) { $0 + $1.figures.climbM }.rounded()), descentM: Int(rides.reduce(0) { $0 + $1.figures.descentM }.rounded()), km: km,
                            highest: top.map { r in
            // The climb leaves out what is under one step at the top; the same hill shouldn't have two heights.
            let range = r.figures.highestM! - r.figures.lowestM!
            let rise = (0...RideFigures.hillM).contains(range - r.figures.climbM) ? r.figures.climbM : range
            return Hills.Highest(rideID: r.id, at: r.start.addingTimeInterval(r.figures.highestAtS), aboveLowestM: Int(rise.rounded()))
        }))
    }

    private static func holding(_ all: [RideFigures]) -> Figure<[HoldingHour]> {
        var most = 0
        let bands = RideFigures.speeds
        let hours = (1..<RideFigures.hours).compactMap { h -> HoldingHour? in
            var first = 0.0, later = 0.0, weight = 0, rides = 0
            for s in all.flatMap(\.saddle) {
                var used = false
                for band in 0..<bands {
                    let n0 = s.n[band], nh = s.n[h * bands + band]
                    guard n0 >= Rule.bandReadings, nh >= Rule.bandReadings else { continue }
                    // Each speed counts as much in the first hour as in this one, so leaving town doesn't look like settling in.
                    let w = min(n0, nh)
                    first += Double(w) * s.jerk2[band] / Double(n0)
                    later += Double(w) * s.jerk2[h * bands + band] / Double(nh)
                    weight += w
                    used = true
                }
                if used { rides += 1 }
            }
            most = max(most, rides)
            guard rides >= Rule.holdRides, weight >= Rule.holdReadings else { return nil }
            return HoldingHour(hour: h + 1, smooth: RiderMetrics.smooth(meanSquare: later / Double(weight)),
                               firstHour: RiderMetrics.smooth(meanSquare: first / Double(weight)), rides: rides)
        }
        // Three rides that only just passed the hour are still short of one more.
        return hours.isEmpty ? .notYet(.ridesPastAnHour, have: min(most, Rule.holdRides - 1), of: Rule.holdRides) : .known(hours)
    }

    private static func fuel(_ rides: [FigureRide<ID>], _ litresPerPoint: Double) -> Figure<FuelSplit> {
        let used = rides.filter { $0.fuelUsedPct != nil && $0.km > 0 && $0.figures.burn.heardS > 0 && $0.figures.burn.knownS >= $0.figures.burn.heardS * Rule.known }
        func points(_ xs: [FigureRide<ID>]) -> Int { xs.reduce(0) { $0 + $1.fuelUsedPct! } }
        func litres(_ xs: [FigureRide<ID>]) -> Double { Double(points(xs)) * litresPerPoint }
        func km(_ xs: [FigureRide<ID>]) -> Double { xs.reduce(0) { $0 + $1.km } }
        func burned(_ part: KeyPath<RideFigures.Burn, Double>) -> Double { used.reduce(0) { $0 + $1.figures.burn[keyPath: part] } }
        guard points(used) >= Rule.gaugePoints else { return .notYet(.gaugePoints, have: points(used), of: Rule.gaugePoints) }
        let total = litres(used), model = burned(\.townL) + burned(\.openL)
        guard (50...200).contains(pct(model, total)) else { return .notYet(.fuelModel, have: 0, of: 1) }
        let townKm = used.reduce(0) { $0 + $1.km * $1.figures.burn.townShare }, town = burned(\.townL) / model
        func part(_ share: Double, _ km: Double) -> FuelSplit.Part {
            FuelSplit.Part(litres: total * share, km: km, kmPerLitre: km >= Rule.partKm && share > 0 ? km / (total * share) : nil, pct: pct(share, 1))
        }
        let short = used.filter { $0.km < Rule.shortKm }, rest = used.filter { $0.km >= Rule.shortKm }
        let says = short.count >= Rule.shortRides && points(short) >= Rule.gaugePoints && points(rest) >= Rule.gaugePoints
        return .known(FuelSplit(litres: total, town: part(town, townKm), open: part(1 - town, km(used) - townKm),
                                highRevFuelPct: pct(burned(\.highL), model), highRevTimePct: pct(burned(\.highS), burned(\.knownS)), standingPct: pct(burned(\.standL), model),
                                short: says ? FuelSplit.ShortTrips(rides: short.count, km: km(short), kmPerLitre: km(short) / litres(short), restKmPerLitre: km(rest) / litres(rest)) : nil))
    }

    private static func night(_ all: [RideFigures]) -> Figure<Night> {
        let dark = all.reduce(0) { $0 + $1.darkS }, placed = dark + all.reduce(0) { $0 + $1.lightS }
        guard placed >= Rule.riddenS else { return .notYet(.minutesPlaced, have: Int(placed / 60), of: Int(Rule.riddenS / 60)) }
        return .known(Night(darkS: dark, pct: pct(dark, placed), placedS: placed, unplacedS: all.reduce(0) { $0 + $1.unplacedS }))
    }
}

private func pct(_ part: Double, _ of: Double) -> Int { of > 0 ? Int((part * 100 / of).rounded()) : 0 }

private enum Rule {
    static let shortKm = 5.0
    static let riddenS = 3_600.0, hourS = 1_200.0
    /// This many raw degrees under where it settles, the engine is warm; a cold start begins `coldBelow` under that.
    static let warmBelow = 10.0, coldBelow = 20.0
    static let longRides = 3, coldStarts = 5, warmed = 3
    static let heightKm = 10.0
    static let holdRides = 3
    /// Jerk readings, about a second apart: two minutes in a speed band, and half an hour in all.
    static let bandReadings = 100, holdReadings = 1_500
    /// Ten points of a gauge that is off by one at each end.
    static let gaugePoints = 10
    static let partKm = 10.0, shortRides = 10, known = 0.9
}

// MARK: - Trends

/// The tiles that show a trend, and what their months count.
public enum TrendTile: String, CaseIterable, Codable, Sendable {
    /// km/l over the month's rides with a gauge reading.
    case economy
    /// The middle of the 10 km/h band that returned the most.
    case cheapestSpeed
    /// Percent of the speed lost that the engine took.
    case engineBraking
    /// Typical rpm at an upshift.
    case shiftUp
    /// Metres of a typical stop from 50 to 70 km/h.
    case stopFrom50
    /// Percent of the riding before ten in the morning.
    case beforeTen
    case riderScore
}

/// One tile month by month, oldest first and this month last. A month with too little of that riding has no value.
public struct Trend: Sendable {
    public enum Change: Sendable { case lower, asUsual, higher }
    public let months: [Double?]
    public let usual: Usual
    public let now: Double

    /// Against the months before. Whether higher is better depends on the tile, and for some it is neither.
    public var change: Change { now < usual.low ? .lower : now > usual.high ? .higher : .asUsual }

    /// `months` are a tile's, oldest first and the one shown last.
    public static func of(_ months: [Double?]) -> Figure<Trend> {
        guard let last = months.last, let now = last else { return .notYet(.thisMonth, have: 0, of: 1) }
        let before = months.dropLast().compactMap { $0 }
        guard let usual = Usual(before) else { return .notYet(.earlierMonths, have: before.count, of: Usual.minimum) }
        return .known(Trend(months: months, usual: usual, now: now))
    }
}

public enum InsightTrends {
    /// Months looked back over, besides the one shown.
    public static let months = 12

    /// What the tiles would say of one month, leaving out those with too little behind them to compare. `fuelUsedPct` and
    /// `kmPerLitre` are over the month's rides with a gauge reading.
    public static func month(_ i: Insights, fuelUsedPct: Int, kmPerLitre: Double?) -> [TrendTile: Double] {
        let stops = i.stops.filter { (50...69).contains($0.fromKmh) }.map(\.distanceM).sorted()
        var out: [TrendTile: Double] = [:]
        if fuelUsedPct >= 10 { out[.economy] = kmPerLitre }
        out[.cheapestSpeed] = i.sweet.map { Double($0.fromKmh + 5) }
        if i.speedLostKmh >= 1_000 { out[.engineBraking] = i.enginePct.map(Double.init) }
        if i.upshiftCount >= 20 { out[.shiftUp] = i.upshiftRpm.map(Double.init) }
        if stops.count >= 3 { out[.stopFrom50] = stops[stops.count / 2] }
        if i.ridingS >= 7_200 { out[.beforeTen] = i.before10Pct.map(Double.init) }
        if let r = i.rider, r.movingS >= 1_800 { out[.riderScore] = r.overall.map(Double.init) }
        return out
    }
}
