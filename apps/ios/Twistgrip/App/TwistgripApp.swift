import SwiftData
import SwiftUI

@main
struct TwistgripApp: App {
    @State private var app = AppServices()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app.bike)
                .environment(app.recorder)
                .environment(app.location)
                .modelContainer(app.container)
                .preferredColorScheme(.dark)
        }
    }
}

/// Everything that lives as long as the app.
@MainActor
@Observable
final class AppServices {
    let container: ModelContainer
    let bike = BikeModel()
    let location = LocationKeeper()
    let recorder: Recorder

    init() {
        let args = ProcessInfo.processInfo.arguments
        let inMemory = args.contains("-uiPreview")
        let config = ModelConfiguration(isStoredInMemoryOnly: inMemory)
        do {
            container = try ModelContainer(for: Ride.self, RideSample.self, FillUp.self, configurations: config)
        } catch {
            fatalError("Could not open the ride store: \(error)")
        }
        recorder = Recorder(context: container.mainContext, bike: bike, location: location)
        bike.ble.configure(profile: bike.profile)

        // Screenshot and preview runs: start on the demo bike with a few demo rides already logged.
        if args.contains("-uiPreview") {
            UserDefaults.standard.set(true, forKey: Prefs.firstRunDone)
            DemoHistory.seed(into: container.mainContext)
            bike.startDemo()
        }

        // Recording check on the real store: the same calls as "Explore with a demo bike" and the Garage's Stop.
        if args.contains("-startDemo") {
            UserDefaults.standard.set(true, forKey: Prefs.firstRunDone)
            bike.startDemo()
            if let i = args.firstIndex(of: "-stopDemoAfter"), i + 1 < args.count, let s = Double(args[i + 1]) {
                Task { @MainActor [bike] in
                    try? await Task.sleep(for: .seconds(s))
                    bike.stopDemo()
                }
            }
        }
    }
}
