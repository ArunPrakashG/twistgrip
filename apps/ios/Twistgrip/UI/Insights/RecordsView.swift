import SwiftData
import SwiftUI
import TwistgripRides

/// The record book: each best, when it was set and what it beat. Demo rides never count, as on Android.
struct RecordsView: View {
    @Query(sort: \Ride.start) private var rides: [Ride]
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    /// Each ride's rider score; the smoothest ride waits for them.
    @State private var scores: [PersistentIdentifier: Int] = [:]

    var body: some View {
        let finished = rides.filter { $0 !== recorder.current && bike.bikes.own($0.bikeKey) }
        let counted = finished.filter { !$0.demo }
        let byID = Dictionary(uniqueKeysWithValues: counted.map { ($0.persistentModelID, $0) })
        let book = RecordBook.build(counted.map { $0.facts(score: scores[$0.persistentModelID]) })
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
                            if let r = book.records[k] { NavigationLink { RecordDetailView(record: r, rides: byID) } label: { card(r) }.buttonStyle(.plain) }
                        }
                        NavigationLink { LaunchView() } label: { launch }.buttonStyle(.plain).accessibilityIdentifier("record-launch")
                    }
                    if let saddle = counted.max(by: { $0.duration < $1.duration }) {
                        VStack(alignment: .leading, spacing: Space.s8) {
                            Text("More bests").labelStyle()
                            HStack {
                                Text("Longest time in the saddle").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                                Spacer()
                                Text("\(Fmt.duration(saddle.duration)) · \(RecordText.date(saddle.start))")
                                    .font(TGFont.caption).foregroundStyle(Pal.tx1)
                            }
                            .card(padding: Space.s16)
                        }
                        .id("end")
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .onAppear { if let id = LaunchArgs.value("-scrollTo") { proxy.scrollTo(id, anchor: .bottom) } }
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: counted.count) {
            let store = context.container, recording = recorder.current?.persistentModelID
            let read = await Task.detached { RideScores.all(except: recording, store: store) }.value
            if !Task.isCancelled { scores = read }
        }
    }

    private func summary(_ b: RecordBookResult<PersistentIdentifier>) -> some View {
        SideBySide(spacing: 0) {
            stat("Streak now", b.streakNow == 1 ? "1 day" : "\(b.streakNow) days")
            stat("Usual day", b.usualDayKm.map { "\(Fmt.km($0))\u{00A0}km" } ?? "–")
            stat("This month", "\(Fmt.km(b.thisMonthKm))\u{00A0}km")
        }
        .card(padding: Space.s16)
    }

    private func card(_ r: Record<PersistentIdentifier>) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text(r.kind.label).labelStyle()
                Spacer()
                if r.climb.count > 1 { Text("Set \(r.climb.count) times").font(TGFont.caption).foregroundStyle(Pal.tx3) }
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
            Reading(value: RecordText.value(r.kind, r.best.value), unit: RecordText.unit(r.kind, r.best.value), font: TGFont.numM)
            Text(RecordText.when(r.kind, r.best)).font(TGFont.caption).foregroundStyle(Pal.tx2)
            if let p = r.previous {
                Text("Beat \(RecordText.value(r.kind, p.value))\u{00A0}\(RecordText.unit(r.kind, p.value)) from \(RecordText.date(p.from))")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            } else if let n = r.nextBest, n.value == r.best.value {
                Text("Matched on \(RecordText.date(n.from))").font(TGFont.caption).foregroundStyle(Pal.tx3)
            } else if let n = r.nextBest {
                Text("Next best \(RecordText.value(r.kind, n.value))\u{00A0}\(RecordText.unit(r.kind, n.value))")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
        .contentShape(Rectangle())
    }

    /// 0 to 60, which the launch timer sets and not a ride.
    private var launch: some View {
        let best = bike.launch.best(.zeroTo60)
        return VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text("\(LaunchTarget.zeroTo60.label)\u{00A0}km/h").labelStyle()
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Pal.tx4)
            }
            Reading(value: best.map { LaunchTimer.seconds($0.ms) }, unit: "s", font: TGFont.numM)
            Text(best == nil ? "Not set yet. The launch timer sets it, on a closed road or a track." : "From the launch timer")
                .font(TGFont.caption).foregroundStyle(Pal.tx2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
        .contentShape(Rectangle())
    }

    private func stat(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle()
            Text(value).font(TGFont.numS).foregroundStyle(Pal.tx1).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
