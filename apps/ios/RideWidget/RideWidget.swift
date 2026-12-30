import ActivityKit
import SwiftUI
import WidgetKit

@main
struct RideWidgetBundle: WidgetBundle {
    var body: some Widget { RideLiveActivity() }
}

/// The ride in progress on the lock screen and in the Dynamic Island.
/// Board: design/mockups/2026-12-iphone-lock-screen.
struct RideLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RideActivityAttributes.self) { context in
            RideCard(ride: context.state, stale: context.isStale)
                .padding(Space.s16)
                .activityBackgroundTint(Pal.bg0.opacity(0.88))
                .activitySystemActionForegroundColor(Pal.tx1)
                .widgetURL(link(context.state).url)
        } dynamicIsland: { context in
            let ride = context.state
            let stale = context.isStale
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { RideStatus(ride: ride, stale: stale, short: true).padding(.leading, Space.s8).dynamicTypeSize(.large) }
                DynamicIslandExpandedRegion(.trailing) { RideNote(ride: ride, stale: stale).padding(.trailing, Space.s8).dynamicTypeSize(.large) }
                DynamicIslandExpandedRegion(.bottom) { RideValues(ride: ride, stale: stale).padding(.horizontal, Space.s8).padding(.vertical, Space.s8).dynamicTypeSize(.large) }
            } compactLeading: {
                HStack(spacing: 6) {
                    LinkDot(stale: stale, off: Pal.tx3)
                    if stale {
                        Text("No link").font(TGFont.archivo(14, weight: 600)).foregroundStyle(Pal.tx3)
                    } else {
                        let t = RideTime.short(ride)
                        Reading(value: t.value, unit: t.unit, font: TGFont.archivo(17, width: 66, weight: 700))
                    }
                }
                .padding(.leading, Space.s4)
                .dynamicTypeSize(.large)
            } compactTrailing: {
                Reading(value: Fmt.km(ride.distanceKm), unit: "km", font: TGFont.archivo(17, width: 66, weight: 700),
                        color: stale ? Pal.tx3 : nil)
                    .padding(.trailing, Space.s4)
                    .dynamicTypeSize(.large)
            } minimal: {
                Image(systemName: "gauge.with.needle").foregroundStyle(stale ? Pal.tx3 : Pal.volt)
                    .accessibilityLabel(stale ? "Ride, no link to the bike" : "Ride recording")
            }
            .widgetURL(link(ride).url)
            .keylineTint(Pal.volt)
        }
    }

    private func link(_ ride: RideActivityAttributes.ContentState) -> RideLink {
        ride.saved == nil ? .cockpit : .ride(ride.start)
    }
}

private struct RideCard: View {
    let ride: RideActivityAttributes.ContentState
    let stale: Bool

    var body: some View {
        VStack(spacing: Space.s12) {
            HStack {
                RideStatus(ride: ride, stale: stale)
                Spacer(minLength: Space.s8)
                RideNote(ride: ride, stale: stale)
            }
            RideValues(ride: ride, stale: stale)
        }
        // iOS gives the card a set height.
        .dynamicTypeSize(.large)
    }
}

/// "Recording", or what it is instead.
private struct RideStatus: View {
    let ride: RideActivityAttributes.ContentState
    let stale: Bool
    /// The island is narrower than the lock screen.
    var short = false

    var body: some View {
        HStack(spacing: 7) {
            if ride.saved == nil { LinkDot(stale: stale) }
            Text(text).font(TGFont.archivo(13, weight: 600)).foregroundStyle(Pal.tx1).lineLimit(1)
        }
    }

    private var text: String {
        if ride.saved != nil { return ride.demo ? "Demo ride saved" : "Ride saved" }
        if stale { return short ? "No link" : "No link to the bike" }
        return ride.demo ? "Demo ride" : "Recording"
    }
}

/// The right-hand side of the top line: range, when the values were read, or when the ride was.
private struct RideNote: View {
    let ride: RideActivityAttributes.ContentState
    let stale: Bool

