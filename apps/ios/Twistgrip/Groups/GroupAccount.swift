import Foundation
import Observation
import Security

/// The rider's group account, if they made one. There is no sign-in: the server knows the account by a random secret
/// that only this iPhone holds. It's in the Keychain, so it comes along to a new iPhone, and stays when the app is
/// deleted. Mirrors Android's `Account` and `Accounts`.
@MainActor
@Observable
final class GroupAccount {
    struct Keys: Codable, Equatable {
        var secret, userID, name, token: String
    }

    private(set) var keys: Keys?
    /// The code from an invite link that was opened, until the rider joins or says no.
    var invite: String?

    let base: String
    @ObservationIgnored private var renewing: Task<Void, Error>?
    /// A name the server won't take, so it isn't sent again.
    @ObservationIgnored private var refusedName: String?

    var exists: Bool { keys != nil }
    var userID: String? { keys?.userID }
    var api: GroupAPI { GroupAPI(account: self) }

    init() {
        base = LaunchArgs.value("-apiBase") ?? "https://twistgrip.arunprakashg.com/api/v1"
        keys = Keychain.read(base).flatMap { try? JSONDecoder().decode(Keys.self, from: $0) }
    }

    private func save(_ k: Keys?) {
        keys = k
        Keychain.write(base, k.flatMap { try? JSONEncoder().encode($0) })
    }

    // MARK: The account

    /// Makes the account, with the name other riders will see.
    func create(name: String) async throws {
        let r: GroupAPI.NewAccount = try await api.open("/auth/device", ["display_name": name.trimmingCharacters(in: .whitespaces)])
        save(Keys(secret: r.secret, userID: r.user.id, name: r.user.displayName, token: r.token))
        riderName = r.user.displayName
    }

    /// Deletes the account and the groups' copies of this rider's rides. Rides on this iPhone stay.
    func delete() async throws {
        try await api.deleteAccount()
        save(nil)
    }

    /// A new session from the secret. Several calls can find the old one refused at once; they share one renewal,
    /// because each new session ends the one before it.
    func renew() async throws {
        if let renewing { return try await renewing.value }
        let t = Task { try await self.renewOnce() }
        renewing = t
        defer { renewing = nil }
        try await t.value
    }

    private func renewOnce() async throws {
        guard var k = keys else { throw APIError(status: 401, code: "no_account") }
        do {
            let r: GroupAPI.Session = try await api.open("/auth/device/session", ["secret": k.secret])
            k.token = r.token
            k.name = r.user.displayName
            save(k)
            if riderName.trimmingCharacters(in: .whitespaces).isEmpty { riderName = k.name }
        } catch let e as APIError where e.status == 401 {
            save(nil)       // deleted, from here or from another iPhone with the same Keychain
            throw e
        }
    }

    // MARK: The rider's one name

    /// The name under WELCOME on the cluster, and what other riders see in groups.
    var riderName: String {
        get { UserDefaults.standard.string(forKey: Prefs.riderName) ?? "" }
        set { UserDefaults.standard.set(newValue, forKey: Prefs.riderName) }
    }

    /// What a field keeps while the rider types: no control characters, at most what the server takes.
    static func typed(_ raw: String) -> String {
        String(String.UnicodeScalarView(raw.unicodeScalars.filter { !CharacterSet.controlCharacters.contains($0) }).prefix(40))
    }

    /// Sends the name on this iPhone to the server if it has another one. True when nothing is left to send.
    @discardableResult
    func syncName() async -> Bool {
        let name = riderName.trimmingCharacters(in: .whitespaces)
        guard let k = keys, !name.isEmpty, name != k.name, name != refusedName else { return true }
        do {
            let user = try await api.rename(name)
            if var now = keys { now.name = user.displayName; save(now) }
            // The server tidies names; without this the two would differ for good.
            if user.displayName != name { refusedName = name }
            return true
        } catch let e as APIError where (400..<500).contains(e.status) && e.status != 401 {
            refusedName = name
            return false
        } catch { return false }
    }
}

/// One generic-password item per name. Readable once the iPhone has been unlocked after a restart, because a group
/// ride goes on with the screen locked.
private enum Keychain {
    private static func query(_ name: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "group-account", kSecAttrAccount: name]
    }

    static func read(_ name: String) -> Data? {
        var q = query(name)
        q[kSecReturnData] = true
        var out: CFTypeRef?
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }

    static func write(_ name: String, _ data: Data?) {
        guard let data else { SecItemDelete(query(name) as CFDictionary); return }
        let value: [CFString: Any] = [kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlock]
        if SecItemUpdate(query(name) as CFDictionary, value as CFDictionary) == errSecItemNotFound {
            SecItemAdd(query(name).merging(value) { $1 } as CFDictionary, nil)
        }
    }
}
