import Foundation

/// Launch arguments for looking at screens in the simulator (see apps/ios/README.md). Debug builds only: a release
/// build sees none, so a TestFlight or App Store build can't be started on the demo data or an in-memory store.
enum LaunchArgs {
    #if DEBUG
    static let all = ProcessInfo.processInfo.arguments
    #else
    static let all: [String] = []
    #endif

    static func has(_ flag: String) -> Bool { all.contains(flag) }

    /// The word after `flag`, as in `-tab logbook`.
    static func value(_ flag: String) -> String? {
        guard let i = all.firstIndex(of: flag), i + 1 < all.count else { return nil }
        return all[i + 1]
    }
}
