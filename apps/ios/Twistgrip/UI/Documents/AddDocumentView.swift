import SwiftUI
import TwistgripRides

/// Adding a paper under a bike: what it is, a copy of it, and the day it runs out. Leaving without saving keeps nothing.
struct AddDocumentView: View {
    /// The bike the page was opened for, even if another one turns on meanwhile.
    @State private var bikeKey: String
    @Environment(DocumentStore.self) private var store
    @Environment(AlertCenter.self) private var alerts
    @Environment(\.dismiss) private var dismiss
    @State private var kind: DocKind?
    @State private var name = ""
    @State private var copy: DocumentCopy?
    @State private var until: CalendarDay?
    @State private var remindDays = BikeDocument.remindSteps[0]
    @State private var saving = false
    @State private var failed = false

    init(bikeKey: String) { _bikeKey = State(initialValue: bikeKey) }

    var body: some View {
        let kind = self.kind ?? firstMissing
        let ready = BikeDocument.enough(kind, until: until, hasCopy: copy != nil)
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Add a document")
                VStack(alignment: .leading, spacing: Space.s8) {
                    Text("What is it").labelStyle()
                    FlowLayout { ForEach(DocKind.allCases, id: \.self) { choice($0, picked: $0 == kind) } }
                }
                if kind == .other {
                    VStack(alignment: .leading, spacing: Space.s8) {
                        Text("What you call it").labelStyle()
                        TextField("", text: $name, prompt: Text("Other document").foregroundStyle(Pal.tx4))
                            .font(TGFont.body).foregroundStyle(Pal.tx1)
                            .padding(Space.s12)
                            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 12))
                            .accessibilityLabel("What you call it")
                            .accessibilityIdentifier("document-name")
                    }
                }
                GroupSection(title: "The copy") {
                    if let copy {
                        ListRow(title: copy.pdf ? "PDF added" : "Photo added", detail: "Saved with the document", systemImage: "checkmark") {
                            Button("Remove") { self.copy = nil }.font(TGFont.button).foregroundStyle(Pal.volt).frame(minHeight: 44)
                        }
                        RowDivider()
                    }
                    CopyRows { copy = $0 }
                }
                GroupSection(title: "When it runs out") {
                    RunsOutRows(until: until, remindDays: remindDays, needsDate: kind.needsDate, onUntil: { until = $0 }, onRemind: { remindDays = $0 })
                }
                VStack(alignment: .leading, spacing: Space.s12) {
                    Button("Save") { save(kind) }
                        .buttonStyle(PrimaryButtonStyle())
                        .disabled(!ready || saving)
                        .opacity(ready && !saving ? 1 : 0.5)
                        .accessibilityIdentifier("document-save")
                    if failed {
                        Text("Couldn't save it. Check that the phone has space left, then try again.").font(TGFont.bodyS).foregroundStyle(Pal.amber)
                    } else if !ready {
                        Text(kind.needsDate ? "Set the date it runs out to save it. A copy is optional." : "Add a copy or a date to save it.")
                            .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if self.kind == nil { self.kind = firstMissing } }
    }

    /// Starts on one they haven't added yet.
    private var firstMissing: DocKind {
        let have = Set(store.all.under(bikeKey, today: CalendarDay(.now)).map(\.kind))
        return DocKind.allCases.first { !have.contains($0) } ?? .other
    }

    private func choice(_ k: DocKind, picked: Bool) -> some View {
        Button { kind = k } label: {
            Text(k.label).font(TGFont.bodyS).foregroundStyle(picked ? Pal.inkOnFill : Pal.tx1)
                .padding(.horizontal, Space.s16).padding(.vertical, Space.s8).frame(minHeight: 44)
                .background(picked ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityIdentifier("document-kind-\(k.rawValue)")
    }

    @MainActor private func save(_ kind: DocKind) {
        (saving, failed) = (true, false)
        let d = BikeDocument(kind: kind, name: name, bikeKey: bikeKey, until: until, remindDays: remindDays)
        Task { @MainActor in
            do {
                try await store.add(d, copy: copy)
            } catch {
                (saving, failed) = (false, true)
                return
            }
            // A refusal still keeps it; the list then says that its reminder can't show.
            if store.reminds(d), !LaunchArgs.has("-uiPreview") {
                await alerts.askForNotifications()
                store.schedule()
            }
            dismiss()
        }
    }
}
