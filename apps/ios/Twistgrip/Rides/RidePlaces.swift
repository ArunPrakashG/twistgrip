import Foundation
import Observation
import SwiftData
import TwistgripRides

/// Each ride's name from where it went: "Thrissur → Palakkad", "Around Thrissur". Worked out on the phone once per ride
/// and kept, out of the backup, until the ride itself changes. A ride with no route keeps its time-of-day name, and so do
/// the demo's. Android's `RidePlaces`.
@MainActor
@Observable
final class RidePlaces {
    static let shared = RidePlaces()

    private struct Name: Codable, Sendable { let stamp: String; let title: String? }

    /// By the ride's start, like everything else that is kept about one.
    private var names: [Int: Name] = [:]
    @ObservationIgnored private var store: ModelContainer?
    @ObservationIgnored private var recorder: Recorder?
    @ObservationIgnored private var job: Task<Void, Never>?

    nonisolated private static let file = "places"
    /// Names are shown and saved after this many, so a long first look fills in as it goes and isn't lost when the app is closed.
    nonisolated private static let some = 25

    func start(_ store: ModelContainer, _ recorder: Recorder) {
        self.store = store
        self.recorder = recorder
        if Self.keeps { names = InsightStore.read(Self.file, as: [Int: Name].self) ?? [:] }
        recorder.addFinishedListener { [weak self] _ in self?.refresh() }
        refresh()
    }

    /// Screenshot runs have rides of their own, which must not end up in the file.
    private static var keeps: Bool { !LaunchArgs.has("-uiPreview") }

    func title(_ start: Date) -> String? { names[Self.key(start)]?.title }

    nonisolated private static func key(_ start: Date) -> Int { Int(start.timeIntervalSince1970 * 1000) }

    /// Names the rides that have none or have changed since, newest first, and drops the names of rides that are gone.
    /// Call it once a change to a ride is saved.
    func refresh() {
        guard let store else { return }
        let before = job
        job = Task {
            await before?.value
            guard !Task.isCancelled else { return }
            let recording = recorder?.current?.persistentModelID, known = names.mapValues(\.stamp)
            let (keys, todo) = await Task.detached(priority: .utility) {
                let rides = InsightRide.all(except: recording, store: store).filter { !$0.demo }
                return (Set(rides.map { Self.key($0.start) }), Array(rides.filter { known[Self.key($0.start)] != $0.stamp }.reversed()))
            }.value
            guard !Task.isCancelled else { return }
            if names.keys.contains(where: { !keys.contains($0) }) {
                names = names.filter { keys.contains($0.key) }
                save()
            }
            guard !todo.isEmpty else { return }
            let places = await Task.detached(priority: .utility) {
                Places(Bundle.main.url(forResource: "places", withExtension: "tsv").flatMap { try? Data(contentsOf: $0) } ?? Data())
            }.value
            for from in stride(from: 0, to: todo.count, by: Self.some) {
                let found = await Task.detached(priority: .utility) {
                    todo[from..<min(from + Self.some, todo.count)].map { (Self.key($0.start), Name(stamp: $0.stamp, title: places.title(InsightStore.line($0)))) }
                }.value
                guard !Task.isCancelled else { return }
                names.merge(found) { $1 }
                save()
            }
        }
    }

    /// For when the ride history is deleted.
    func forgetAll() {
        job?.cancel()
        names = [:]
        save()
    }

    private func save() { if Self.keeps { InsightStore.write(names, Self.file) } }
}
