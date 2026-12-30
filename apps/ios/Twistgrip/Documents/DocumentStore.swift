import Foundation
import Observation
import TwistgripRides
import UIKit
import UserNotifications

/// The rider's copies of their papers and the reminders before they run out. They stay in the app's own storage: not
/// with the rides, left out of the iPhone's backups, and never in an export, a report or a group.
@MainActor
@Observable
final class DocumentStore {
    /// The list couldn't be read, so writing one now would lose what is there.
    struct Unread: Error {}

    private(set) var all: [BikeDocument] = []
    /// False until the list has been read. Before the phone's first unlock after a restart it can't be.
    private(set) var ready = false
    /// A tap on a reminder asked for this document. The app clears it once it has gone there.
    var toOpen: String?

    private let bikes: Bikes
    private let home: URL
    /// Preview runs keep made-up documents in a folder of their own and set no reminders.
    private let preview: Bool

    init(bikes: Bikes) {
        let preview = LaunchArgs.has("-uiPreview")
        self.bikes = bikes
        self.preview = preview
        home = (preview ? FileManager.default.temporaryDirectory : URL.applicationSupportDirectory).appendingPathComponent("documents", isDirectory: true)
        #if DEBUG
        if preview { try? FileManager.default.removeItem(at: home) }
        #endif
        load()
        #if DEBUG
        if preview, LaunchArgs.has("-previewDocuments") { fill() }
        #endif
    }

    // MARK: Reading

    @discardableResult
    private func load() -> Bool {
        if ready { return true }
        if FileManager.default.fileExists(atPath: index.path) {
            guard let d = try? Data(contentsOf: index), let read = try? JSONDecoder().decode([BikeDocument].self, from: d) else { return false }
            all = read
        }
        ready = true
        return true
    }

    /// The document's copy, or nil when it has none.
    func copy(of d: BikeDocument) -> URL? {
        guard let file = d.file else { return nil }
        let url = folder(d.id).appendingPathComponent(file)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    // MARK: Changing

    func add(_ d: BikeDocument, copy: DocumentCopy?) async throws {
        var d = d
        do {
            if let copy { d.file = try await write(copy, for: d); d.copiedAt = .now }
            try change { [d] in $0.append(d) }
        } catch {
            try? FileManager.default.removeItem(at: folder(d.id))
            throw error
        }
        changed(d.id)
    }

    /// Keeps `copy` in place of the one the document had.
    func replaceCopy(of d: BikeDocument, with copy: DocumentCopy) async throws {
        let file = try await write(copy, for: d)
        try change { list in
            guard let i = list.firstIndex(where: { $0.id == d.id }) else { return }
            list[i].file = file
            list[i].copiedAt = .now
        }
        let folder = self.folder(d.id)
        for old in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where old.lastPathComponent != file {
            try? FileManager.default.removeItem(at: old)
        }
    }

    func edit(_ id: String, _ change: (inout BikeDocument) -> Void) {
        try? self.change { list in
            if let i = list.firstIndex(where: { $0.id == id }) { change(&list[i]) }
        }
        changed(id)
    }

    func delete(_ id: String) {
        guard (try? change { $0.removeAll { $0.id == id } }) != nil else { return }
        try? FileManager.default.removeItem(at: folder(id))
        changed(id)
    }

    // MARK: Files

    private var index: URL { home.appendingPathComponent("index.json") }
    private func folder(_ id: String) -> URL { home.appendingPathComponent(id, isDirectory: true) }

    /// The list is on disk before the screens show the change.
    private func change(_ edit: (inout [BikeDocument]) -> Void) throws {
        guard load() else { throw Unread() }
        var next = all
        edit(&next)
        try makeHome()
        // Readable from the first unlock on, so that a reminder's button works with the phone locked.
        try JSONEncoder().encode(next).write(to: index, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        all = next
    }

    /// The copies themselves can't be read while the phone is locked.
    private func write(_ copy: DocumentCopy, for d: BikeDocument) async throws -> String {
        guard load() else { throw Unread() }
        try makeHome()
        let name = d.fileName(pdf: copy.pdf), folder = self.folder(d.id)
        try await Task.detached(priority: .userInitiated) {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try copy.data.write(to: folder.appendingPathComponent(name), options: [.atomic, .completeFileProtection])
        }.value
        return name
    }

    /// Everything under this folder stays out of iCloud and computer backups. Without that nothing is kept.
    private func makeHome() throws {
        try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var url = home
        try url.setResourceValues(values)
    }

    // MARK: Reminders

    nonisolated static let category = "document", againCategory = "document_again", again = "remind_again", idKey = "document"

    /// iOS shows them on the day, even with the app closed. Set again whenever the app opens or is left, because a bike
    /// may have been renamed or forgotten since.
    func schedule() {
        guard load() else { return }
        for d in all { schedule(d) }
    }

    /// Whether a reminder of `d` is still to come. A forgotten bike's documents are out of sight, and so are their
    /// reminders. The licence always counts.
    func reminds(_ d: BikeDocument) -> Bool { inUse(d) && !d.reminders(after: .now).isEmpty }

    private func inUse(_ d: BikeDocument) -> Bool { d.bikeKey == nil || bikes.all.contains { $0.key == d.bikeKey && $0.paired } }

    /// "Remind me in a week", from the notification.
    func remindAgain(_ id: String) { edit(id) { $0.remindAgain(CalendarDay(.now)) } }

    /// The document was added, renewed or deleted: what its notification says may no longer be so.
    private func changed(_ id: String) {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: Self.requests(id))
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: Self.requests(id))
        if let d = all.first(where: { $0.id == id }) { schedule(d) }
    }

