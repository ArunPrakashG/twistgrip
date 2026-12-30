import SwiftData
import SwiftUI
import TwistgripRides

/// A ride that set a record, the moment it's saved: the record, what it beat, and the ride's own numbers.
struct NewRecordView: View {
    let moment: RecordMoment
    let openRide: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let r = moment.record, ride = moment.ride
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                HStack {
                    Text("Ride saved · \(ride.start.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)))").labelStyle()
                    Spacer()
                    Button { dismiss() } label: {
                        Image(systemName: "xmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Pal.tx1)
                            .frame(width: 44, height: 44).background(Pal.bg2, in: Circle())
                    }
                    .accessibilityLabel("Close")
                }
                Text(ride.title).font(TGFont.heading).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
                VStack(spacing: Space.s12) {
                    Text("New record").font(TGFont.label).tracking(1).textCase(.uppercase).foregroundStyle(Pal.inkOnFill)
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(Pal.volt, in: RoundedRectangle(cornerRadius: Space.chip))
                    Text(r.kind.label).labelStyle()
                    Reading(value: RecordText.value(r.kind, r.value), unit: RecordText.unit(r.kind, r.value), font: TGFont.numXL, color: Pal.volt)
                    VStack(spacing: Space.s4) {
                        Text("\(RecordText.gain(r.kind, r.value, r.old.value)) past your old best").font(TGFont.button).foregroundStyle(Pal.tx1)
                        Text("\(RecordText.value(r.kind, r.old.value))\u{00A0}\(RecordText.unit(r.kind, r.old.value)), \(RecordText.when(r.kind, r.old))")
                            .font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    Text("Your \(RecordText.ordinal(r.nth)) \(r.kind.label.lowercased()) record").font(TGFont.caption).foregroundStyle(Pal.tx2)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.vertical, Space.s8)
                .card()
                .accessibilityElement(children: .combine)
                HStack(alignment: .top, spacing: Space.s12) {
                    MetricTile(label: "Time", value: Fmt.duration(ride.duration))
                    MetricTile(label: "Avg", value: "\(Int(ride.avgKmh.rounded()))", unit: "km/h")
                    MetricTile(label: "Top", value: "\(ride.topSpeedKmh)", unit: "km/h")
                }
                .fixedSize(horizontal: false, vertical: true)
                Button("See the whole ride", action: openRide).buttonStyle(PrimaryButtonStyle())
            }
            .padding(Space.s20)
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .presentationBackground(Pal.bg0)
    }
}

/// One record's page: the best, and every best it took before it.
struct RecordDetailView: View {
    let record: Record<PersistentIdentifier>
    let rides: [PersistentIdentifier: Ride]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: record.kind.label, subtitle: Self.about(record.kind))
                VStack(alignment: .leading, spacing: Space.s8) {
                    Reading(value: RecordText.value(record.kind, record.best.value), unit: RecordText.unit(record.kind, record.best.value), font: TGFont.numL, color: Pal.volt)
                    Text(RecordText.when(record.kind, record.best)).font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                    if let p = record.previous {
                        Text("\(RecordText.gain(record.kind, record.best.value, p.value)) past the one before").font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
                if let ride = record.best.rideID.flatMap({ rides[$0] }) {
                    NavigationLink("See this ride") { RideDetailView(ride: ride) }.buttonStyle(PrimaryButtonStyle())
                    NavigationLink("Share a picture of it") { ShareRideView(ride: ride) }.buttonStyle(SecondaryButtonStyle())
                }
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text(record.climb.count == 1 ? "Set once" : "Every time you set it").labelStyle()
                    VStack(spacing: Space.s12) {
                        ForEach(Array(record.climb.enumerated().reversed()), id: \.offset) { i, e in
                            if let ride = e.rideID.flatMap({ rides[$0] }) {
                                NavigationLink { RideDetailView(ride: ride) } label: { entry(e, i, open: true) }.buttonStyle(.plain)
                            } else {
                                entry(e, i, open: false)
                            }
                        }
                    }
                    .card()
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func entry(_ e: RecordEntry<PersistentIdentifier>, _ i: Int, open: Bool) -> some View {
        HStack(spacing: Space.s8) {
            Text(RecordText.when(record.kind, e)).font(TGFont.bodyS).foregroundStyle(Pal.tx2)
            Spacer(minLength: Space.s8)
            Text("\(RecordText.value(record.kind, e.value))\u{00A0}\(RecordText.unit(record.kind, e.value))")
                .font(TGFont.button).foregroundStyle(i == record.climb.count - 1 ? Pal.volt : Pal.tx1).monospacedDigit()
            if open { Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4) }
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }

    private static func about(_ k: RecordKind) -> String {
        switch k {
        case .topSpeed: return "The highest speed the bike itself reported."
        case .longest: return "The most distance in one ride, by the bike's odometer."
        case .day: return "The most distance in one day, over all its rides."
        case .smoothest: return "The best rider score on a ride of \(Int(RecordBook.smoothMinKm))\u{00A0}km or more."
        case .month: return "The most distance in one month."
        case .streak: return "The most days in a row with a ride."
        }
    }
}

/// How records are written: the number, its unit, when it was set and how far past the last.
enum RecordText {
    static func value(_ k: RecordKind, _ v: Double) -> String {
        switch k {
        case .topSpeed, .streak, .smoothest: return "\(Int(v))"
        default: return Fmt.km(v)
        }
    }

    static func unit(_ k: RecordKind, _ v: Double) -> String {
        switch k {
        case .topSpeed: return "km/h"
        case .smoothest: return "score"
        case .streak: return v == 1 ? "day" : "days"
        default: return "km"
        }
    }

    static func gain(_ k: RecordKind, _ now: Double, _ old: Double) -> String {
        let by = now - old
        return k == .smoothest ? "\(Int(by)) \(by == 1 ? "point" : "points")" : "\(value(k, by))\u{00A0}\(unit(k, by))"
    }

    static func date(_ d: Date) -> String { d.formatted(.dateTime.day().month(.abbreviated).year()) }

    static func when(_ k: RecordKind, _ e: RecordEntry<PersistentIdentifier>) -> String {
        switch k {
        case .month: return e.from.formatted(.dateTime.month(.wide).year()) + (e.rides > 1 ? " · \(e.rides) rides" : "")
        case .streak: return Calendar.current.isDate(e.from, inSameDayAs: e.to) ? date(e.from) : "\(date(e.from)) to \(date(e.to))"
        case .day: return date(e.from) + (e.rides > 1 ? " · \(e.rides) rides" : "")
        default: return date(e.from)
        }
    }

    static func ordinal(_ i: Int) -> String {
        let end = (11...13).contains(i % 100) ? "th" : [1: "st", 2: "nd", 3: "rd"][i % 10] ?? "th"
        return "\(i)\(end)"
    }
}
