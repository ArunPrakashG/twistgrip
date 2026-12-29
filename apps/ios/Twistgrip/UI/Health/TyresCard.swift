import SwiftUI
import TwistgripProtocol
import TwistgripRides

/// Both tyres' pressure and temperature: live, or the last the bike gave with when that was. Nothing at all for a
/// model that never sends them, and nothing before there is a bike. Mirrors `TyresCard.kt`.
struct TyresCard: View {
    @Environment(BikeModel.self) private var bike
    @AppStorage(AlertPrefs.tyreLowPsi) private var alertPsi = AlertSettings().tyreLowPsi
    @AppStorage(AlertPrefs.tyre) private var alertOn = true
    let now: Date

    var body: some View {
        let front = bike.tyre(rear: false, at: now), rear = bike.tyre(rear: true, at: now)
        let none = front == nil && rear == nil
        if !none || (bike.profile.frames == .apache && (bike.source != .none || bike.hasPairedBike)) {
            let live = front?.live == true || rear?.live == true
            VStack(alignment: .leading, spacing: Space.s12) {
                SideBySide(alignment: .center) {
                    Text(title(front, rear, live: live)).font(TGFont.button).foregroundStyle(Pal.tx1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityAddTraits(.isHeader)
                    Chip(text: none ? "Not sent" : live ? "Live" : Tyre.when([front, rear].compactMap { $0?.at }.max() ?? now),
                         color: live ? Pal.volt : Pal.tx3)
                }
                if none {
                    note("Your bike hasn't sent a tyre pressure. If it has tyre sensors, ride a little: they can sleep until the wheels turn.")
                } else {
                    SideBySide(spacing: Space.s8) {
                        wheel("Front", front, live: live)
                        wheel("Rear", rear, live: live)
                    }
                    if !live { note("From when the bike was last on. Tyres read a few psi higher after a ride.") }
                    Rectangle().fill(Pal.hairline).frame(height: 1)
                    NavigationLink { AlertSettingsView() } label: { level }.buttonStyle(.plain)
                }
            }
            .card()
        }
    }

    private func title(_ front: Tyre?, _ rear: Tyre?, live: Bool) -> String {
        switch (front?.low(alertPsi), rear?.low(alertPsi)) {
        case (nil, nil): return "No reading yet"
        case (true, true): return "Both tyres are low"
        case (true, _): return "Front tyre is low"
        case (_, true): return "Rear tyre is low"
        case _ where !live: return "Last reading"
        case (nil, _): return "Rear tyre is fine"
        case (_, nil): return "Front tyre is fine"
        default: return "Both tyres fine"
        }
    }

    private func note(_ s: String) -> some View {
        Text(s).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
    }

    private var level: some View {
        HStack(spacing: Space.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Warn me below").font(TGFont.button).foregroundStyle(Pal.tx1)
                Text(alertOn ? "Set in Alerts" : "The alert is off in Alerts").font(TGFont.caption).foregroundStyle(Pal.tx3)
            }
            Spacer(minLength: 0)
            Text("\(alertPsi) psi").font(TGFont.button).monospacedDigit().foregroundStyle(Pal.tx1)
            Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    /// One wheel's tile. Beside a live one, a reading from before says when it's from.
    private func wheel(_ name: String, _ t: Tyre?, live: Bool) -> some View {
        let low = t?.low(alertPsi) == true
        let under = [t?.tempC.map { "\($0)\u{00A0}°C" }, low ? "under\u{00A0}\(alertPsi)" : nil,
                     t.flatMap { live && !$0.live ? Tyre.when($0.at) : nil }].compactMap { $0 }.joined(separator: " · ")
        return VStack(alignment: .leading, spacing: Space.s4) {
            Text(name).labelStyle()
            Reading(value: t.map { String($0.psi) }, unit: "psi", font: TGFont.numL,
                    color: low ? Pal.amber : t?.live == true ? Pal.tx1 : Pal.tx3)
            Text(under.isEmpty ? (t == nil ? "No reading" : " ") : under).font(TGFont.caption).foregroundStyle(Pal.tx3)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(Space.s12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Pal.bg0, in: RoundedRectangle(cornerRadius: Space.card))
        .overlay(RoundedRectangle(cornerRadius: Space.card).stroke(Pal.bg3))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(t.map { "\(name) tyre, \($0.psi) psi\(low ? ", low" : "")\(under.isEmpty ? "" : ", \(under)")" }
                            ?? "\(name) tyre, no reading")
    }
}
