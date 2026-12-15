import SwiftUI
import TwistgripProtocol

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
            let known = checks.filter { $0.ok != nil }
            let good = known.filter { $0.ok == true }.count
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s20) {
                    ScreenHeader(title: "Bike health", subtitle: "Decoded from what the cluster reports.")
                    summary(good: good, known: known.count, live: live, at: bike.lastFrameAt)
                    ForEach(checks) { c in card(c) }
                    tyres(bike.telemetry, live: live)
                }
                .padding(.horizontal, Space.s20)
                .padding(.bottom, Space.s24)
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
        let running = (v(Field.rpm) ?? 0) > 0
        let mil = v(Field.mil)
        let faults = v(Field.sensorFaults)
        let service = v(Field.serviceDue)
        let temp = live ? t.engineTempC : nil
        return [
            Check(id: "Battery", ok: battery.map { running ? $0 >= 13 : $0 >= 12 }, value: battery.map(String.init), unit: "V",
                  detail: battery == nil ? "No reading yet." :
                    running ? "Engine running. Whole volts only; 13 V and up means the bike is charging."
                            : "Engine off. Whole volts only; 12 V and up is a healthy resting battery."),
            Check(id: "Engine light", ok: mil.map { $0 == 0 }, value: mil.map { $0 == 0 ? "Off" : "On" }, unit: "",
                  detail: mil == nil ? "No reading yet." : mil == 0 ? "The cluster reports no engine fault." : "The cluster reports the engine light on. Have the bike checked."),
            Check(id: "Sensors", ok: faults.map { $0 == 0 }, value: faults.map { $0 == 0 ? "Normal" : "Fault" }, unit: "",
                  detail: faults == nil ? "No reading yet." : faults == 0 ? "No sensor faults reported." : "The cluster flags a sensor fault (code \(faults!))."),
            Check(id: "Service", ok: service.map { $0 == 0 }, value: service.map { $0 == 0 ? "Not due" : "Due" }, unit: "",
                  detail: service == nil ? "No reading yet." : service == 0 ? "The cluster isn't asking for a service." : "The cluster shows a service reminder."),
            Check(id: "Temperature", ok: temp.map { $0 < 110 }, value: temp.map(String.init), unit: "°C",
                  detail: temp == nil ? "No reading yet." : "Coolant temperature, read with a +\(EngineTemp.offset) °C offset."),
        ]
    }

    private func summary(good: Int, known: Int, live: Bool, at: Date?) -> some View {
        HStack(spacing: Space.s20) {
            ZStack {
                Circle().stroke(Pal.bg2, lineWidth: 10)
                Circle().trim(from: 0, to: known == 0 ? 0 : CGFloat(good) / 5)
                    .stroke(good == known && known > 0 ? Pal.volt : Pal.amber, style: StrokeStyle(lineWidth: 10, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                Text("\(good)/5").font(TGFont.numM).foregroundStyle(Pal.tx1)
            }
            .frame(width: 96, height: 96)
            VStack(alignment: .leading, spacing: Space.s4) {
                Text(!live ? "No report" : good == known ? "All clear" : "Needs a look")
                    .font(TGFont.titleM).foregroundStyle(Pal.tx1)
                Text(!live ? "Connect the bike, or start the demo bike, to read its health."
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
                Text(has ? t.value(temp).map { "\($0) °C" } ?? "" : live && t.has(paired) ? "No sensor" : "No reading")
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
