import Foundation

/// What one ride adds to `InsightFigures`, small enough to keep so a ride's samples are read once. It holds times, counts
/// and heights, and no positions. Android's `FigureSums`. Raise `version` when any of it is worked out another way.
public struct RideFigures: Codable, Sendable, Equatable {
    public static let version = 1

    /// By hour of day: standing with the key on between the first move and the last, and moving.
    var standS = [Double](repeating: 0, count: 24)
    var moveS = [Double](repeating: 0, count: 24)
    /// Standstills of `standCountsS` or more, and the longest.
    var stands = 0
    var longestStandS = 0.0
    /// One for each time the bike set off with its engine temperature known.
    var warmUps: [WarmUp] = []
    /// The raw temperature the engine ran at once warm; nil when the ride was too short to say.
    public var settledRaw: Int?
    var climbM = 0.0
    var descentM = 0.0
    /// Distance the phone had a believable height for.
    var heightKm = 0.0
    var highestM: Double?
    /// Seconds from the ride's start.
    var highestAtS = 0.0
    var lowestM: Double?
    /// The parts of the ride long enough to reach a second hour.
    var saddle: [Saddle] = []
    var burn = Burn()
    /// Riding time by whether the sun was up, and the time with no position to tell by.
    var lightS = 0.0
    var darkS = 0.0
    var unplacedS = 0.0

    /// An engine warming up. Which raw reading is warm is only known from longer rides, so this keeps the moment each new
    /// high was reached, and the revs up to then. The last of `steps` is the end of the ride.
    struct WarmUp: Codable, Sendable, Equatable { var startRaw: Int; var steps: [Step]; var silentFromS: Double? }

    /// `atS` after the engine started: the highest raw reading by then, the top rpm, the average's parts and the time over `highColdRpm`.
    struct Step: Codable, Sendable, Equatable { var raw: Int; var atS: Double; var topRpm: Int; var rpmS: Double; var heldS: Double; var highS: Double }

    /// Jerk by hour in the saddle and speed band (`at`): the sum of its square, and how many readings.
    struct Saddle: Codable, Sendable, Equatable {
        var jerk2 = [Double](repeating: 0, count: RideFigures.hours * RideFigures.speeds)
        var n = [Int](repeating: 0, count: RideFigures.hours * RideFigures.speeds)
    }

    /// What `FuelFlow` says was burned, and where. Only its shares are used.
    struct Burn: Codable, Sendable, Equatable {
        var townL = 0.0, openL = 0.0, standL = 0.0, highL = 0.0
        /// Shares of the ride's distance.
        var townShare = 0.0
        var highS = 0.0
        /// Time the model had revs and throttle for, of all the time the phone heard the bike.
        var knownS = 0.0, heardS = 0.0
    }

    static let hours = 4, speeds = 4
    /// The fourth hour and later are one, and speeds are cut at 30, 60 and 90 km/h.
    static func at(hour: Int, speedKmh: Int) -> Int { min(hour, hours - 1) * speeds + min(speedKmh / 30, speeds - 1) }

    /// A shorter standstill is a give-way, and not counted as one.
    static let standCountsS = 5.0
    /// Standing longer than this with the key on is a stop of the rider's own, not traffic.
    private static let parkedS = 600.0
    /// About half of what the 310 revs to: the usual advice is to stay under it until the engine is warm.
    static let highColdRpm = 5_000
    private static let runningRpm = 600
    /// An engine has settled by now, and this many readings after it say where.
    private static let settledAfterS = 900.0, settledReadings = 200
    /// The temperature must be known this soon after setting off to call it the start.
    private static let startReadingS = 60.0
    /// Heights are taken as the middle of this long, since one GPS height is off by several metres.
    private static let heightWindowS = 10.0, heightReadings = 3
    /// And then averaged with this many on each side.
    private static let heightSmooth = 2
    /// About two minutes of them.
    private static let heightRun = 12
    private static let heightGapS = 30.0
    /// No road is steeper; a height that moved faster is the GPS. The metres allow for its ordinary error.
    private static let steepest = 0.30, heightErrorM = 12.0
    /// Only a rise or fall this big counts, or the GPS's slow drift would climb a hill on a flat road.
    static let hillM = 15.0
    /// Off the bike this long, the rider starts rested.
    private static let restedS = 900.0
    /// Town and open road are told apart over this long, at this average.
    private static let roadWindowS = 120.0
    static let openRoadKmh = 45, highRpm = 6_000
    /// The sun moves a quarter of a degree in this time.
    private static let sunEveryS = 60.0

    /// Speed and time only; the caller reads samples in order of time.
    public init(start: Date, samples: [InsightSample], calendar: Calendar = .current) {
        let stretches = RideMath.segments(samples, at: \.t)
        for s in stretches { addStanding(s, start: start, calendar: calendar) }
        warmUps = stretches.compactMap(Self.warmUp)
        settledRaw = stretches.max { $0.last!.t - $0[0].t < $1.last!.t - $1[0].t }.flatMap(Self.settled)
        for s in stretches { addHeights(s) }
        saddle = Self.saddle(stretches)
        burn = Self.burn(stretches)
        addDaylight(samples, start: start)
    }

