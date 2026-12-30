import SwiftUI
import TwistgripRides

/// How far to the next chain lube, a button for having done it, and the distance between them. Mirrors
/// `ChainCard.kt`. The page holds the sheets, because this card moves on it once the lube is due.
struct ChainCard: View {
    @Environment(BikeModel.self) private var bike
    @AppStorage(AlertPrefs.service) private var alertOn = true
    let onLog: () -> Void
    let onEvery: () -> Void
    let onPast: () -> Void

    var body: some View {
        let care = bike.upkeep.care, odo = bike.upkeep.odo?.km
        let toGo = odo.flatMap(care.lubeToGoKm), state = care.chainCare(odo), due = state == .due
        VStack(alignment: .leading, spacing: Space.s12) {
            CareTitle(title: "Chain", chip: care.lastLube == nil ? (text: "Not set", color: Pal.tx3) : CareTitle.chip(state))
            if let last = care.lastLube {
                if let toGo {
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        Text(Fmt.int(Int(abs(toGo).rounded())) ?? "–").font(TGFont.numL).monospacedDigit().foregroundStyle(due ? Pal.amber : Pal.tx1)
                        Text("km \(due ? "past the lube" : "to the next lube")").font(TGFont.body).foregroundStyle(Pal.tx2)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("chain-to-go")
                    CareBar(done: 1 - toGo / Double(care.lubeEveryKm), color: due ? Pal.amber : Pal.volt, height: 14)
                    HStack(spacing: Space.s12) {
                        Text("\(Upkeep.km(care.sinceLubeKm(odo ?? last.km) ?? 0)) since \(CareDay.words(last.at))")
                        Spacer(minLength: 0)
                        Text(Upkeep.km(Double(care.lubeEveryKm)))
                    }
                    .font(TGFont.caption).monospacedDigit().foregroundStyle(Pal.tx3)
                } else {
                    Text("Next at \(Upkeep.km(last.km + Double(care.lubeEveryKm)))").font(TGFont.numM).monospacedDigit().foregroundStyle(Pal.tx1)
                        .accessibilityIdentifier("chain-to-go")
                }
            } else {
                Text("Log the next time you lube the chain, and Twistgrip counts the distance and tells you when it's time again.")
                    .font(TGFont.body).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            }
            Button("Lubed it", action: onLog).buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("chain-log")
            Button(action: onEvery) {
                ListRow(title: "Lube every", detail: alertOn ? "You get an alert when this is up" : "Service alerts are off, so nothing will tell you") {
                    Text(Upkeep.km(Double(care.lubeEveryKm))).font(TGFont.button).monospacedDigit().foregroundStyle(Pal.tx1)
                    Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("chain-every")
            if care.lastLube != nil {
                Rectangle().fill(Pal.hairline).frame(height: 1)
                Button(action: onPast) {
                    ListRow(title: "Past lubes", detail: care.onTime ?? "1 logged") {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("chain-past")
            }
        }
        .card()
    }
}

/// Every lube logged, with how far each came after the one before it.
struct PastLubesView: View {
    @Environment(BikeModel.self) private var bike
    @State private var changing: Lube?

    var body: some View {
        let care = bike.upkeep.care, lubes = care.lubes
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Past lubes", subtitle: subtitle(care))
                if !lubes.isEmpty {
                    VStack(spacing: 0) {
                        ForEach(Array(lubes.enumerated()), id: \.element) { i, l in
                            if i > 0 { Rectangle().fill(Pal.hairline).frame(height: 1) }
                            row(l, gap: i + 1 < lubes.count ? l.km - lubes[i + 1].km : nil, care: care)
                                .accessibilityIdentifier("lube-\(i)")
                        }
                    }
                    .padding(.vertical, -Space.s8)
                    .card()
                    CareNote("Tap one to change or remove it.")
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $changing) { l in
            LubeSheet(old: l, odo: bike.upkeep.odo, everyKm: care.lubeEveryKm, bikeKey: bike.bikes.active?.key)
        }
        // These were the other bike's.
        .onChange(of: bike.bikes.active?.key) { changing = nil }
    }

    private func subtitle(_ care: Upkeep) -> String {
        guard let first = care.lubes.last else { return "None logged yet." }
        let gaps = care.gaps
        if gaps.isEmpty { return "One so far. The next one gives a distance between them." }
        return "Every \(Upkeep.km(gaps.reduce(0, +) / Double(gaps.count))) on average since \(CareDay.words(first.at))."
    }

    private func row(_ l: Lube, gap: Double?, care: Upkeep) -> some View {
        let late = gap.map(care.isLate) == true
        return Button { changing = l } label: {
            ListRow(title: CareDay.title(l.at), detail: Upkeep.km(l.km)) {
                if let gap {
                    Reading(value: Fmt.int(Int(gap.rounded())), unit: "km", font: TGFont.numS, color: late ? Pal.amber : nil)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(Upkeep.km(gap)) after the one before\(late ? ", late" : "")")
                } else {
                    Text("First one").font(TGFont.caption).foregroundStyle(Pal.tx3)
                }
            }
            .padding(.vertical, Space.s8)
        }
        .buttonStyle(.plain)
        .accessibilityHint("Change or remove")
    }
}

/// One lube to log, or `old` to change or remove. The distance between lubes is kept as the sheet closes, however it
/// closes, so half a typed number is never counted with.
struct LubeSheet: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    private let old: Lube?
    /// The odometer as the bike last gave it when the sheet opened.
    private let known: UpkeepStore.Odometer?
    private let everyKm: Int
    private let bikeKey: String?
    @State private var at: Date
    @State private var typed: OdoText
    @State private var every: Int?
    @State private var confirmRemove = false

    init(old: Lube?, odo: UpkeepStore.Odometer?, everyKm: Int, bikeKey: String?) {
        self.old = old
        known = odo
        self.everyKm = everyKm
        self.bikeKey = bikeKey
        _at = State(initialValue: old?.at ?? .now)
        _typed = State(initialValue: OdoText(old?.km ?? odo?.km))
        _every = State(initialValue: everyKm)
    }

    /// Another bike took over while the sheet was open: nothing here is about it.
    private var mine: Bool { bike.bikes.active?.key == bikeKey }

    var body: some View {
        CareSheet(title: old == nil ? "Log a chain lube" : "Change a lube") {
            DateField(at: $at)
            OdoField(typed: $typed, known: known, changing: old != nil, id: "lube-odo")
            Button("Save") {
                if let km = typed.km, mine { bike.upkeep.log(Lube(at: at, km: km), replacing: old) }
                dismiss()
            }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(typed.km == nil)
            .opacity(typed.km == nil ? 0.4 : 1)
            .accessibilityIdentifier("lube-save")
            if let old {
                Button("Remove this lube") { confirmRemove = true }
                    .buttonStyle(SecondaryButtonStyle(color: Pal.red))
                    .accessibilityIdentifier("lube-remove")
                    .confirmationDialog("Remove this lube?", isPresented: $confirmRemove, titleVisibility: .visible) {
                        Button("Remove", role: .destructive) {
                            if mine { bike.upkeep.remove(old) }
                            dismiss()
                        }
                    } message: {
                        Text("The distances and the reminder are counted again without it.")
                    }
            } else {
                Text("Lube every").labelStyle().padding(.top, Space.s8)
                EveryChoice(everyKm: everyKm, pick: $every)
            }
        }
        .onDisappear { if let every, mine { bike.upkeep.setLubeEvery(every) } }
    }
}

/// Only the distance between lubes.
struct LubeEverySheet: View {
    @Environment(BikeModel.self) private var bike
    @Environment(\.dismiss) private var dismiss
    let everyKm: Int
    let bikeKey: String?
    @State private var every: Int?

    init(everyKm: Int, bikeKey: String?) {
        self.everyKm = everyKm
        self.bikeKey = bikeKey
        _every = State(initialValue: everyKm)
    }

    var body: some View {
        CareSheet(title: "Lube every") {
            EveryChoice(everyKm: everyKm, pick: $every)
            Button("Done") { dismiss() }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(every == nil)
                .opacity(every == nil ? 0.4 : 1)
                .accessibilityIdentifier("every-done")
        }
        .onDisappear { if let every, bike.bikes.active?.key == bikeKey { bike.upkeep.setLubeEvery(every) } }
    }
}

/// The usual distances and one of the rider's own. `pick` is nil while what is typed isn't one to use.
private struct EveryChoice: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    @Binding var pick: Int?
    /// 0 is the rider's own.
    @State private var step: Int
    @State private var own: String

    init(everyKm: Int, pick: Binding<Int?>) {
        _pick = pick
        let usual = Upkeep.lubeSteps.contains(everyKm)
        _step = State(initialValue: usual ? everyKm : 0)
        _own = State(initialValue: usual ? "" : String(everyKm))
    }

    private var ownKm: Int? { Int(own).flatMap { Upkeep.lubeRange.contains($0) ? $0 : nil } }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: Space.s8), count: large ? 2 : 3), spacing: Space.s8) {
                ForEach(Upkeep.lubeSteps + [0], id: \.self, content: choice)
            }
            if step == 0 {
                CareField(label: "Your own distance") {
                    DigitsField(text: $own, digits: 4, name: "Distance between lubes in kilometres", id: "every-own")
                }
                if !own.isEmpty, ownKm == nil {
                    CareNote("Between \(Upkeep.km(Double(Upkeep.lubeRange.lowerBound))) and \(Upkeep.km(Double(Upkeep.lubeRange.upperBound))).")
                }
            }
            CareNote("Your bike's handbook has the distance for your chain. Rain, dust and washing call for one sooner.")
        }
        .onChange(of: own) { if step == 0 { pick = ownKm } }
    }

    private func choice(_ n: Int) -> some View {
        let picked = n == step
        return Button {
            step = n
            pick = n == 0 ? ownKm : n
        } label: {
            Text(n == 0 ? "Other" : Upkeep.km(Double(n))).font(TGFont.button).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.7)
                .foregroundStyle(picked ? Pal.inkOnFill : Pal.tx1)
                .padding(.horizontal, Space.s4)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(picked ? Pal.volt : Pal.bg2, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityIdentifier(n == 0 ? "every-other" : "every-\(n)")
    }
}
