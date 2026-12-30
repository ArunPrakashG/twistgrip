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
                .environment(app.alerts)
                .environment(app.lockScreen)
                .environment(app.account)
                .environment(app.group)
                .environment(app.uploads)
                .environment(app.records)
                .environment(app.store)
                .environment(app.documents)
                .environment(app.fuels)
                .environment(app.rain)
                .environment(app.planned)
                .environment(app.crash)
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
    let bike: BikeModel
    let location = LocationKeeper()
    let recorder: Recorder
    let alerts: AlertCenter
    let lockScreen: LockScreenRide
    let account = GroupAccount()
    let group: GroupRide
    let uploads: GroupUploads
    let records: RecordMoments
    let store: AppStore
    let documents: DocumentStore
    let fuels: FuelStore
    let rain: RainCheck
    let planned: PlannedRide
    let crash: CrashChecks

    init() {
        let inMemory = LaunchArgs.has("-uiPreview")
        let config = ModelConfiguration(isStoredInMemoryOnly: inMemory)
        do {
            container = try ModelContainer(for: Ride.self, RideSample.self, FillUp.self, Expense.self, AlertEvent.self, Bike.self, GroupSession.self, TrailPoint.self,
                                           LongTrip.self, TripCost.self,
                                           configurations: config)
        } catch {
            fatalError("Could not open the ride store: \(error)")
        }
        let bikes = Bikes(context: container.mainContext)
        #if DEBUG
        let scooterBars = inMemory ? LaunchArgs.value("-previewScooter").flatMap(Int.init) : nil
        if inMemory, LaunchArgs.has("-previewBikes") || scooterBars != nil {
            bikes.preview(switched: LaunchArgs.has("-previewSwitched"), scooter: scooterBars != nil)
        }
        #endif
        bike = BikeModel(bikes: bikes)
        recorder = Recorder(context: container.mainContext, bike: bike, location: location)
        fuels = FuelStore(context: container.mainContext)
        alerts = AlertCenter(context: container.mainContext, bike: bike, recorder: recorder, fuels: fuels)
        rain = RainCheck(context: container.mainContext, bike: bike, recorder: recorder)
        planned = PlannedRide(bike: bike, recorder: recorder, location: location)
        crash = CrashChecks(context: container.mainContext, bike: bike, recorder: recorder)
        lockScreen = LockScreenRide(bike: bike, recorder: recorder)
        group = GroupRide(context: container.mainContext, account: account, bike: bike, location: location, alerts: alerts)
        uploads = GroupUploads(context: container.mainContext, account: account, bike: bike, recorder: recorder)
        records = RecordMoments(context: container.mainContext, recorder: recorder, alerts: alerts)
        store = AppStore(context: container.mainContext, bike: bike, recorder: recorder)
        documents = DocumentStore(bikes: bikes)
        alerts.onDocument = { [documents] id, again in if again { documents.remindAgain(id) } else { documents.toOpen = id } }
        alerts.onCrash = { [crash] in crash.tapped($0, $1) }

        // Screenshot and preview runs: start on the demo bike with a few demo rides already logged.
        if inMemory {
            UserDefaults.standard.set(true, forKey: Prefs.firstRunDone)
            #if DEBUG
            if LaunchArgs.has("-previewMonths") { DemoMonths.seed(into: container.mainContext, other: bikes.all.dropFirst().first?.key) }
            #endif
            #if DEBUG
            DemoCosts.seed(into: container.mainContext)
            DemoTrip.seed(into: container.mainContext)
            DemoRoutes.seed(into: container.mainContext)
            #endif
            DemoHistory.seed(into: container.mainContext, asReal: LaunchArgs.has("-previewAsReal"))
            recorder.reread()
            fuels.refresh()
            #if DEBUG
            DemoCosts.seedFuels(fuels, bike: bikes.active?.key)
            if LaunchArgs.has("-previewPump") { bike.previewPump() }
            if let how = LaunchArgs.value("-previewCrash") { crash.preview(how) }
            if let s = LaunchArgs.value("-previewKnock").flatMap(Int.init) { bike.previewKnock(after: s) { [crash] in crash.onKnock(.now) } }
            #endif
            if !LaunchArgs.has("-previewTyres"), !LaunchArgs.has("-previewPump"), !LaunchArgs.has("-previewScooter"), !LaunchArgs.has("-previewKnock") { bike.startDemo() }
            #if DEBUG
            if let scooterBars { bike.previewScooter(bars: scooterBars) }
            #endif
        }

        RouteBook.shared.start(container, recorder)
        RidePlaces.shared.start(container, recorder)

        // Recording check on the real store: the same calls as "Explore with a demo bike" and the Garage's Stop.
        if LaunchArgs.has("-startDemo") {
            UserDefaults.standard.set(true, forKey: Prefs.firstRunDone)
            bike.startDemo()
            if let s = LaunchArgs.value("-stopDemoAfter").flatMap(Double.init) {
                Task { @MainActor [bike] in
                    try? await Task.sleep(for: .seconds(s))
                    bike.stopDemo()
                }
            }
        }
    }
}
