import Foundation
import SwiftData
import TwistgripProtocol
import TwistgripRides

/// One of the rider's bikes. Everything recorded carries its `key`, so each bike has its own logbook.
@Model
final class Bike {
    var key: String
    var name: String
    var modelID: String
    /// What this phone knows the bike by over Bluetooth.
    var peripheral: UUID?
    /// Twistgrip connects to it by itself. Off once the rider forgets it; the row and its rides stay.
    var paired: Bool
    var addedAt: Date
    /// When it was last connected.
    var lastOn: Date?

    init(name: String, modelID: String, peripheral: UUID?) {
        self.key = UUID().uuidString
        self.name = name
        self.modelID = modelID
        self.peripheral = peripheral
        self.paired = true
        self.addedAt = .now
    }
}

/// A recorded ride. It stays on the phone, unless it was ridden with a group (hard rule 2).
@Model
final class Ride {
    var start: Date
    var end: Date
    var distanceKm: Double
    var topSpeedKmh: Int
    var startOdoDeciKm: Int?
    var startFuelPct: Int?
    var endFuelPct: Int?
    /// From the demo bike: shown with a "Demo" tag, never mixed into real totals.
    var demo: Bool
    var upshifts: Int
    /// The highest revs any frame showed. Nil on rides recorded before the app kept it; their samples still have one a second.
    var maxRpm: Int?
    /// `shifts` as JSON. Nil on rides recorded before the app kept them.
    private var shiftData: Data?
    /// The server's id for it, once a group ride has started going up, and when it got there. Nil on every other ride.
    var uploadID: String?
    var uploadedAt: Date?
    /// Goes up when a ride the server has is carried on or split, so that its copy is replaced.
    var rev: Int = 1
    /// The bike's `key`. Nil on the demo's.
    var bikeKey: String?
    /// How long the bike stood at the breaks this ride was carried on after.
    private(set) var stoppedS: Double = 0
    /// `legs` as JSON.
    private var legData: Data?
    @Relationship(deleteRule: .cascade, inverse: \RideSample.ride) var samples: [RideSample] = []

    init(start: Date, demo: Bool, startOdoDeciKm: Int?, startFuelPct: Int?) {
        self.start = start
        self.end = start
        self.distanceKm = 0
        self.topSpeedKmh = 0
        self.startOdoDeciKm = startOdoDeciKm
        self.startFuelPct = startFuelPct
        self.endFuelPct = startFuelPct
        self.demo = demo
        self.upshifts = 0
    }

    /// Every upshift and the revs it was made at, read off the ride's frames.
    var shifts: [RideCounts.Shift]? {
        get { shiftData.flatMap { try? JSONDecoder().decode([RideCounts.Shift].self, from: $0) } }
        set { shiftData = newValue.flatMap { try? JSONEncoder().encode($0) } }
    }

    /// The parts of a ride that was carried on after a break, in order. Empty for one ridden in one go.
    var legs: [RideLeg] {
        get { legData.flatMap { try? JSONDecoder().decode([RideLeg].self, from: $0) } ?? [] }
        set {
            legData = newValue.count > 1 ? try? JSONEncoder().encode(newValue) : nil
            stoppedS = RideLegs.stoppedS(newValue)
        }
    }
    /// The whole ride as one leg.
    var asLeg: RideLeg { RideLeg(fromS: 0, toS: end.timeIntervalSince(start), km: distanceKm, topKmh: topSpeedKmh, upshifts: upshifts) }
    /// When it was actually ridden. Empty for one ridden in one go.
    var rode: [DateInterval] {
        stoppedS > 0 ? RideLegs.stretches(legs).map { DateInterval(start: start.addingTimeInterval($0.fromS), duration: $0.seconds) } : []
    }

    /// The riding time, without the breaks.
    var duration: TimeInterval { max(0, end.timeIntervalSince(start) - stoppedS) }
    var avgKmh: Double { duration > 0 ? distanceKm / (duration / 3600) : 0 }
    var sortedSamples: [RideSample] { samples.sorted { $0.t < $1.t } }

