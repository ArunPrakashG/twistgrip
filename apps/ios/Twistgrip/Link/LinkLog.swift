import Foundation

/// What the Bluetooth link did, step by step, so a rider whose bike won't connect has something to send.
///
/// It stays on this phone unless the rider shares it. Steps, signal strength and error codes only: never the bike's
/// Bluetooth name or identifier, its VIN, or a frame.
enum LinkLog {
    private static let key = "linkLog"
    private static let keep = 200
    private static let lock = NSLock()
    private static let stamp: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "MM-dd HH:mm:ss.SSS"
        return f
    }()

    static func add(_ line: String) {
        lock.lock()
        defer { lock.unlock() }
        let lines = (UserDefaults.standard.stringArray(forKey: key) ?? []) + ["\(stamp.string(from: Date()))  \(line)"]
        UserDefaults.standard.set(Array(lines.suffix(keep)), forKey: key)
    }

    /// The text a rider shares.
    static func report(bike: String) -> String {
        lock.lock()
        defer { lock.unlock() }
        let app = Bundle.main.infoDictionary
        let version = app?["CFBundleShortVersionString"] as? String ?? "?"
        let build = app?["CFBundleVersion"] as? String ?? "?"
        let lines = UserDefaults.standard.stringArray(forKey: key) ?? []
        return """
        Twistgrip connection report
        Twistgrip \(version) (\(build)), iOS \(ProcessInfo.processInfo.operatingSystemVersionString), \(phone)
        Bike: \(bike)

        \(lines.isEmpty ? "Nothing logged yet" : lines.joined(separator: "\n"))
        """
    }

    /// The model identifier, such as "iPhone15,2".
    private static var phone: String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }
}
