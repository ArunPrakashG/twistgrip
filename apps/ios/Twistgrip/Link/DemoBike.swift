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
            var odoBase: Int?
            while !Task.isCancelled {
                let start = Date()
                for f in Self.frames {
                    let wait = f.at - Date().timeIntervalSince(start)
                    if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
                    if Task.isCancelled { return }
                    guard let self else { return }
                    if f.bytes[1] == Frame.idLive {
                        // Distance from the odometer, so the dot moves at the bike's own speed.
                        let odo = Int(f.bytes[3]) << 16 | Int(f.bytes[4]) << 8 | Int(f.bytes[5])
                        if odoBase == nil { odoBase = odo }
                        self.location = DemoRoute.at(Double(odo - odoBase!) * 100)
                    }
                    self.onFrame?(f.bytes)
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