    private static func requests(_ id: String) -> [String] { BikeDocument.Reminder.Slot.allCases.map { "document-\(id)-\($0.rawValue)" } }

    private func schedule(_ d: BikeDocument) {
        guard !preview else { return }
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: Self.requests(d.id))
        guard inUse(d) else { return }
        for r in d.reminders(after: .now) {
            let p = r.day.parts
            let at = DateComponents(calendar: Calendar(identifier: .gregorian), year: p.year, month: p.month, day: p.day, hour: BikeDocument.remindHour)
            center.add(UNNotificationRequest(identifier: "document-\(d.id)-\(r.slot.rawValue)", content: notice(d, on: r.day),
                                             trigger: UNCalendarNotificationTrigger(dateMatching: at, repeats: false)))
        }
    }

    private func notice(_ d: BikeDocument, on day: CalendarDay) -> UNNotificationContent {
        let whose = bikes.all.first { $0.key == d.bikeKey }.map { $0.name == Bikes.defaultName($0.model) ? "Your \($0.model.shortName)." : "\($0.name)." }
        let c = UNMutableNotificationContent()
        c.title = d.reminderTitle(on: day)
        c.body = d.reminderText(on: day, whose: whose)
        c.sound = .default
        c.categoryIdentifier = d.offersAgain(on: day) ? Self.againCategory : Self.category
        c.userInfo = [Self.idKey: d.id]
        return c
    }

    #if DEBUG
    /// Made-up documents to look at in the simulator: `-previewDocuments`.
    private func fill() {
        let today = CalendarDay(.now), key = bikes.active?.key
        let page = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 1270)).jpegData(withCompressionQuality: 0.8) { c in
            UIColor.white.setFill()
            c.fill(CGRect(x: 0, y: 0, width: 900, height: 1270))
            ("MADE-UP PAPER" as NSString).draw(at: CGPoint(x: 70, y: 80), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 54), .foregroundColor: UIColor.black])
            UIColor.lightGray.setFill()
            for i in 0..<14 { c.fill(CGRect(x: 70, y: 200 + i * 62, width: i % 4 == 3 ? 420 : 760, height: 14)) }
        }
        let made: [(BikeDocument, Bool)] = [
            (BikeDocument(kind: .insurance, bikeKey: key, until: today.adding(23)), true),
            (BikeDocument(kind: .puc, bikeKey: key, until: today.adding(-12)), false),
            (BikeDocument(kind: .rc, bikeKey: key), true),
            (BikeDocument(kind: .licence, bikeKey: key, until: today.adding(4500)), false),
        ]
        Task {
            let copy = try? DocumentCopy(page)
            for (d, withCopy) in made { try? await add(d, copy: withCopy ? copy : nil) }
            if LaunchArgs.has("-openDocument") { toOpen = made[0].0.id }
            // The notification itself, for its tap and its button: `-previewDocumentReminder 5`.
            guard let s = LaunchArgs.value("-previewDocumentReminder").flatMap(Double.init), s > 0 else { return }
            _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
            try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "document-preview", content: notice(made[0].0, on: today),
                                                                                    trigger: UNTimeIntervalNotificationTrigger(timeInterval: s, repeats: false)))
        }
    }
    #endif
}
