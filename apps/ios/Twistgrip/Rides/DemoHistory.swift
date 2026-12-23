import Foundation
import SwiftData
import TwistgripProtocol
import TwistgripRides

/// Demo rides for previews and screenshots: the invented demo ride, decoded and recorded the way a real one would
/// be, on a few earlier days. Every ride is flagged as demo unless `asReal` says otherwise.
enum DemoHistory {
    /// `asReal` logs them as the bike's own rides, so a Debug preview can show the records they would set.
    static func seed(into context: ModelContext, now: Date = .now, asReal: Bool = false) {
        let existing = (try? context.fetchCount(FetchDescriptor<Ride>())) ?? 0
        guard existing == 0 else { return }
        let frames = DemoRide.frames(minutes: 6)
        let cal = Calendar.current
        let days: [(Int, Int)] = [(0, 8), (1, 18), (2, 7), (4, 9), (5, 19), (7, 8), (8, 17), (10, 7), (12, 18)]
        for (i, (daysAgo, hour)) in days.enumerated() {
            guard let day = cal.date(byAdding: .day, value: -daysAgo, to: now),
                  let start = cal.date(bySettingHour: hour, minute: 10 + i * 3, second: 0, of: day),
                  start < now else { continue }
            record(frames, startingAt: start, fuelDrop: i, demo: !asReal, into: context)
        }
        let fill = FillUp(date: cal.date(byAdding: .day, value: -6, to: now)!, litres: 6.4, pricePerLitre: 103.1,
                          odoKm: 12_201, fullTank: true)
        context.insert(fill)
        try? context.save()
    }

    private static func record(_ frames: [TimedFrame], startingAt start: Date, fuelDrop: Int, demo: Bool, into context: ModelContext) {
        var t = Telemetry()
        var ride: Ride?
        var lastSample = -1.0
        var lastOdo: Int?
        var odoBase: Int?
        let watch = AlertWatch()
        var counts = RideCounts()
        for f in frames {
            let at = start.addingTimeInterval(f.at)
            let live = f.bytes[1] == Frame.idLive
            guard FrameDecoder.decode(f.bytes, into: &t, at: at) else { continue }
            for a in watch.onFrame(t, nowMs: Int64(at.timeIntervalSince1970 * 1000), fromBike: false, settings: AlertSettings()) {
                context.insert(AlertEvent(at: at, kind: a.kind.rawValue, source: a.source.rawValue, title: a.title,
                                          detail: a.detail, demo: demo, ride: ride))
            }
            let speed = t.value(Field.speedKmh) ?? 0
            if ride == nil {
                guard speed > 0 else { continue }
                let r = Ride(start: at, demo: demo, startOdoDeciKm: t.value(Field.odoDeciKm), startFuelPct: 70 - fuelDrop * 3)
                context.insert(r)
                ride = r
            }
            guard let r = ride else { continue }
            if let odo = t.value(Field.odoDeciKm) {
                if odoBase == nil { odoBase = odo }
                if let p = lastOdo, odo > p { r.distanceKm += Double(odo - p) / 10 }
                lastOdo = odo
            }
            counts.push(t, live: live, atMs: Int64(at.timeIntervalSince1970 * 1000))
            r.topSpeedKmh = counts.topKmh
            r.end = at
            if f.at - lastSample >= 1, live {
                lastSample = f.at
                let p = DemoRoute.at(Double((lastOdo ?? 0) - (odoBase ?? 0)) * 100)
                let s = RideSample(t: at.timeIntervalSince(r.start), speedKmh: counts.kmh ?? speed, rpm: counts.rpm ?? 0,
                                   gear: t.gear ?? 0, throttlePct: t.value(Field.throttlePct) ?? 0, lat: p.lat, lon: p.lon)
                s.fill(from: t, braked: counts.braked())
                s.ride = r
                context.insert(s)
            }
        }
        if let r = ride {
            r.upshifts = counts.shifts.count
            r.shifts = counts.shifts
            r.endFuelPct = (r.startFuelPct ?? 70) - 2
            if let moving = r.sortedSamples.last(where: { $0.speedKmh > 0 }) { r.end = r.start.addingTimeInterval(moving.t + 1) }
        }
    }
}
