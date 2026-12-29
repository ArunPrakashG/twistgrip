import StoreKit
import SwiftData
import SwiftUI
import TwistgripRides

/// What the App Store has to do with the app: whether a newer version is out, and when iOS may ask for a rating.
/// Both only in a copy from the App Store. A build from Xcode or TestFlight says nothing.
@MainActor
@Observable
final class AppStore {
    static let page = URL(string: "https://apps.apple.com/app/id6847713673")!
    static let ratePage = URL(string: "https://apps.apple.com/app/id6847713673?action=write-review")!
    /// Apple's public page data for the app. The request names the app and nothing about the rider.
    private static let lookup = URL(string: "https://itunes.apple.com/lookup?id=6847713673")!

    private enum Key {
        static let latest = "storeLatest", checkedAt = "storeCheckedAt", hidden = "storeHidden"
        static let rideSaved = "ratingRideSaved", askedAt = "ratingAskedAt", askedVersion = "ratingAskedVersion"
    }

    static let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    static var fromStore: Bool {
        guard let r = Bundle.main.appStoreReceiptURL else { return false }
        return r.lastPathComponent == "receipt" && FileManager.default.fileExists(atPath: r.path)
    }

    private let defaults = UserDefaults.standard
    private let context: ModelContext
    private let bike: BikeModel
    private let recorder: Recorder
    /// The newest version the App Store has, once it has said.
    private(set) var latest: String?
    private var hidden: String?

    init(context: ModelContext, bike: BikeModel, recorder: Recorder) {
        self.context = context
        self.bike = bike
        self.recorder = recorder
        hidden = defaults.string(forKey: Key.hidden)
        latest = LaunchArgs.value("-previewUpdate") ?? (Self.fromStore ? defaults.string(forKey: Key.latest) : nil)
        recorder.addFinishedListener { [weak self] ride in
            if let ride, !ride.demo { self?.defaults.set(Date(), forKey: Key.rideSaved) }
        }
    }

    // MARK: A newer version

    /// The newer version, or nil when this is the latest or nobody has said.
    var newer: String? {
        guard let latest, let l = AppVersion(latest), let mine = AppVersion(Self.version), l > mine else { return nil }
        return l.text
    }

    /// The newer version for the Garage's strip: not one the rider put off, and never while a ride records.
    var offered: String? { recorder.recording || hidden == latest ? nil : newer }

    /// Not now. The version after this one is offered again.
    func hide() {
        hidden = latest
        defaults.set(latest, forKey: Key.hidden)
    }

    /// Asks the App Store, at most once a day.
    func check() async {
        guard Self.fromStore else { return }
        if let at = defaults.object(forKey: Key.checkedAt) as? Date, (0..<RatingRules.day).contains(Date().timeIntervalSince(at)) { return }
        struct Found: Decodable {
            struct App: Decodable { let version: String, minimumOsVersion: String? }
            let results: [App]
        }
        let session = URLSession(configuration: .ephemeral)
        defer { session.finishTasksAndInvalidate() }
        guard let (data, _) = try? await session.data(from: Self.lookup),
              let app = try? JSONDecoder().decode(Found.self, from: data).results.first else { return }
        defaults.set(Date(), forKey: Key.checkedAt)
        // One this iPhone can't run isn't offered.
        let os = ProcessInfo.processInfo.operatingSystemVersion
        if let least = app.minimumOsVersion.flatMap(AppVersion.init), let mine = AppVersion("\(os.majorVersion).\(os.minorVersion).\(os.patchVersion)"), least > mine { return }
        latest = app.version
        defaults.set(app.version, forKey: Key.latest)
    }

    // MARK: A rating

    /// Whether now is a good moment. Says yes once: iOS doesn't tell whether its window really showed.
    func mayAskForRating() -> Bool {
        guard Self.fromStore, !bike.demoRunning, !recorder.recording, bike.link != .connected else { return false }
        if case .failed = bike.link { return false }
        let now = Date()
        let starts = (try? context.fetch(FetchDescriptor<Ride>(predicate: #Predicate { !$0.demo })))?.map(\.start) ?? []
        guard RatingRules.due(now: now, rideSaved: defaults.object(forKey: Key.rideSaved) as? Date, rideStarts: starts, version: Self.version,
                              askedVersion: defaults.string(forKey: Key.askedVersion), askedAt: defaults.object(forKey: Key.askedAt) as? Date) else { return false }
        defaults.set(now, forKey: Key.askedAt)
        defaults.set(Self.version, forKey: Key.askedVersion)
        defaults.removeObject(forKey: Key.rideSaved)
        return true
    }
}

/// "Version 1.2 is out", at the top of the Garage.
struct UpdateStrip: View {
    @Environment(AppStore.self) private var store
    @Environment(\.openURL) private var openURL
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    var body: some View {
        if let v = store.offered {
            HStack(alignment: large ? .top : .center, spacing: Space.s8) {
                let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.s12)) : AnyLayout(HStackLayout(spacing: Space.s8))
                layout {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Version \(v) is out").font(TGFont.button).foregroundStyle(Pal.tx1)
                        Text("You have \(AppVersion(AppStore.version)?.text ?? AppStore.version)").font(TGFont.caption).foregroundStyle(Pal.tx2)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Button("App Store") { openURL(AppStore.page) }
                        .font(TGFont.button).foregroundStyle(Pal.inkOnFill)
                        .padding(.horizontal, Space.s16).frame(minHeight: 44)
                        .background(Pal.volt, in: Capsule())
                        .accessibilityIdentifier("update-go")
                }
                Button { store.hide() } label: {
                    Image(systemName: "xmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Pal.tx3).frame(width: 44, height: 44)
                }
                .accessibilityLabel("Hide until the version after")
            }
            .padding(.leading, Space.s16).padding(.trailing, Space.s4).padding(.vertical, Space.s8)
            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .accessibilityIdentifier("update-strip")
        }
    }
}

/// Lets iOS ask for a rating on a calm page, a moment after it opens.
private struct RatingAfterRide: ViewModifier {
    @Environment(AppStore.self) private var store
    @Environment(\.requestReview) private var requestReview
    let calm: Bool

    func body(content: Content) -> some View {
        content.task(id: calm) {
            guard calm else { return }
            try? await Task.sleep(for: .seconds(2))
            if !Task.isCancelled, store.mayAskForRating() { requestReview() }
        }
    }
}

extension View {
    func ratingAfterRide(calm: Bool) -> some View { modifier(RatingAfterRide(calm: calm)) }
}