    /// Points of the tank the gauge says this ride used, from its own `samples`; nil when it never read the gauge.
    /// Reads every sample, so work it out once and keep it, not on every redraw.
    func fuelUsedPct(_ samples: [RideSample]) -> Int? {
        let kept = RideMath.fuelUsedPct(samples.map { FuelReading(t: $0.t, speedKmh: $0.speedKmh, fuelPct: $0.fuelPct) })
        // Rides from before samples kept the gauge have only its first and last reading.
        return kept ?? startFuelPct.flatMap { a in endFuelPct.map { max(0, a - $0) } }
    }

    /// Economy by the gauge, once it has dropped enough to say anything. The same floor as Android's
    /// `FuelCost.MIN_GAUGE_PCT`. Reads every sample.
    var kmPerLitre: Double? {
        guard let used = fuelUsedPct(sortedSamples), used >= 3 else { return nil }
        return distanceKm / (Tank.litres * Double(used) / 100)
    }

    /// Its regular route's name if the rider gave one, else where it went, or "Morning ride" and so on with no route to go by.
    @MainActor var title: String { Self.title(start) }

    /// The name of the ride that set off then.
    @MainActor static func title(_ start: Date) -> String {
        RouteBook.shared.name(start) ?? RidePlaces.shared.title(start) ?? timeTitle(start)
    }

    static func timeTitle(_ start: Date) -> String {
        let h = Calendar.current.component(.hour, from: start)
        switch h {
        case 5...11: return "Morning ride"
        case 12...16: return "Afternoon ride"
        case 17...20: return "Evening ride"
        default: return "Night ride"
        }
    }

    /// Rides shorter than this are dropped, like on Android.
    static let minDuration: TimeInterval = 60
    static let minDistanceKm = 0.2
}

/// One sample a second while a ride records.
@Model
final class RideSample {
    /// Seconds from the ride's start.
    var t: Double
    var speedKmh: Int
    var rpm: Int
    var gear: Int
    var throttlePct: Int
    var lat: Double?
    var lon: Double?
    /// The rest of what Android keeps a second, for the CSV export. Nil when the bike or the phone didn't give it.
    var brake: Bool?
    var fuelPct: Int?
    var odoKm: Double?
    var altM: Double?
    /// The engine temperature byte as the bike sent it: its offset is the rider's to set, and may change.
    var engineTempRaw: Int?
    var ride: Ride?

    init(t: Double, speedKmh: Int, rpm: Int, gear: Int, throttlePct: Int, lat: Double?, lon: Double?) {
        self.t = t
        self.speedKmh = speedKmh
        self.rpm = rpm
        self.gear = gear
        self.throttlePct = throttlePct
        self.lat = lat
        self.lon = lon
    }

    /// Fuel and odometer from the same frame as the rest of the sample, and whether the brake was on since the last one.
    func fill(from t: Telemetry, braked: Bool) {
        brake = t.value(Field.brake).map { _ in braked }
        fuelPct = t.value(Field.fuelPct)
        odoKm = t.value(Field.odoDeciKm).map { Double($0) / 10 }
        engineTempRaw = t.value(Field.engineTempRaw)
    }
}

/// A trip to the pump, entered by the rider or noticed in the fuel gauge.
@Model
final class FillUp {
    var date: Date
    var litres: Double
    /// 0 when nobody said; read `price`.
    var pricePerLitre: Double
    var odoKm: Double?
    var fullTank: Bool
    var bikeKey: String?
    /// Read off the fuel gauge, so the litres are an estimate until the rider types the pump's.
    var auto: Bool = false
    var fuel: String = "E20"
    /// The gauge before and after, when it was read around the fill-up.
    var fromPct: Int?
    var toPct: Int?

    init(date: Date, litres: Double, pricePerLitre: Double, odoKm: Double?, fullTank: Bool) {
        self.date = date
        self.litres = litres
        self.pricePerLitre = pricePerLitre
        self.odoKm = odoKm
        self.fullTank = fullTank
    }

    var price: Double? { pricePerLitre > 0 ? pricePerLitre : nil }
    var cost: Double? { price.map { litres * $0 } }
    /// "₹ 708", or "≈ ₹ 708" while the litres are the gauge's. Nil without a price.
    var costText: String? { cost.map { auto ? Fmt.about(Fmt.money($0)) : Fmt.money($0) } }
    var burn: RunningCost.Fill { .init(date: date, litres: litres, pricePerLitre: price, odoKm: odoKm, full: fullTank, fuel: fuel, auto: auto) }
    var pumped: PumpMileage.Fill { .init(date: date, litres: litres, odoKm: odoKm, full: fullTank, fuel: fuel, auto: auto) }
}