    /// Before the first move and after the last the bike is being got ready or put away, which is nobody's traffic.
    private mutating func addStanding(_ list: [InsightSample], start: Date, calendar: Calendar) {
        guard let first = list.firstIndex(where: { ($0.speedKmh ?? 0) > 0 }), let last = list.lastIndex(where: { ($0.speedKmh ?? 0) > 0 }) else { return }
        var i = first
        while i <= last, i < list.count - 1 {
            let moving = list[i].speedKmh.map { $0 > 0 }
            var end = i
            // One run of the same state, for as long as the readings keep coming.
            while end < list.count - 1, end <= last, list[end].speedKmh.map({ $0 > 0 }) == moving, RideMath.heldS(list[end].t, list[end + 1].t) > 0 { end += 1 }
            let long = list[end].t - list[i].t
            if long > 0, let moving {
                let from = start.addingTimeInterval(list[i].t), to = start.addingTimeInterval(list[end].t)
                if moving {
                    InsightMath.addByHour(from: from, to: to, into: &moveS, calendar: calendar)
                } else if long < Self.parkedS {
                    InsightMath.addByHour(from: from, to: to, into: &standS, calendar: calendar)
                    if long >= Self.standCountsS { stands += 1 }
                    longestStandS = max(longestStandS, long)
                }
            }
            i = max(end, i + 1)
        }
    }

    private static func temp(_ s: InsightSample) -> Int? { s.engineTempRaw.flatMap { (1...254).contains($0) ? $0 : nil } }

    private static func warmUp(_ stretch: [InsightSample]) -> WarmUp? {
        guard stretch.contains(where: { ($0.speedKmh ?? 0) > 0 }), let from = stretch.firstIndex(where: { ($0.rpm ?? 0) >= runningRpm }) else { return nil }
        let t0 = stretch[from].t
        var steps: [Step] = []
        var before: Int?, start: Int?, silent: Double?
        var best = 0, top = 0
        var rpmS = 0.0, held = 0.0, high = 0.0
        for i in from..<stretch.count {
            let s = stretch[i]
            // Two readings have to agree, so one bad byte warms nothing.
            if let t = temp(s) {
                if let b = before {
                    let sure = min(b, t)
                    if start == nil {
                        if s.t - t0 > startReadingS { return nil }
                        start = sure
                    }
                    if sure > best { best = sure; steps.append(Step(raw: sure, atS: s.t - t0, topRpm: top, rpmS: rpmS, heldS: held, highS: high)) }
                }
                before = t
            }
            guard i + 1 < stretch.count else { continue }
            let next = stretch[i + 1]
            if silent == nil, next.t - s.t > RideMath.stopGapS { silent = s.t - t0 }
            guard let rpm = s.rpm else { continue }
            let long = RideMath.heldS(s.t, next.t)
            top = max(top, rpm)
            rpmS += Double(rpm) * long
            held += long
            if rpm >= highColdRpm { high += long }
        }
        guard let start else { return nil }
        steps.append(Step(raw: best, atS: stretch[stretch.count - 1].t - t0, topRpm: top, rpmS: rpmS, heldS: held, highS: high))
        return WarmUp(startRaw: start, steps: steps, silentFromS: silent)
    }

    private static func settled(_ stretch: [InsightSample]) -> Int? {
        let from = stretch[0].t + settledAfterS
        let temps = stretch.filter { $0.t >= from && ($0.speedKmh ?? 0) > 0 }.compactMap(temp).sorted()
        return temps.count >= settledReadings ? temps[temps.count / 2] : nil
    }

    // MARK: Heights

    private struct Height { let m, atS, alongM: Double }

    private mutating func addHeights(_ segment: [InsightSample]) {
        var run: [Height] = [], now: [Double] = []
        var from = 0.0, along = 0.0
        func close(_ at: Double, _ figures: inout RideFigures) {
            defer { now = [] }
            guard now.count >= Self.heightReadings else { return }
            let h = Height(m: now.sorted()[now.count / 2], atS: (from + at) / 2, alongM: along)
            if let last = run.last, h.atS - last.atS > Self.heightGapS || abs(h.m - last.m) > (h.alongM - last.alongM) * Self.steepest + Self.heightErrorM {
                figures.count(run)
                run = []
            }
            run.append(h)
        }
        for (i, s) in segment.enumerated() {
            let v = s.speedKmh ?? 0
            // Standing still, a GPS height only wanders.
            if v > 0, let m = s.altM, (-500...9_000).contains(m) {
                if !now.isEmpty, s.t - from >= Self.heightWindowS { close(s.t, &self) }
                if now.isEmpty { from = s.t }
                now.append(m)
            }
            if i + 1 < segment.count { along += Double(v) / 3.6 * RideMath.heldS(s.t, segment[i + 1].t) }
        }
        if let last = segment.last { close(last.t, &self) }
        count(run)
    }