    var body: some View {
        Group {
            if let saved = ride.saved {
                Text("\(ride.start.formatted(date: .omitted, time: .shortened)) to \(saved.end.formatted(date: .omitted, time: .shortened))")
            } else if stale {
                Text("Last read \(ride.readAt.formatted(date: .omitted, time: .shortened))").foregroundStyle(Pal.tx1)
            } else if let km = ride.rangeKm {
                Text("\(km) km range")
            }
        }
        .font(TGFont.archivo(13, weight: 500)).foregroundStyle(Pal.tx2)
        .lineLimit(1).minimumScaleFactor(0.8)
    }
}

private struct RideValues: View {
    let ride: RideActivityAttributes.ContentState
    let stale: Bool

    var body: some View {
        VStack(spacing: 14) {
            HStack(alignment: .top, spacing: 10) {
                column("Ride time") { time }
                column("Distance") { Reading(value: Fmt.km(ride.distanceKm), unit: "km", font: Self.figure) }
                if let kmpl = ride.saved?.kmPerLitre {
                    column("Mileage") { Reading(value: Fmt.about(Fmt.km(kmpl)), unit: "km/l", font: Self.figure) }
                } else if let all = ride.barsOf {
                    column("Fuel") { Reading(value: Fmt.int(ride.fuelBars), unit: "of \(all)", font: Self.figure) }
                } else {
                    column("Fuel") { Reading(value: Fmt.int(ride.fuelPct), unit: "%", font: Self.figure) }
                }
            }
            if ride.saved == nil, let all = ride.barsOf, let n = ride.fuelBars {
                FuelBars(bars: n, of: all, height: 6, empty: Pal.bg4).opacity(stale ? 0.45 : 1)
            } else if ride.saved == nil, let pct = ride.fuelPct {
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Pal.bg4)
                        Capsule().fill(Pal.volt).frame(width: g.size.width * Double(min(max(pct, 0), 100)) / 100)
                    }
                }
                .frame(height: 6)
                .opacity(stale ? 0.45 : 1)
                .accessibilityHidden(true)
            }
        }
    }

    private static let figure = TGFont.archivo(34, width: 66, weight: 700)

    @ViewBuilder private var time: some View {
        if ride.saved != nil {
            let t = RideTime.short(ride)
            Reading(value: t.value, unit: t.unit, font: Self.figure)
        } else if stale {
            Reading(value: Fmt.clock(ride.readAt.timeIntervalSince(ride.clockFrom)), font: Self.figure)
        } else {
            // iOS runs this clock between updates. It stops by itself when the values are old, before iOS greys them.
            Text(timerInterval: ride.clockFrom...max(ride.clockFrom, ride.readAt).addingTimeInterval(RideActivityAttributes.staleAfter), countsDown: false)
                .font(Self.figure).monospacedDigit().foregroundStyle(Pal.tx1)
                .lineLimit(1).minimumScaleFactor(0.6)
        }
    }

    private func column<C: View>(_ label: String, @ViewBuilder _ value: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(label).labelStyle().lineLimit(1)
            value().opacity(stale ? 0.45 : 1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// Filled while the bike is sending, a ring once it isn't.
private struct LinkDot: View {
    let stale: Bool
    var off = Pal.volt

    var body: some View {
        Group {
            if stale { Circle().strokeBorder(off, lineWidth: 1.5) } else { Circle().fill(Pal.volt) }
        }
        .frame(width: 8, height: 8)
        .accessibilityHidden(true)
    }
}

/// Hours and minutes, where the seconds would only be old: "1:12", or "26 min" within the first hour.
private enum RideTime {
    static func short(_ r: RideActivityAttributes.ContentState) -> (value: String, unit: String) {
        let m = max(0, Int((r.saved?.end ?? r.readAt).timeIntervalSince(r.clockFrom) / 60))
        return m >= 60 ? (String(format: "%d:%02d", m / 60, m % 60), "") : ("\(m)", "min")
    }
}
