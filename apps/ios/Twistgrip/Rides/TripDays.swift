import Foundation
import SwiftData
import TwistgripRides

/// A ride as a long trip needs it, copied, so a page can't be left holding one that is deleted behind it.
struct TripRide: Equatable, Identifiable {
    let id: PersistentIdentifier
    let start: Date
    let km: Double
    let seconds: TimeInterval
}

/// One day of a long trip and its rides, oldest first. A ride belongs to the day it set off on, so one past midnight
/// stays with the evening before.
struct TripDay: Equatable, Identifiable {
    let day: CalendarDay
    let rides: [TripRide]
    var id: Int { day.number }
    var km: Double { rides.reduce(0) { $0 + $1.km } }
    var seconds: TimeInterval { rides.reduce(0) { $0 + $1.seconds } }

    static func rides(_ n: Int) -> String { n == 1 ? "1 ride" : "\(n) rides" }
    static func km(_ v: Double) -> String { "\(Fmt.int(Int(v.rounded()))!)\u{00A0}km" }

    /// The days of `span` with a ride of the active bike's.
    @MainActor
    static func all(in span: ClosedRange<CalendarDay>, out: Set<CalendarDay> = [], context: ModelContext, bike: BikeModel, recorder: Recorder) -> [TripDay] {
        let from = span.lowerBound.at(hour: 0), to = span.upperBound.adding(1).at(hour: 0)
        let found = (try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { $0.start >= from && $0.start < to }, sortBy: [SortDescriptor(\.start)]))) ?? []
        let mine = found.filter { $0 !== recorder.current && bike.counts($0) }
        return Dictionary(grouping: mine) { CalendarDay($0.start) }
            .filter { !out.contains($0.key) }
            .map { TripDay(day: $0.key, rides: $0.value.map { TripRide(id: $0.persistentModelID, start: $0.start, km: $0.distanceKm, seconds: $0.duration) }) }
            .sorted { $0.day < $1.day }
    }

    /// The last day ridden, which is where a trip just finished ends.
    @MainActor
    static func last(context: ModelContext, bike: BikeModel, recorder: Recorder) -> CalendarDay? {
        var newest = FetchDescriptor<Ride>(sortBy: [SortDescriptor(\.start, order: .reverse)])
        newest.fetchLimit = 50
        return ((try? context.fetch(newest)) ?? []).first { $0 !== recorder.current && bike.counts($0) }.map { CalendarDay($0.start) }
    }
}

/// What a trip's samples say, day by day.
struct TripRead: Sendable {
    /// By `CalendarDay.number`.
    let days: [Int: DayRead]
    /// The bike's mileage by the gauge, for one whose fill-ups don't give it.
    let gauge: Double?

    /// Points kept of each line: plenty for a drawing the width of a phone.
    private static let points = 400

    /// Reads every sample of the trip, so away from the main thread.
    nonisolated static func of(_ days: [(Int, [PersistentIdentifier])], pump: Bool, bike: String?, except recording: PersistentIdentifier?, store: ModelContainer) -> TripRead {
        var out: [Int: DayRead] = [:]
        for (day, ids) in days {
            let r = DayRead.of(ids, store: store)
            out[day] = DayRead(lines: r.lines.map { l in
                let step = (l.points.count + points - 1) / points
                return step <= 1 ? l : .init(id: l.id, points: l.points.enumerated().filter { $0.offset % step == 0 || $0.offset == l.points.count - 1 }.map(\.element))
            }, used: r.used, noRoute: r.noRoute, longestS: r.longestS)
        }
        return TripRead(days: out, gauge: pump ? nil : RideFuel.kmPerLitre(bike: bike, except: recording, store: store))
    }
}

#if DEBUG
/// A made-up weekend away to look at in the simulator: `-uiPreview -previewTrip`, or `-previewTrip bare` without a name,
/// costs, fill-ups or a route on its last ride. It ended yesterday.
enum DemoTrip {
    static func seed(into context: ModelContext, now: Date = .now) {
        guard LaunchArgs.has("-previewTrip") else { return }
        let bare = LaunchArgs.value("-previewTrip") == "bare", last = CalendarDay(now).adding(-1)
        // Hours it set off at, minutes ridden, minutes of rest halfway.
        let plan: [[(Int, Int, Int)]] = [[(6, 98, 0), (10, 75, 14), (15, 62, 0)], [(7, 122, 0), (13, 110, 20)], [(8, 75, 0), (12, 84, 0)]]
        var lat = 12.30, lon = 76.65, odo = 11_000.0, fuel = 92.0, heading = 0.9
        for (i, day) in plan.enumerated() {
            for (k, (hour, minutes, rest)) in day.enumerated() {
                let start = last.adding(i - plan.count + 1).at(hour: hour).addingTimeInterval(TimeInterval(k * 7 * 60))
                let ride = Ride(start: start, demo: false, startOdoDeciKm: Int(odo * 10), startFuelPct: Int(fuel))
                context.insert(ride)
                let routed = !(bare && i == plan.count - 1 && k == day.count - 1)
                var samples: [RideSample] = [], km = 0.0, top = 0
                for s in stride(from: 0, through: (minutes + rest) * 60, by: 5) {
                    let standing = s > minutes * 30 && s <= minutes * 30 + rest * 60
                    let v = standing ? 0 : 43 + 11 * sin(Double(s) / 170) + 5 * sin(Double(s) / 41)
                    let step = v / 720
                    km += step
                    heading += 0.012 * sin(km / 3.1) + 0.02 * sin(km / 0.9)
                    lat += step * cos(heading) / 111.32
                    lon += step * sin(heading) / 108.7
                    top = max(top, Int(v))
                    let p = RideSample(t: Double(s), speedKmh: Int(v), rpm: standing ? 1_480 : 4_300, gear: standing ? 0 : 5, throttlePct: standing ? 0 : 18,
                                       lat: routed ? lat : nil, lon: routed ? lon : nil)
                    p.fuelPct = Int(fuel - km / 30.5 / Tank.litres * 100)
                    p.odoKm = odo + km
                    samples.append(p)
                }
                ride.samples = samples
                ride.end = start.addingTimeInterval(TimeInterval((minutes + rest) * 60))
                ride.distanceKm = km
                ride.topSpeedKmh = top
                fuel -= km / 30.5 / Tank.litres * 100
                ride.endFuelPct = Int(fuel)
                odo += km
                if fuel < 45 {
                    if !bare { context.insert(FillUp(date: ride.end.addingTimeInterval(600), litres: (95 - fuel) / 100 * Tank.litres, pricePerLitre: 104.2, odoKm: odo, fullTank: true)) }
                    fuel = 95
                }
            }
            heading += 0.7
        }
        let trip = LongTrip(name: bare ? "" : "Hill weekend", days: last.adding(1 - plan.count)...last, out: [], bikeKey: nil)
        context.insert(trip)
        if !bare { trip.costs = [TripCost(.stay, rupees: 3_200, note: "2 nights"), TripCost(.rest, rupees: 1_850, note: nil)] }
        try? context.save()
    }
}
#endif
