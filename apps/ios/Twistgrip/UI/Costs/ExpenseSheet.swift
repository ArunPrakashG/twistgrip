import SwiftData
import SwiftUI
import TwistgripRides

/// What the expense sheet opens with: one to add, or one saved before.
struct ExpenseDraft: Identifiable {
    let id = UUID()
    let spend: Spend
    let bikeKey: String?
    let saved: Expense?

    init(_ kind: ExpenseKind = .service, paid: CalendarDay = CalendarDay(.now), bikeKey: String?) {
        spend = Spend(kind: kind, rupees: 0, paid: paid)
        self.bikeKey = bikeKey
        saved = nil
    }

    init(_ e: Expense) { spend = e.spend; bikeKey = e.bikeKey; saved = e }
}

/// One expense to add, or to change or delete when it has been saved before.
struct ExpenseSheet: View {
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    private let draft: ExpenseDraft
    /// Where the bike's figure starts.
    private let since: CalendarDay?
    private let onSaved: () -> Void
    @State private var kind: ExpenseKind
    @State private var amount: String
    @State private var paid: Date
    /// Nil until the rider picks one: the cover starts the day it was paid.
    @State private var starts: Date?
    @State private var months: String
    @State private var note: String
    @State private var confirmDelete = false

    private static let most = 9_999_999.0
    private static let monthRange = 1...60

    init(draft: ExpenseDraft, since: CalendarDay?, onSaved: @escaping () -> Void = {}) {
        let s = draft.spend
        self.draft = draft
        self.since = since
        self.onSaved = onSaved
        _kind = State(initialValue: s.kind)
        _amount = State(initialValue: s.rupees > 0 ? String(format: s.rupees.truncatingRemainder(dividingBy: 1) == 0 ? "%.0f" : "%.2f", s.rupees) : "")
        _paid = State(initialValue: s.paid.at(hour: 12))
        _starts = State(initialValue: s.starts?.at(hour: 12))
        _months = State(initialValue: String(s.months ?? Spend.usualMonths))
        _note = State(initialValue: s.note ?? "")
    }

    /// What Save would keep, or nil while something is missing.
    private var typed: Spend? {
        guard let rupees = Double(amount.replacingOccurrences(of: ",", with: ".")), rupees > 0, rupees <= Self.most else { return nil }
        let covers = Int(months).flatMap { Self.monthRange.contains($0) ? $0 : nil }, words = note.trimmingCharacters(in: .whitespacesAndNewlines)
        if kind == .insurance, covers == nil { return nil }
        return Spend(kind: kind, rupees: rupees, paid: CalendarDay(paid), starts: kind == .insurance ? CalendarDay(starts ?? paid) : nil,
                     months: kind == .insurance ? covers : nil, note: words.isEmpty ? nil : words)
    }

    var body: some View {
        let typed = self.typed
        CareSheet(title: draft.saved == nil ? "Add an expense" : "Change an expense", tall: kind == .insurance || draft.saved != nil) {
            FlowLayout { ForEach(ExpenseKind.allCases, id: \.self) { choice($0) } }
            CareField(label: "Amount") {
                HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                    Text("₹").font(TGFont.numM).foregroundStyle(Pal.tx1).accessibilityHidden(true)
                    entry($amount, "–", name: "Amount in rupees", id: "expense-amount", font: TGFont.numM, keyboard: .decimalPad) { t in
                        String(t.filter { ("0"..."9").contains($0) || $0 == "." || $0 == "," }.prefix(10))
                    }
                }
            }
            CareField(label: kind == .insurance ? "Paid on" : "Date") {
                DatePicker(kind == .insurance ? "Paid on" : "Date", selection: $paid, in: ...Date.now, displayedComponents: .date)
                    .labelsHidden().tint(Pal.volt).accessibilityIdentifier("expense-date")
            }
            if kind == .insurance {
                CareField(label: "Starts") {
                    DatePicker("Starts", selection: Binding(get: { starts ?? paid }, set: { starts = $0 }), displayedComponents: .date)
                        .labelsHidden().tint(Pal.volt).accessibilityIdentifier("expense-starts")
                }
                CareField(label: "Covers") {
                    HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
                        entry($months, "12", name: "Months covered", id: "expense-months", font: TGFont.numM, keyboard: .numberPad) { t in
                            String(t.filter { ("0"..."9").contains($0) }.prefix(2))
                        }
                        Text(months == "1" ? "month" : "months").font(TGFont.bodyS).foregroundStyle(Pal.tx3).accessibilityHidden(true)
                    }
                }
            }
            CareField(label: "Note, if you want one") {
                entry($note, "Add a note", name: "Note", id: "expense-note", font: TGFont.body, keyboard: .default) { String($0.prefix(60)) }
            }
            Button("Save") {
                if let typed { keep(typed) }
            }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(typed == nil)
            .opacity(typed == nil ? 0.4 : 1)
            .accessibilityIdentifier("expense-save")
            if let typed, typed.kind == .insurance { CareNote(spread(typed)) }
            if draft.saved != nil {
                Button("Delete expense", role: .destructive) { confirmDelete = true }
                    .font(TGFont.button).foregroundStyle(Pal.red)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .accessibilityIdentifier("expense-delete")
                    .confirmationDialog("Delete this expense?", isPresented: $confirmDelete, titleVisibility: .visible) {
                        Button("Delete expense", role: .destructive, action: delete)
                    }
            }
        }
    }

    private func spread(_ s: Spend) -> String {
        let used = s.counted(since: since, today: CalendarDay(.now))
        return "A year's insurance on one day would make every kilometre look dear. Only the part used so far counts: "
            + "\(used.days ?? 0) of \(used.ofDays ?? 0) days, \(Fmt.money(used.rupees)). Every other type counts in full on its date."
    }

    private func choice(_ k: ExpenseKind) -> some View {
        let picked = k == kind
        return Button { kind = k } label: {
            Text(k.label).font(TGFont.bodyS).foregroundStyle(picked ? Pal.inkOnFill : Pal.tx1)
                .padding(.horizontal, Space.s16).padding(.vertical, Space.s8).frame(minHeight: 44)
                .background(picked ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityIdentifier("expense-kind-\(k.rawValue)")
    }

    private func entry(_ text: Binding<String>, _ empty: String, name: String, id: String, font: TGType, keyboard: UIKeyboardType,
                       keep: @escaping (String) -> String) -> some View {
        TextField("", text: text, prompt: Text(empty).foregroundStyle(Pal.tx4))
            .keyboardType(keyboard)
            .font(font).monospacedDigit().foregroundStyle(Pal.tx1).tint(Pal.volt)
            .accessibilityLabel(name)
            .accessibilityIdentifier(id)
            .onChange(of: text.wrappedValue) { _, t in
                let kept = keep(t)
                if kept != t { text.wrappedValue = kept }
            }
    }

    private func keep(_ s: Spend) {
        if let e = draft.saved { e.set(s) } else { context.insert(Expense(s, bikeKey: draft.bikeKey)) }
        try? context.save()
        onSaved()
        dismiss()
    }

    private func delete() {
        if let e = draft.saved { context.delete(e) }
        try? context.save()
        dismiss()
    }
}
