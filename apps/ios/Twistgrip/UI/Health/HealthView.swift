import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// What the cluster reports about the bike's health, decoded as it is. Nothing is guessed: a value the bike hasn't
/// sent shows as missing.
struct HealthView: View {
    @Environment(BikeModel.self) private var bike

    private struct Check: Identifiable {
        let id: String
        let ok: Bool?
        let value: String?
        let unit: String
        let detail: String
    }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let live = bike.isLive(at: ctx.date)
            let checks = checks(bike.telemetry, live: live)
            let good = checks.filter { $0.ok == true }.count
            let bad = checks.filter { $0.ok == false }.count
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    ScreenHeader(title: "Bike health", subtitle: "Decoded from what the cluster reports.")
                    summary(good: good, bad: bad, of: checks.count, live: live, at: bike.lastFrameAt)
                    ForEach(checks) { c in card(c) }
                    tyres(bike.telemetry, live: live)
                }
                .padding(.horizontal, Space.s20)
                .pageEnd()
            }
            .scrollIndicators(.hidden)
        }
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func checks(_ t: Telemetry, live: Bool) -> [Check] {
        func v(_ f: Int) -> Int? { live ? t.value(f) : nil }
        let battery = v(Field.batteryV)
        let mil = v(Field.mil)
        let faults = v(Field.sensorFaults)
        let service = v(Field.serviceDue)
        let temp = live ? t.engineTempC : nil
        return [
            batteryCheck(battery, engineOn: (v(Field.rpm) ?? 0) > 0),
            Check(id: "Engine light", ok: mil.map { $0 == 0 }, value: mil.map { $0 == 0 ? "Off" : "On" }, unit: "",
                  detail: mil == nil ? "No reading yet." : mil == 0 ? "The cluster reports no engine fault." : "The cluster reports the engine light on. Have the bike checked."),
            Check(id: "Sensors", ok: faults.map { $0 == 0 }, value: faults.map { $0 == 0 ? "Normal" : "Fault" }, unit: "",
                  detail: faults == nil ? "No reading yet." : faults == 0 ? "No sensor faults reported." : "The cluster reports a fault: \(SensorFaults.words(faults!))."),
            Check(id: "Service", ok: service.map { $0 == 0 }, value: service.map { $0 == 0 ? "Not due" : "Due" }, unit: "",
                  detail: service == nil ? "No reading yet." : service == 0 ? "The cluster isn't asking for a service." : "The cluster shows a service reminder."),
            Check(id: "Temperature", ok: temp.map { $0 <= 105 }, value: temp.map(String.init), unit: "°C",
                  detail: temp == nil ? "No reading yet." : "Coolant temperature, read with a +\(EngineTemp.offset) °C offset."),
        ]
    }

    /// The same verdict as the alerts and Garage. Cranking and idling say nothing either way, so neither does this.
    private func batteryCheck(_ volts: Int?, engineOn: Bool) -> Check {
        let ok: Bool?, detail: String
        switch volts == nil ? .unknown : bike.charge {
        case .unknown: (ok, detail) = (nil, "No reading yet.")
        case .resting: (ok, detail) = (true, "Engine off. Whole volts only; 12 V and up is a healthy resting battery.")
        case .low: (ok, detail) = (false, "Engine off. Whole volts only; 11 V or less is a weak battery.")
        case .running: (ok, detail) = (nil, "Under 13 V at idle or while starting says little. Above 2,000 rpm for half a minute shows whether it charges.")
        case .charging: (ok, detail) = (true, "Engine running. Whole volts only; 13 V and up means the bike is charging.")
        case .notCharging: (ok, detail) = (false, engineOn ? "Under 13 V with the engine above 2,000 rpm: the bike isn't charging it. Have it checked."
                                           : "It wasn't charging when the engine last ran. Have it checked.")
        }
        return Check(id: "Battery", ok: ok, value: volts.map(String.init), unit: "V", detail: detail)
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

    private func tyres(_ t: Telemetry, live: Bool) -> some View {
        func wheel(_ name: String, paired: Int, psi: Int, temp: Int) -> some View {
            let has = live && t[paired] == 1
            return VStack(alignment: .leading, spacing: Space.s4) {
                Text(name).labelStyle()
                Reading(value: has ? t.value(psi).map(String.init) : nil, unit: "psi", font: TGFont.numM)
                Text(has ? t.value(temp).map { "\($0) °C" } ?? "" : live && t.has(paired) ? "The bike sends none" : "No reading")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        return VStack(alignment: .leading, spacing: Space.s12) {
            Text("Tyres").font(TGFont.button).foregroundStyle(Pal.tx1)
            HStack {
                wheel("Front", paired: Field.tpmsFrontPaired, psi: Field.tpmsFrontPsi, temp: Field.tpmsFrontTempC)
                wheel("Rear", paired: Field.tpmsRearPaired, psi: Field.tpmsRearPsi, temp: Field.tpmsRearTempC)
            }
            Text("From the bike's tyre pressure sensors, where fitted.").font(TGFont.caption).foregroundStyle(Pal.tx3)
        }
        .card()
    }
}
