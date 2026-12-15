import SwiftData
import SwiftUI
import TwistgripRides

/// The record book: each best, when it was set and what it beat. Demo rides never count, as on Android.
struct RecordsView: View {
    @Query(sort: \Ride.start) private var rides: [Ride]
    @Environment(Recorder.self) private var recorder

    var body: some View {
        let finished = rides.filter { $0 !== recorder.current }
        let counted = finished.filter { !$0.demo }
        let byID = Dictionary(uniqueKeysWithValues: counted.map { ($0.persistentModelID, $0) })
        let book = RecordBook.build(counted.map {
            RideFacts(id: $0.persistentModelID, start: $0.start, km: $0.distanceKm, seconds: $0.duration, topSpeedKmh: $0.topSpeedKmh)
        })
        ScrollViewReader { proxy in
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Records", subtitle: "Your bests, and when you set them.")
                if counted.isEmpty {
                    Text(finished.isEmpty
                         ? "No rides yet. Your bests start with your first ride."
                         : "Demo rides don't count towards records. Ride with your bike and your bests start here.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .card(padding: Space.s16)
                } else {
                    summary(book)
                    VStack(spacing: Space.s12) {
                        ForEach(RecordKind.allCases, id: \.self) { k in
                            if let r = book.records[k] { card(r, ride: r.best.rideID.flatMap { byID[$0] }) }
                        }
                    }
                    if let saddle = counted.max(by: { $0.duration < $1.duration }) {
                        VStack(alignment: .leading, spacing: Space.s8) {
                            Text("More bests").labelStyle()
                            HStack {
                                Text("Longest time in the saddle").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                                Spacer()
                                Text("\(Fmt.duration(saddle.duration)) · \(Self.date(saddle.start))")
                                    .font(TGFont.caption).foregroundStyle(Pal.tx1)
                            }
                            .card(padding: Space.s16)
                        }
                        .id("end")
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .padding(.bottom, Space.s24)
        }
        .scrollIndicators(.hidden)
        .onAppear { if let id = LaunchArgs.value("-scrollTo") { proxy.scrollTo(id, anchor: .bottom) } }
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func summary(_ b: RecordBookResult<PersistentIdentifier>) -> some View {
        HStack(alignment: .top, spacing: 0) {
            stat("Streak now", b.streakNow == 1 ? "1 day" : "\(b.streakNow) days")
            stat("Usual day", b.usualDayKm.map { "\(Fmt.km($0))\u{00A0}km" } ?? "–")
            stat("This month", "\(Fmt.km(b.thisMonthKm))\u{00A0}km")
        }
        .card(padding: Space.s16)
    }

    @ViewBuilder private func card(_ r: Record<PersistentIdentifier>, ride: Ride?) -> some View {
        let body = VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text(r.kind.label).labelStyle()
                Spacer()
                if r.climb.count > 1 { Text("Set \(r.climb.count) times").font(TGFont.caption).foregroundStyle(Pal.tx3) }
                if ride != nil { Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4) }
            }
            Reading(value: Self.value(r.kind, r.best.value), unit: Self.unit(r.kind, r.best.value), font: TGFont.numM)
            Text(Self.when(r.kind, r.best)).font(TGFont.caption).foregroundStyle(Pal.tx2)
            if let p = r.previous {
                Text("Beat \(Self.value(r.kind, p.value))\u{00A0}\(Self.unit(r.kind, p.value)) from \(Self.date(p.from))")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            } else if let n = r.nextBest, n.value == r.best.value {
                Text("Matched on \(Self.date(n.from))").font(TGFont.caption).foregroundStyle(Pal.tx3)
            } else if let n = r.nextBest {
                Text("Next best \(Self.value(r.kind, n.value))\u{00A0}\(Self.unit(r.kind, n.value))")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
        if let ride {
            NavigationLink { RideDetailView(ride: ride) } label: { body }.buttonStyle(.plain)
        } else {
            body
        }
    }

    private func stat(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Text(value).font(TGFont.numS).foregroundStyle(Pal.tx1).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    static func value(_ k: RecordKind, _ v: Double) -> String {
        switch k {
        case .topSpeed, .streak: return "\(Int(v))"
        default: return Fmt.km(v)
        }
    }

    static func unit(_ k: RecordKind, _ v: Double) -> String {
        switch k {
        case .topSpeed: return "km/h"
        case .streak: return v == 1 ? "day" : "days"
        default: return "km"
        }
    }

    static func date(_ d: Date) -> String { d.formatted(.dateTime.day().month(.abbreviated).year()) }

    static func when(_ k: RecordKind, _ e: RecordEntry<PersistentIdentifier>) -> String {
        switch k {
        case .month: return e.from.formatted(.dateTime.month(.wide).year()) + " · \(e.rides) rides"
        case .streak: return "\(date(e.from)) to \(date(e.to))"
        case .day: return date(e.from) + (e.rides > 1 ? " · \(e.rides) rides" : "")
        default: return date(e.from)
        }
    }
}
