import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// The chain, the next service and the papers as they stand, whatever month is on show. Android's `insights/BikeCare.kt`,
/// without its battery ring: the iPhone keeps no log of the resting voltage yet.
struct BikeCareCard: View {
    @Environment(BikeModel.self) private var bike
    @Environment(DocumentStore.self) private var documents
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    /// One part of the bike's care: a ring of what is left, the figure, and what it is of. `left` is 0 to 1.
    private struct Care: Identifiable {
        let id: String
        let name: String
        let icon: String
        let left: Double
        let value: String
        var unit: String? = nil
        let color: Color
        let said: String
    }

    var body: some View {
        let cares = [bike.scooter == nil ? chain : nil, service, papers].compactMap { $0 }   // a scooter has a belt: nothing to lube
        let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s16)) : AnyLayout(HStackLayout(alignment: .top, spacing: 0))
        layout {
            ForEach(cares) { c in
                NavigationLink { HealthView() } label: { ring(c) }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(c.said)
                    .accessibilityHint("Opens Bike health")
                    .accessibilityAddTraits(.isButton)
                    .accessibilityIdentifier("care-\(c.id)")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: Space.s16)
    }

    private func ring(_ c: Care) -> some View {
        // Next to each other three fit; at the largest sizes each gets a line of its own.
        let layout = large ? AnyLayout(HStackLayout(spacing: Space.s16)) : AnyLayout(VStackLayout(spacing: Space.s8))
        return layout {
            ZStack {
                Circle().stroke(Pal.bg3, lineWidth: 4)
                if c.left > 0 {
                    Circle().trim(from: 0, to: min(c.left, 1))
                        .stroke(c.color == Pal.amber || c.color == Pal.red ? c.color : Pal.tx2, style: StrokeStyle(lineWidth: 4, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                }
                Image(systemName: c.icon).font(.system(size: 19, weight: .medium)).foregroundStyle(Pal.tx1)
            }
            .frame(width: 52, height: 52).padding(2)
            VStack(alignment: large ? .leading : .center, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text(c.value).font(TGFont.numS).monospacedDigit().foregroundStyle(c.color)
                    if let unit = c.unit { Text(unit).font(TGFont.caption).foregroundStyle(Pal.tx3) }
                }
                .lineLimit(1).minimumScaleFactor(0.7)
                Text(c.name).font(TGFont.caption).foregroundStyle(Pal.tx3).lineLimit(large ? 2 : 1).minimumScaleFactor(0.8)
            }
        }
        .frame(maxWidth: .infinity, alignment: large ? .leading : .center)
        .contentShape(Rectangle())
    }

    private var odo: Double? { bike.upkeep.odo?.km }
    private func distance(_ km: Double) -> String { Fmt.int(Int(km.rounded())) ?? "" }

    private var chain: Care {
        let care = bike.upkeep.care
        func at(_ left: Double, _ value: String, unit: String? = nil, _ color: Color, _ said: String) -> Care {
            Care(id: "chain", name: "Chain", icon: "link", left: left, value: value, unit: unit, color: color, said: said)
        }
        guard care.lastLube != nil else { return at(0, "Log", Pal.volt, "Chain. No lube logged yet") }
        guard let toGo = odo.flatMap(care.lubeToGoKm) else { return at(0, "–", Pal.tx4, "Chain. Waiting for the bike's odometer") }
        if toGo <= 0 { return at(1, "Due", Pal.amber, "Chain lube due, \(distance(-toGo)) kilometres past") }
        return at(toGo / Double(care.lubeEveryKm), distance(toGo), unit: "km", toGo <= Upkeep.lubeSoonKm ? Pal.amber : Pal.tx1,
                  "Chain. \(distance(toGo)) kilometres to the next lube")
    }

    private var service: Care {
        let care = bike.upkeep.care, toGo = odo.flatMap(care.serviceToGoKm)
        // The bike's own reminder, never the demo's.
        let flagged = bike.source == .bike && (bike.telemetry.value(Field.serviceDue) ?? 0) != 0
        func at(_ left: Double, _ value: String, unit: String? = nil, _ color: Color, _ said: String) -> Care {
            Care(id: "service", name: "Service", icon: "wrench.adjustable", left: left, value: value, unit: unit, color: color, said: said)
        }
        if flagged || (toGo.map { $0 <= 0 } ?? false) { return at(1, "Due", Pal.amber, "Service due") }
        guard care.serviceKm != nil else { return at(0, "Log", Pal.volt, "Service. None logged yet") }
        guard let toGo else { return at(0, "–", Pal.tx4, "Service. Waiting for the bike's odometer") }
        return at(toGo / Double(care.serviceEveryKm), distance(toGo), unit: "km", toGo <= Upkeep.serviceSoonKm ? Pal.amber : Pal.tx1,
                  "Service in \(distance(toGo)) kilometres")
    }

    /// The paper that runs out first.
    private var papers: Care {
        let today = CalendarDay(.now)
        let next = documents.all.under(bike.bikes.active?.key, today: today).filter { $0.until != nil }.min { $0.until! < $1.until! }
        func at(_ left: Double, _ value: String, unit: String? = nil, _ color: Color, _ said: String) -> Care {
            Care(id: "papers", name: next.map { $0.title.count <= 12 ? $0.title : "Papers" } ?? "Papers", icon: "doc.text", left: left, value: value,
                 unit: unit, color: color, said: said)
        }
        guard let next, let left = next.daysLeft(today) else { return at(0, "Add", Pal.volt, "Papers. None added yet") }
        let color = next.standing(today).color(Pal.tx1)
        if left < 0 { return at(1, "Ended", color, "\(next.title) ran out") }
        if left == 0 { return at(0.02, "Today", color, "\(next.title), last day") }
        let days = left == 1 ? "day" : "days"
        return at(min(max(Double(left) / 365, 0.02), 1), Fmt.int(left) ?? "", unit: days, color, "\(next.title), \(left) \(days) left")
    }
}