    /// One run of heights that follow from each other. A short one between two jumps is the GPS being wrong for a while.
    private mutating func count(_ raw: [Height]) {
        guard raw.count >= Self.heightRun else { return }
        heightKm += (raw[raw.count - 1].alongM - raw[0].alongM) / 1000
        // Each with its neighbours: a GPS height wanders for most of a minute at a time.
        let run = raw.indices.map { i -> Height in
            let by = min(Self.heightSmooth, i, raw.count - 1 - i)
            return Height(m: raw[(i - by)...(i + by)].reduce(0) { $0 + $1.m } / Double(2 * by + 1), atS: raw[i].atS, alongM: raw[i].alongM)
        }
        var ref = run[0].m
        for h in run {
            if h.m - ref >= Self.hillM { climbM += h.m - ref; ref = h.m }
            if ref - h.m >= Self.hillM { descentM += ref - h.m; ref = h.m }
        }
        for h in run {
            if h.m > highestM ?? -.infinity { highestM = h.m; highestAtS = h.atS }
            lowestM = min(lowestM ?? .infinity, h.m)
        }
    }

    // MARK: Long rides, fuel and daylight

    /// The same jerk as the smoothness score's, by how long the rider had been riding since a proper rest.
    private static func saddle(_ stretches: [[InsightSample]]) -> [Saddle] {
        var out: [Saddle] = [], now = Saddle(), ridden = 0.0
        for (k, list) in stretches.enumerated() {
            if k > 0, list[0].t - stretches[k - 1].last!.t >= restedS { out.append(now); now = Saddle(); ridden = 0 }
            var prev: Double?
            for (a, b) in zip(list, list.dropFirst()) {
                let dt = b.t - a.t
                ridden += dt
                guard let sa = a.speedKmh, let sb = b.speedKmh, dt > 0, dt <= 1.5, sa > 5 || sb > 5 else { prev = nil; continue }
                let acc = Double(sb - sa) / 3.6 / dt
                if let prev {
                    let jerk = (acc - prev) / dt, at = at(hour: Int(ridden / 3_600), speedKmh: sb)
                    now.jerk2[at] += jerk * jerk
                    now.n[at] += 1
                }
                prev = acc
            }
        }
        out.append(now)
        return out.filter { $0.n[speeds...].contains { $0 > 0 } }
    }

    private static func burn(_ stretches: [[InsightSample]]) -> Burn {
        var b = Burn(), townKm = 0.0, openKm = 0.0
        for list in stretches {
            var from = 0
            while from < list.count - 1 {
                var to = from + 1
                while to < list.count - 1, list[to].t - list[from].t < roadWindowS { to += 1 }
                let moving = list[from..<to].compactMap(\.speedKmh).filter { $0 > 0 }
                let open = !moving.isEmpty && moving.reduce(0, +) >= openRoadKmh * moving.count
                for i in from..<to {
                    let s = list[i], long = RideMath.heldS(s.t, list[i + 1].t), v = s.speedKmh ?? 0
                    b.heardS += long
                    let km = Double(v) * long / 3_600
                    if open { openKm += km } else { townKm += km }
                    guard let rpm = s.rpm, let throttle = s.throttlePct else { continue }
                    b.knownS += long
                    let litres = FuelFlow.litresPerHour(rpm: rpm, throttlePct: throttle, gear: s.gear ?? 0, speedKmh: v) * long / 3_600
                    if open { b.openL += litres } else { b.townL += litres }
                    if v == 0 { b.standL += litres }
                    if rpm >= highRpm { b.highL += litres; b.highS += long }
                }
                from = to
            }
        }
        b.townShare = townKm + openKm > 0 ? townKm / (townKm + openKm) : 0
        return b
    }

    /// Each reading's time, by whether the sun was up where the bike was.
    private mutating func addDaylight(_ samples: [InsightSample], start: Date) {
        func place(_ s: InsightSample) -> (Double, Double)? {
            guard let lat = s.lat, let lon = s.lon, lat != 0 || lon != 0 else { return nil }
            return (lat, lon)
        }
        var at = samples.lazy.compactMap(place).first
        var up: Bool?, checked = 0.0
        for (a, b) in zip(samples, samples.dropFirst()) {
            if let p = place(a) { at = p }
            let long = RideMath.heldS(a.t, b.t)
            if long == 0 { continue }
            if let at, up == nil || a.t - checked >= Self.sunEveryS { up = Sun.isUp(start.addingTimeInterval(a.t), lat: at.0, lon: at.1); checked = a.t }
            switch up {
            case true?: lightS += long
            case false?: darkS += long
            case nil: unplacedS += long
            }
        }
    }
}
