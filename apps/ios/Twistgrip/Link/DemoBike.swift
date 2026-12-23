import Foundation
import TwistgripProtocol

/// Plays the invented demo ride in a loop, at the cluster's own pace, so the app can be explored without a bike.
@MainActor
final class DemoBike {
    var onFrame: (([UInt8]) -> Void)?
    /// Where the demo bike is on its invented loop.
    private(set) var location: (lat: Double, lon: Double)?

    private var task: Task<Void, Never>?
    private static let frames = DemoRide.frames(minutes: 6)

    func start() {
        task = Task { [weak self] in
            var laps = DemoLaps()
            while !Task.isCancelled {
                let start = Date()
                for f in Self.frames {
                    let wait = f.at - Date().timeIntervalSince(start)
                    if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
                    if Task.isCancelled { return }
                    guard let self else { return }
                    let frame = laps.next(f.bytes)
                    // Distance from the odometer, so the dot moves at the bike's own speed.
                    if frame[1] == Frame.idLive { self.location = DemoRoute.at(laps.metres) }
                    self.onFrame?(frame)
                }
            }
        }
    }

    func stop() {
        task?.cancel()
        task = nil
        location = nil
    }
}
