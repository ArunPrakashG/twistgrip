import SwiftData
import SwiftUI

/// What the cost sheet opens with: one to add, or one saved before.
struct TripCostDraft: Identifiable {
    let id = UUID()
    var saved: TripCost?
    init(_ saved: TripCost? = nil) { self.saved = saved }
}

/// One cost of a trip to add, or to change or delete when it has been saved before.
struct TripCostSheet: View {
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    private let trip: LongTrip
    private let saved: TripCost?
    @State private var kind: TripCostKind
    @State private var amount: String
    @State private var note: String
    @State private var confirmDelete = false

    private static let most = 9_999_999.0

    init(trip: LongTrip, draft: TripCostDraft) {
        let c = draft.saved
        self.trip = trip
        saved = c
        _kind = State(initialValue: c?.what ?? .stay)
        _amount = State(initialValue: c.map { String(format: $0.rupees.truncatingRemainder(dividingBy: 1) == 0 ? "%.0f" : "%.2f", $0.rupees) } ?? "")
        _note = State(initialValue: c?.note ?? "")
    }

    var body: some View {
        let rupees = Double(amount.replacingOccurrences(of: ",", with: ".")).flatMap { $0 > 0 && $0 <= Self.most ? $0 : nil }
        CareSheet(title: saved == nil ? "Add a cost" : "Change a cost", tall: saved != nil) {
            FlowLayout {
                ForEach(TripCostKind.allCases, id: \.self) { k in
                    PickChip(text: Text(k.label), picked: k == kind) { kind = k }.accessibilityIdentifier("trip-cost-kind-\(k.rawValue)")
                }
            }
            CareField(label: "Amount") {
                HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                    Text("₹").font(TGFont.numM).foregroundStyle(Pal.tx1).accessibilityHidden(true)
                    EntryField(text: $amount, empty: "–", name: "Amount in rupees", id: "trip-cost-amount", font: TGFont.numM, keyboard: .decimalPad, keep: EntryField.amount(10))
                }
            }
            CareField(label: "Note, if you want one") {
                EntryField(text: $note, empty: "2 nights", name: "Note", id: "trip-cost-note", font: TGFont.body, keyboard: .default) { String($0.prefix(60)) }
            }
            Button("Save") { if let rupees { keep(rupees) } }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(rupees == nil)
                .opacity(rupees == nil ? 0.4 : 1)
                .accessibilityIdentifier("trip-cost-save")
            if saved != nil {
                Button("Delete cost", role: .destructive) { confirmDelete = true }
                    .font(TGFont.button).foregroundStyle(Pal.red)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityIdentifier("trip-cost-delete")
                    .confirmationDialog("Delete this cost?", isPresented: $confirmDelete, titleVisibility: .visible) {
                        Button("Delete cost", role: .destructive, action: delete)
                    }
            }
        }
    }

    private func keep(_ rupees: Double) {
        let words = note.trimmingCharacters(in: .whitespacesAndNewlines), said = words.isEmpty ? nil : words
        if let c = saved {
            c.kind = kind.rawValue
            c.rupees = rupees
            c.note = said
        } else {
            trip.costs.append(TripCost(kind, rupees: rupees, note: said))
        }
        try? context.save()
        dismiss()
    }

    private func delete() {
        if let c = saved { context.delete(c) }
        try? context.save()
        dismiss()
    }
}
