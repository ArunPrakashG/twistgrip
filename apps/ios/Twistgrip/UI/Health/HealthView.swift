import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// What the cluster reports about the bike's health, decoded as it is, and the service and chain the rider logs.
/// Nothing is guessed: a value the bike hasn't sent shows as missing.
struct HealthView: View {
    @Environment(BikeModel.self) private var bike

    private struct Check: Identifiable {
        let id: String
        let ok: Bool?
        let value: String?
        let unit: String
        let detail: String
    }

    /// Held here, not on the cards: the chain's moves up the page once a lube is due.
    private enum Sheet: String, Identifiable {
        case lube, every, service, cost
        var id: String { rawValue }
    }

    @State private var sheet: Sheet?
    @State private var openPast = false
    /// The day of a service logged just now, whose cost can still be added.
    @State private var servicedOn: CalendarDay?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let checks = checks(bike.telemetry, live: live)
            let good = checks.filter { $0.ok == true }.count
            let bad = checks.filter { $0.ok == false }.count
            let hasChain = bike.scooter == nil   // a scooter has a belt
            // Due, it comes first: that is what its alert opens.
            let chainDue = hasChain && bike.upkeep.care.chainCare(bike.upkeep.odo?.km) == .due
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    ScreenHeader(title: "Bike health", subtitle: "What the bike reports, and what you log.")
                    summary(good: good, bad: bad, of: checks.count, live: live, at: bike.lastFrameAt)
                    if chainDue { chain }
                    TyresCard(now: ctx.date)
                    ForEach(checks.filter { $0.id != Self.service }) { c in card(c) }
                    ServiceCard(flag: live ? bike.telemetry.value(Field.serviceDue) : nil, onLog: { sheet = .service },
                                onCost: servicedOn == nil ? nil : { sheet = .cost })
                    if hasChain, !chainDue { chain }
                    if let from = countedFrom {
                        CareNote("With the bike switched off, the distance is from the last time it was connected: \(Tyre.when(from)).")
                    }
                    if !hasChain {
                        Text("Your scooter sends nothing about its engine light, sensors or temperature, so they aren't here.")
                            .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal, Space.s4)
                    }
                    DocumentsSection()
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $openPast) { PastLubesView() }
        .sheet(item: $sheet) { s in
            let care = bike.upkeep.care, odo = bike.upkeep.odo, key = bike.bikes.active?.key
            switch s {
            case .lube: LubeSheet(old: nil, odo: odo, everyKm: care.lubeEveryKm, bikeKey: key)
            case .every: LubeEverySheet(everyKm: care.lubeEveryKm, bikeKey: key)
            case .service: ServiceSheet(odo: odo, everyKm: care.serviceEveryKm, bikeKey: key) { servicedOn = $0 }
            case .cost: ExpenseSheet(draft: ExpenseDraft(.service, paid: servicedOn ?? CalendarDay(.now), bikeKey: key), since: nil) { servicedOn = nil }
            }
        }
        // What was being logged was for the other bike.
        .onChange(of: bike.bikes.active?.key) { (sheet, servicedOn) = (nil, nil) }
    }

    private var chain: some View {
        ChainCard(onLog: { sheet = .lube }, onEvery: { sheet = .every }, onPast: { openPast = true })
    }

    /// When the bike last gave the odometer, if something is counted from it and the bike is off.
    private var countedFrom: Date? {
        let care = bike.upkeep.care
        guard bike.source != .bike, care.serviceKm != nil || (bike.scooter == nil && care.lastLube != nil) else { return nil }
        return bike.upkeep.odo?.at
    }

    private static let service = "Service"

    /// Fine, or due, by the cluster's reminder or the distance the rider logged. The demo's flag says nothing about
    /// the rider's own service, nor the rider's odometer about the demo.
    private func serviceCheck(_ flag: Int?, live: Bool) -> Check {
        let toGo = live && bike.source == .bike ? bike.upkeep.odo.flatMap { bike.upkeep.care.serviceToGoKm($0.km) } : nil
        let due = (flag ?? 0) != 0 || (toGo.map { $0 <= 0 } ?? false)
        return Check(id: Self.service, ok: due ? false : flag == nil && toGo == nil ? nil : true, value: nil, unit: "", detail: "")
    }

    private func checks(_ t: Telemetry, live: Bool) -> [Check] {
        func v(_ f: Int) -> Int? { live ? t.value(f) : nil }
        let battery = v(Field.batteryV)
        if bike.scooter != nil { return [batteryCheck(battery, engineOn: (v(Field.rpm) ?? 0) > 0), serviceCheck(nil, live: live)] }
        let mil = v(Field.mil)
        let faults = v(Field.sensorFaults)
        let temp = live ? t.engineTempC : nil
        return [
            batteryCheck(battery, engineOn: (v(Field.rpm) ?? 0) > 0),
            Check(id: "Engine light", ok: mil.map { $0 == 0 }, value: mil.map { $0 == 0 ? "Off" : "On" }, unit: "",
                  detail: mil == nil ? "No reading yet." : mil == 0 ? "The cluster reports no engine fault." : "The cluster reports the engine light on. Have the bike checked."),
            Check(id: "Sensors", ok: faults.map { $0 == 0 }, value: faults.map { $0 == 0 ? "Normal" : "Fault" }, unit: "",
                  detail: faults == nil ? "No reading yet." : faults == 0 ? "No sensor faults reported." : "The cluster reports a fault: \(SensorFaults.words(faults!))."),
            serviceCheck(v(Field.serviceDue), live: live),
            Check(id: "Temperature", ok: temp.map { $0 <= 105 }, value: temp.map(String.init), unit: "°C",
                  detail: temp == nil ? "No reading yet." : "Coolant temperature, read with a +\(EngineTemp.offset) °C offset."),
        ]
    }

    /// The same verdict as the alerts and Garage. Cranking and idling say nothing either way, so neither does this.
    private func batteryCheck(_ volts: Int?, engineOn: Bool) -> Check {
        let ok: Bool?, detail: String
        let whole = bike.scooter == nil ? "Whole volts only; " : ""
        switch volts == nil ? .unknown : bike.charge {
        case .unknown: (ok, detail) = (nil, "No reading yet.")
        case .resting: (ok, detail) = (true, "Engine off. \(whole)12 V and up is a healthy resting battery.")
        case .low: (ok, detail) = (false, "Engine off. \(whole)11 V or less is a weak battery.")
        case .running: (ok, detail) = (nil, "Under 13 V at idle or while starting says little. Above 2,000 rpm for half a minute shows whether it charges.")
        case .charging: (ok, detail) = (true, "Engine running. \(whole)13 V and up means the bike is charging.")
        case .notCharging: (ok, detail) = (false, engineOn ? "Under 13 V with the engine above 2,000 rpm: the bike isn't charging it. Have it checked."
                                           : "It wasn't charging when the engine last ran. Have it checked.")
        }
        return Check(id: "Battery", ok: ok, value: volts == nil ? nil : bike.voltsText, unit: "V", detail: detail)
    }

    private func summary(good: Int, bad: Int, of all: Int, live: Bool, at: Date?) -> some View {
        SideBySide(alignment: .center, spacing: Space.s20) {
            ZStack {
                Circle().stroke(Pal.bg2, lineWidth: 10)
                Circle().trim(from: 0, to: CGFloat(good) / CGFloat(all))
                    .stroke(bad == 0 ? Pal.volt : Pal.amber, style: StrokeStyle(lineWidth: 10, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                Text("\(good)/\(all)").font(TGFont.numM.fixed).foregroundStyle(Pal.tx1)
            }
            .frame(width: 96, height: 96)
            VStack(alignment: .leading, spacing: Space.s4) {
                Text(!live ? "No report" : bad > 0 ? "Needs a look" : good == all ? "All clear" : "Waiting")
                    .font(TGFont.titleM).foregroundStyle(Pal.tx1)
                Text(!live ? "Connect the bike, or start the demo bike, to read its health."
                     : bad == 0 && good < all ? "Some readings haven't come in, or say nothing yet."
                     : "Report from \(at?.formatted(date: .omitted, time: .shortened) ?? "now").")
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
            }
        }
        .card()
    }

    private func card(_ c: Check) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            HStack {
                Text(c.id).font(TGFont.button).foregroundStyle(Pal.tx1)
                Spacer()
                if let ok = c.ok { Chip(text: ok ? "Normal" : "Check", color: ok ? Pal.volt : Pal.amber) }
            }
            Reading(value: c.value, unit: c.unit, font: TGFont.numL)
            Text(c.detail).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
        }
        .card()
    }
}
