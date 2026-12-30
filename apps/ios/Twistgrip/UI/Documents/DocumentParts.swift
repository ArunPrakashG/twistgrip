import PhotosUI
import SwiftUI
import TwistgripRides
import UniformTypeIdentifiers

/// The two ways to bring in a copy: the photo library, or a photo or PDF in Files. What went wrong shows under them.
struct CopyRows: View {
    let onCopy: (DocumentCopy) -> Void
    @State private var pick: PhotosPickerItem?
    @State private var choosing = false
    @State private var working = false
    @State private var trouble: String?

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            PhotosPicker(selection: $pick, matching: .images) {
                ListRow(title: "Choose a photo", detail: "From Photos", systemImage: "photo") { chevron }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("document-photo")
            RowDivider()
            Button { choosing = true } label: {
                ListRow(title: "Choose a PDF or photo", detail: "From Files", systemImage: "folder") { chevron }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("document-pick")
            if working {
                HStack(spacing: Space.s8) {
                    ProgressView().controlSize(.small).tint(Pal.tx2)
                    Text("Reading it…").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                }
            }
            if let trouble { Text(trouble).font(TGFont.bodyS).foregroundStyle(Pal.amber).accessibilityIdentifier("document-problem") }
        }
        .disabled(working)
        .onChange(of: pick) { _, item in
            guard let item else { return }
            pick = nil
            take { try await item.loadTransferable(type: Data.self) }
        }
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.pdf, .image]) { picked in
            switch picked {
            case .success(let url): take { try DocumentCopy.read(url) }
            case .failure: trouble = DocumentCopy.Refused.unreadable.text
            }
        }
    }

    private var chevron: some View { Image(systemName: "chevron.right").foregroundStyle(Pal.tx3) }

    @MainActor private func take(_ read: @escaping @Sendable () async throws -> Data?) {
        (working, trouble) = (true, nil)
        Task { @MainActor in
            do {
                let copy = try await Task.detached(priority: .userInitiated) {
                    guard let d = try await read() else { throw DocumentCopy.Refused.unreadable }
                    return try DocumentCopy(d)
                }.value
                onCopy(copy)
            } catch {
                trouble = (error as? DocumentCopy.Refused ?? .unreadable).text
            }
            working = false
        }
    }
}

/// The day it runs out, and how long before it to be reminded.
struct RunsOutRows: View {
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large
    let until: CalendarDay?
    let remindDays: Int
    let needsDate: Bool
    /// When the next reminder shows, once the document is kept.
    var next: String? = nil
    let onUntil: (CalendarDay?) -> Void
    let onRemind: (Int) -> Void
    @State private var picking = false

    var body: some View {
        Button { picking = true } label: {
            ListRow(title: "Valid until") {
                Text(until?.text ?? "Set a date").font(TGFont.button).monospacedDigit().foregroundStyle(until == nil ? Pal.volt : Pal.tx1)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("document-until")
        .sheet(isPresented: $picking) { UntilSheet(until: until, canClear: !needsDate && until != nil, onSet: onUntil) }
        if needsDate || until != nil {
            RowDivider()
            if large {
                VStack(alignment: .leading, spacing: 0) {
                    ListRow(title: "Remind me", detail: next) { EmptyView() }
                    when.padding(.leading, -12) // the picker's own margin
                }
            } else {
                ListRow(title: "Remind me", detail: next) { when }
            }
        }
    }

    private var when: some View {
        Picker("Remind me", selection: Binding(get: { remindDays }, set: onRemind)) {
            ForEach(BikeDocument.remindSteps, id: \.self) { Text($0 == 0 ? "Off" : "\($0) days before").tag($0) }
        }
        .pickerStyle(.menu).labelsHidden().tint(remindDays == 0 ? Pal.tx3 : Pal.tx1).fixedSize()
        .accessibilityIdentifier("document-remind")
    }
}

private struct UntilSheet: View {
    let canClear: Bool
    let onSet: (CalendarDay?) -> Void
    @State private var date: Date
    @Environment(\.dismiss) private var dismiss

    init(until: CalendarDay?, canClear: Bool, onSet: @escaping (CalendarDay?) -> Void) {
        self.canClear = canClear
        self.onSet = onSet
        _date = State(initialValue: until?.at(hour: 12) ?? .now)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s12) {
                Text("Valid until \(CalendarDay(date).text)").font(TGFont.titleM).foregroundStyle(Pal.tx1).monospacedDigit()
                DatePicker("Valid until", selection: $date, displayedComponents: .date)
                    .datePickerStyle(.graphical).labelsHidden().tint(Pal.volt)
                Button("Set") { onSet(CalendarDay(date)); dismiss() }
                    .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("document-date-set")
                if canClear {
                    Button("No end date") { onSet(nil); dismiss() }
                        .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("document-date-none")
                }
            }
            .padding(.horizontal, Space.s20).padding(.top, Space.s32).padding(.bottom, Space.s20)
        }
        .scrollIndicators(.hidden)
        .presentationDetents([.fraction(0.8), .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Pal.bg1)
        .preferredColorScheme(.dark)
    }
}

/// Chips next to each other, going on to the next line where they no longer fit.
struct FlowLayout: Layout {
    var spacing: CGFloat = Space.s8

    private func place(_ subviews: Subviews, width: CGFloat) -> (spots: [CGRect], height: CGFloat) {
        var spots: [CGRect] = [], x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for v in subviews {
            let s = v.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0, x + s.width > width { (x, y, row) = (0, y + row + spacing, 0) }
            spots.append(CGRect(x: x, y: y, width: min(s.width, width), height: s.height))
            x += s.width + spacing
            row = max(row, s.height)
        }
        return (spots, y + row)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let spots = place(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: proposal.width ?? spots.spots.map(\.maxX).max() ?? 0, height: spots.height)
    }

    func placeSubviews(in r: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (v, s) in zip(subviews, place(subviews, width: r.width).spots) {
            v.place(at: CGPoint(x: r.minX + s.minX, y: r.minY + s.minY), proposal: ProposedViewSize(s.size))
        }
    }
}
