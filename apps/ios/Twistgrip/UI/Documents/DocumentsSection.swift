import SwiftUI
import TwistgripRides
import UIKit

extension DocKind {
    var icon: String {
        switch self {
        case .insurance: return "shield"
        case .puc: return "leaf"
        case .rc, .licence: return "creditcard"
        case .other: return "doc.text"
        }
    }
}

extension BikeDocument.Standing {
    func color(_ fine: Color) -> Color {
        switch self {
        case .ranOut: return Pal.red
        case .runningOut: return Pal.amber
        case .fine: return fine
        }
    }
}

/// The papers kept under the active bike, the ones running out first.
struct DocumentsSection: View {
    @Environment(DocumentStore.self) private var store
    @Environment(BikeModel.self) private var bike
    @Environment(AlertCenter.self) private var alerts
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var openURL
    @State private var adding = LaunchArgs.has("-openAddDocument")

    var body: some View {
        if let active = bike.bikes.active {
            let today = CalendarDay(.now)
            let docs = store.all.under(active.key, today: today)
            VStack(alignment: .leading, spacing: Space.s8) {
                GroupSection(title: "Documents") {
                    if store.ready {
                        if docs.contains(where: store.reminds) { access }
                        ForEach(docs) { d in
                            NavigationLink { DocumentView(id: d.id) } label: { DocumentRow(document: d, today: today) }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("document-row-\(d.kind.rawValue)")
                            RowDivider()
                        }
                        Button { adding = true } label: {
                            ListRow(title: "Add a document", detail: docs.isEmpty ? "Insurance, PUC, RC, licence. Get a reminder before one runs out." : nil,
                                    systemImage: "plus")
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("document-add")
                    } else {
                        GroupNote("Your documents can't be read right now. Close Twistgrip and open it again.")
                    }
                }
                Text("These are your own copies, kept only on this phone. At a police check, show the ones in DigiLocker or mParivahan.")
                    .font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, Space.s4)
            }
            .navigationDestination(isPresented: $adding) { AddDocumentView(bikeKey: active.key) }
            .onChange(of: phase, initial: true) { _, p in
                if p == .active { Task { await alerts.refreshNotifications() } }     // back from iOS Settings
            }
        }
    }

    @ViewBuilder private var access: some View {
        switch alerts.notifications {
        case .notDetermined, .denied:
            ListRow(title: "Notifications are off", detail: "Reminders can't show until they're allowed", systemImage: "bell.slash") {
                Button("Allow") {
                    if alerts.notifications == .notDetermined {
                        Task { await alerts.askForNotifications(); store.schedule() }
                    } else if let u = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(u) }
                }
                .font(TGFont.button).foregroundStyle(Pal.volt).frame(minHeight: 44)
            }
            .accessibilityIdentifier("documents-access")
            RowDivider()
        default: EmptyView()
        }
    }
}

private struct DocumentRow: View {
    let document: BikeDocument
    let today: CalendarDay

    var body: some View {
        let standing = document.standing(today)
        HStack(spacing: Space.s12) {
            Image(systemName: document.kind.icon).foregroundStyle(standing.color(Pal.tx2)).dynamicTypeSize(...DynamicTypeSize.xLarge).frame(width: 24)
            ListRow(title: document.title, detail: line(standing)) {
                if standing == .fine {
                    Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                } else {
                    Text(left).font(TGFont.label).tracking(0.8).monospacedDigit().foregroundStyle(standing.color(Pal.tx3))
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func line(_ standing: BikeDocument.Standing) -> String {
        let when = document.until.map { standing == .ranOut ? document.runsOut(today) ?? "" : "Valid until \($0.text)" } ?? "No end date set"
        return when + (document.kind == .licence ? " · for all your bikes" : "")
    }

    private var left: String {
        switch document.daysLeft(today) ?? 0 {
        case ..<0: return "RAN OUT"
        case 0: return "TODAY"
        case 1: return "1 DAY"
        case let n: return "\(n) DAYS"
        }
    }
}