/// Something other than fuel that the rider paid for. It stays on the phone, and in the rider's own file.
@Model
final class Expense {
    /// An `ExpenseKind`.
    var kind: String
    var rupees: Double
    /// The day it was paid, in days since 1970: a day has no time zone.
    var paidDay: Int
    var note: String?
    /// Insurance only: the first day it covers, and for how many months.
    var startDay: Int?
    var months: Int?
    var bikeKey: String?

    init(_ s: Spend, bikeKey: String?) {
        kind = s.kind.rawValue
        rupees = s.rupees
        paidDay = s.paid.number
        self.bikeKey = bikeKey
        set(s)
    }

    func set(_ s: Spend) {
        kind = s.kind.rawValue
        rupees = s.rupees
        paidDay = s.paid.number
        note = s.note
        startDay = s.starts?.number
        months = s.months
    }

    var spend: Spend {
        Spend(kind: ExpenseKind(rawValue: kind) ?? .other, rupees: rupees, paid: CalendarDay(number: paidDay),
              starts: startDay.map { CalendarDay(number: $0) }, months: months, note: note)
    }
}

/// Several days' rides the rider put together. It holds days and not rides: a ride that is deleted, joined or split is
/// simply in it or not, and deleting a trip can't touch a ride.
@Model
final class LongTrip {
    /// Empty when the rider gave it none; it goes by its days then.
    var name: String
    /// Days since 1970, both included.
    var firstDay: Int
    var lastDay: Int
    /// Days in between the rider left out, as "20804,20806".
    private var leftOut: String
    var bikeKey: String?
    @Relationship(deleteRule: .cascade, inverse: \TripCost.trip) var costs: [TripCost] = []

    init(name: String, days: ClosedRange<CalendarDay>, out: Set<CalendarDay>, bikeKey: String?) {
        self.name = name
        firstDay = days.lowerBound.number
        lastDay = days.upperBound.number
        leftOut = ""
        self.bikeKey = bikeKey
        self.out = out
    }

    var days: ClosedRange<CalendarDay> {
        get { CalendarDay(number: firstDay)...CalendarDay(number: max(firstDay, lastDay)) }
        set { firstDay = newValue.lowerBound.number; lastDay = newValue.upperBound.number }
    }
    var out: Set<CalendarDay> {
        get { Set(leftOut.split(separator: ",").compactMap { Int($0).map { CalendarDay(number: $0) } }) }
        set { leftOut = newValue.sorted().map { "\($0.number)" }.joined(separator: ",") }
    }
    var title: String { name.isEmpty ? LongTripMath.span(days.lowerBound, days.upperBound, year: false) : name }
}

enum TripCostKind: String, CaseIterable {
    case stay, rest
    var label: String { self == .stay ? "Stay" : "Food and the rest" }
}

/// What a trip cost besides fuel. Not an `Expense`: the bike's cost per kilometre never sees it.
@Model
final class TripCost {
    /// A `TripCostKind`.
    var kind: String
    var rupees: Double
    var note: String?
    var added: Date
    var trip: LongTrip?

    init(_ kind: TripCostKind, rupees: Double, note: String?) {
        self.kind = kind.rawValue
        self.rupees = rupees
        self.note = note
        added = .now
    }

    var what: TripCostKind { TripCostKind(rawValue: kind) ?? .rest }
}

enum Tank {
    /// The RTR 310's tank, as on Android.
    static let litres = 11.0
}

/// An alert that fired: Twistgrip's own rule or a cluster warning. Kept on the phone like rides (hard rule 2).
/// Kinds and sources use Android's names (`AlertKind`, `AlertSource`).
@Model
final class AlertEvent {
    var at: Date
    var kind: String
    var source: String
    var title: String
    var detail: String
    /// From the demo bike: logged, never notified, shown with a "Demo" tag.
    var demo: Bool
    /// The ride recording when it fired, if any.
    var ride: Ride?
    var bikeKey: String?

    init(at: Date, kind: String, source: String, title: String, detail: String, demo: Bool, ride: Ride?) {
        self.at = at
        self.kind = kind
        self.source = source
        self.title = title
        self.detail = detail
        self.demo = demo
        self.ride = ride
    }
}
