import SwiftUI
import TwistgripRides

/// How the bike was stopped, and the speed that costs the least.
extension InsightsView {
    func stopping(_ d: Insights) -> some View {
        section("Stopping", note: "Worked out from speed once a second, so good to a metre or two. Hard is 0.5\u{00A0}g and over, panic 0.7. A hard stop on dry tarmac takes about 0.8\u{00A0}g.") {
            let hard = d.hardStops.filter { $0.level >= .hard }
            if d.hardStops.isEmpty {
                missing("No firm stops this month.")
            } else {
                ForEach(BrakeLevel.allCases, id: \.self) { level in
                    row("\(level.label) stops", "\(d.hardStops.count { $0.level == level })")
                }
                if let h = hard.max(by: { $0.peakG < $1.peakG }) {
                    row("Hardest", String(format: "%.2f\u{00A0}g", h.peakG) + " from \(h.fromKmh)\u{00A0}km/h")
                }
            }
            if let grip = d.rider?.grip { row("Grip used in hard stops", "\(grip)%") }
            let bands = Self.stopBands(d.stops)
            if !bands.isEmpty {
                Text("Typical distance to a standstill").labelStyle().padding(.top, Space.s4)
                ForEach(bands, id: \.label) { b in
                    VStack(alignment: .leading, spacing: 2) {
                        row("From \(b.label)", "\(b.typicalM)\u{00A0}m")
                        Text("\(b.count) \(b.count == 1 ? "stop" : "stops"), a hard one needs \(b.idealM)\u{00A0}m").font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }

    /// The middle stop of each band of speeds the brake went on at.
    private static func stopBands(_ stops: [Stop]) -> [(label: String, count: Int, typicalM: Int, idealM: Int)] {
        [(30...49, "30–50\u{00A0}km/h"), (50...69, "50–70\u{00A0}km/h"), (70...400, "70\u{00A0}km/h and over")].compactMap { range, label in
            let xs = stops.filter { range.contains($0.fromKmh) }.sorted { $0.distanceM < $1.distanceM }
            guard !xs.isEmpty else { return nil }
            let mid = xs[xs.count / 2]
            return (label, xs.count, Int(mid.distanceM.rounded()), Int(mid.idealM.rounded()))
        }
    }

    @ViewBuilder func economy(_ d: Insights, fuelPrice: Double) -> some View {
        if let sweet = d.sweet, let top = d.econBands.map(\.kmPerLitre).max() {
            let n = d.econBands.reduce(0) { $0 + $1.stretches }
            section("Economy speed", note: "From \(n) stretches where the fuel gauge stepped down, grouped by average speed. It sharpens with every ride.") {
                VStack(alignment: .leading, spacing: Space.s4) {
                    Reading(value: "\(sweet.fromKmh)–\(sweet.fromKmh + 10)", unit: "km/h", font: TGFont.numM)
                    Text(fuelPrice > 0 ? "The cheapest speed to ride, at about ₹\(String(format: "%.2f", fuelPrice / sweet.kmPerLitre)) a km." : "The cheapest speed to ride.")
                        .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                }
                ForEach(d.econBands, id: \.fromKmh) { b in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("\(b.fromKmh)–\(b.fromKmh + 10)\u{00A0}km/h").font(TGFont.caption).foregroundStyle(Pal.tx2)
                            Spacer()
                            Text("\(Fmt.km(b.kmPerLitre))\u{00A0}km/L").font(TGFont.label).foregroundStyle(Pal.tx3).monospacedDigit()
                        }
                        bar(b.kmPerLitre / top, b == sweet ? Pal.volt : Pal.bg4)
                    }
                }
            }
        }
    }
}
