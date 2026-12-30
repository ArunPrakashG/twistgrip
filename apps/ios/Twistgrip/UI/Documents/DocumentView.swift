import QuickLook
import SwiftUI
import TwistgripRides

/// One paper: its copy, the day it runs out, and the reminder before it.
struct DocumentView: View {
    let id: String
    @Environment(DocumentStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var opened: URL?
    @State private var replacing = false
    @State private var failed = false
    @State private var confirmDelete = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                if let d = store.all.first(where: { $0.id == id }) { page(d) } else {
                    ScreenHeader(title: "Document", subtitle: "It's no longer on this phone.")
                }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .quickLookPreview($opened)
    }

    @ViewBuilder private func page(_ d: BikeDocument) -> some View {
        let today = CalendarDay(.now), standing = d.standing(today), copy = store.copy(of: d)
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(d.title).font(TGFont.heading).foregroundStyle(Pal.tx1).lineLimit(2).minimumScaleFactor(0.7)
            Text(d.until.map { standing == .fine ? "Valid until \($0.text)" : d.runsOut(today) ?? "" } ?? "No end date set")
                .font(TGFont.bodyS).foregroundStyle(standing.color(Pal.tx2))
        }
        if let copy {
            Button { opened = copy } label: { CopyPicture(url: copy, copiedAt: d.copiedAt) }
                .buttonStyle(.plain)
                .accessibilityLabel("Your copy of \(d.title)")
                .accessibilityHint("Opens it")
                .accessibilityIdentifier("document-picture")
            HStack(spacing: Space.s8) {
                Button("Open") { opened = copy }.accessibilityIdentifier("document-open")
                ShareLink(item: copy) { Text("Share") }.accessibilityIdentifier("document-share")
            }
            .buttonStyle(SecondaryButtonStyle())
        }
        VStack(alignment: .leading, spacing: Space.s8) {
            RunsOutRows(until: d.until, remindDays: d.remindDays, needsDate: d.kind.needsDate, next: d.nextLine(now: .now),
                        onUntil: { day in store.edit(id) { $0.set(until: day) } }, onRemind: { days in store.edit(id) { $0.set(remindDays: days) } })
            RowDivider()
            Button { replacing.toggle() } label: {
                ListRow(title: copy == nil ? "Add a copy" : "Replace the copy", detail: copy == nil ? "A photo or a PDF" : "When you renew it") {
                    Image(systemName: replacing ? "chevron.up" : "chevron.down").foregroundStyle(Pal.tx3)
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("document-replace")
            if replacing {
                RowDivider()
                CopyRows { replace(d, with: $0) }
                if failed { Text("Couldn't save it. Check that the phone has space left, then try again.").font(TGFont.bodyS).foregroundStyle(Pal.amber) }
            }
        }
        .card()
        Button("Delete document", role: .destructive) { confirmDelete = true }
            .font(TGFont.button).foregroundStyle(Pal.red)
            .frame(maxWidth: .infinity, minHeight: 44)
            .accessibilityIdentifier("document-delete")
            .confirmationDialog("Delete \(d.title)?", isPresented: $confirmDelete, titleVisibility: .visible) {
                Button("Delete document", role: .destructive) { store.delete(id); dismiss() }
            } message: { Text("Its copy and its reminder go from this phone for good.") }
        Text("Kept only on this phone. A new phone or a reinstall starts without it.")
            .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, Space.s4)
    }

    @MainActor private func replace(_ d: BikeDocument, with copy: DocumentCopy) {
        failed = false
        Task { @MainActor in
            do { try await store.replaceCopy(of: d, with: copy); replacing = false } catch { failed = true }
        }
    }
}

/// The top of the copy, as wide as the page. A tap opens the whole of it.
private struct CopyPicture: View {
    private struct Drawn: Equatable { let url: URL, copiedAt: Date? }
    let url: URL
    let copiedAt: Date?
    @State private var image: UIImage?
    @State private var tried = false

    var body: some View {
        Pal.bg1.frame(height: 210)
            .overlay(alignment: .top) { if let image { Image(uiImage: image).resizable().scaledToFill() } }
            .overlay {
                // A PDF with a password can't be drawn here, but it can still be opened.
                if tried, image == nil {
                    VStack(spacing: Space.s8) {
                        Image(systemName: "doc.text").foregroundStyle(Pal.tx3)
                        Text("No preview. Open it to see it.").font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .task(id: Drawn(url: url, copiedAt: copiedAt)) {
                let url = self.url
                image = await Task.detached(priority: .userInitiated) { DocumentCopy.picture(of: url) }.value
                tried = true
            }
    }
}
