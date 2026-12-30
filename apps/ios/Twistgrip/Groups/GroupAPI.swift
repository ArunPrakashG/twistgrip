import Foundation

/// The server said no for a reason that retrying won't change. `code` is the API's stable error code.
struct APIError: Error, Equatable {
    let status: Int
    let code: String
}

extension Error {
    /// What to tell the rider when a call fails, in Android's words. Being offline is the usual reason, and says so.
    var say: String {
        guard let e = self as? APIError else { return "Couldn't reach Twistgrip. Check your connection." }
        switch e.code {
        case "bad_title": return "A group needs a title of up to 60 characters."
        case "group_full": return "This group is full."
        case "too_many_groups": return "You're in as many groups as an account can be."
        case "already_live": return "This group already has a ride going."
        case "ended": return "That ride has ended."
        case "bad_display_name": return "A name needs 1 to 40 characters."
        case "too_many": return "Too many new accounts right now. Try again in an hour."
        case "no_invite": return "That link or code doesn't work. Check it, or ask for a new one."
        case "too_many_tries": return "Too many wrong codes. Try again in an hour."
        case "too_many_reports": return "That's today's limit for reports."
        default: return e.status == 404 ? "That's no longer available." : "That didn't work. Try again."
        }
    }
}

/// The Twistgrip API; see `services/api/openapi.yaml`. When the server refuses the session, a new one is made from the
/// account's secret and the call is tried once more.
@MainActor
struct GroupAPI {
    let account: GroupAccount

    // MARK: What it answers

    struct User: Decodable { let id, displayName: String }
    struct NewAccount: Decodable { let token, secret: String; let user: User }
    struct Session: Decodable { let token: String; let user: User }

    struct Summary: Decodable, Identifiable {
        let id, title, description: String
        let hasAvatar: Bool
        let memberCount: Int
    }

    struct Member: Decodable, Identifiable { let id, name, role: String }

    struct Group: Decodable {
        let id, title, description, role: String
        let hasAvatar: Bool
        let memberCount: Int
        let members: [Member]
        /// The ride going on now, if there is one.
        let liveSession: String?
        var manages: Bool { role == "owner" || role == "admin" }
    }

    struct Invite: Decodable { let title, description: String; let memberCount: Int }
    struct Link: Decodable { let url: String }

    /// One row per rider and model.
    struct Score: Decodable {
        let user, name, model: String
        let provisional: Bool
        let rides: Int
        let km: Double
        let score: Int?
    }

    struct PastRide: Decodable, Identifiable, Hashable {
        struct Rider: Decodable, Identifiable, Hashable {
            let user, name, ride: String
            let km: Double
            let durationS: Int
            var id: String { ride }
        }
        let session: String
        let startedMs: Int64
        let riders: [Rider]
        var id: String { session }
        var start: Date { Date(timeIntervalSince1970: Double(startedMs) / 1000) }
    }

    struct Blocked: Decodable, Identifiable, Hashable { let id, name: String }

    private struct Blocks: Decodable { let blocked: [Blocked] }
    private struct Code: Decodable { let code: String }
    private struct Started: Decodable { let id: String }
    private struct Groups: Decodable { let groups: [Summary] }
    private struct Board: Decodable { let riders: [Score] }
    private struct Past: Decodable { let sessions: [PastRide] }
    private struct Route: Decodable { let route: [[Double]] }

    // MARK: Calls

    func rename(_ name: String) async throws -> User { try await get("PATCH", "/me", ["display_name": name]) }
    func deleteAccount() async throws { try await run("DELETE", "/me") }

    func groups() async throws -> [Summary] { (try await get("GET", "/groups") as Groups).groups }
    func create(title: String, description: String) async throws -> Group { try await get("POST", "/groups", ["title": title, "description": description]) }
    func group(_ id: String) async throws -> Group { try await get("GET", "/groups/\(id)") }
    func edit(_ id: String, title: String, description: String) async throws { try await run("PATCH", "/groups/\(id)", ["title": title, "description": description]) }
    func delete(_ id: String) async throws { try await run("DELETE", "/groups/\(id)") }
    func leave(_ id: String) async throws { try await run("POST", "/groups/\(id)/leave") }
    func remove(_ user: String, from id: String) async throws { try await run("DELETE", "/groups/\(id)/members/\(user)") }
    func setRole(_ role: String, of user: String, in id: String) async throws { try await run("PUT", "/groups/\(id)/members/\(user)", ["role": role]) }
    func avatar(_ id: String) async throws -> Data { try await send("GET", "/groups/\(id)/avatar") }
    func setAvatar(_ id: String, _ jpeg: Data) async throws { _ = try await send("PUT", "/groups/\(id)/avatar", jpeg, "application/octet-stream") }

    func newLink(_ id: String) async throws -> String { (try await get("POST", "/groups/\(id)/link") as Link).url }
    func newCode(_ id: String) async throws -> String { (try await get("POST", "/groups/\(id)/code") as Code).code }
    func turnOffLinks(_ id: String) async throws { try await run("DELETE", "/groups/\(id)/link") }
    func invite(_ token: String) async throws -> Invite { try await follow("GET", token) }
    func join(_ token: String) async throws -> Group { try await follow("POST", token) }
    /// `token` is a link's or a short code. Not finding it gets its own words: a code read out at a stop is easy to mistype.
    private func follow<T: Decodable>(_ method: String, _ token: String) async throws -> T {
        do { return try await get(method, "/join/\(Self.safe(token))") } catch let e as APIError where e.status == 404 {
            throw APIError(status: 404, code: "no_invite")
        }
    }

    func scores(_ id: String) async throws -> [Score] { (try await get("GET", "/groups/\(id)/leaderboard") as Board).riders }
    func pastRides(_ id: String) async throws -> [PastRide] { (try await get("GET", "/groups/\(id)/rides") as Past).sessions }
    func route(_ id: String, _ session: String, _ r: PastRide.Rider) async throws -> [[Double]] {
        (try await get("GET", "/groups/\(id)/rides/\(session)/\(r.user)/\(r.ride)/route") as Route).route
    }
    func removeMyRide(_ id: String, _ session: String) async throws { try await run("DELETE", "/groups/\(id)/rides/\(session)") }

    func report(group: String, user: String?, reason: String) async throws { try await run("POST", "/reports", ["group": group, "user": user ?? NSNull(), "reason": reason]) }
    func block(_ user: String) async throws { try await run("PUT", "/blocks/\(user)") }
    func unblock(_ user: String) async throws { try await run("DELETE", "/blocks/\(user)") }
    func blocked() async throws -> [Blocked] { (try await get("GET", "/blocks") as Blocks).blocked }

    func startRide(_ group: String) async throws -> String { (try await get("POST", "/groups/\(group)/sessions") as Started).id }
    func joinRide(_ session: String) async throws { try await run("POST", "/sessions/\(session)/join") }
    func leaveRide(_ session: String) async throws { try await run("POST", "/sessions/\(session)/leave") }
    func endRide(_ session: String) async throws { try await run("POST", "/sessions/\(session)/end") }
    /// `field` is "lead" or "sweep"; nobody holds it when `user` is nil.
    func setRideRole(_ session: String, _ field: String, _ user: String?) async throws { try await run("PATCH", "/sessions/\(session)", [field: user ?? NSNull()]) }

    func putRide(_ id: String, _ ride: [String: Any]) async throws { try await run("PUT", "/rides/\(id)", ride) }
    func putSamples(_ id: String, rev: Int, _ blob: Data) async throws { _ = try await send("PUT", "/rides/\(id)/samples?rev=\(rev)", blob, "application/octet-stream") }
    func deleteRide(_ id: String) async throws { try await run("DELETE", "/rides/\(id)") }

    // MARK: Sending

    private static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 30
        return URLSession(configuration: c)
    }()

    private static let decoder: JSONDecoder = {
        let d = JSONDecoder()
        d.keyDecodingStrategy = .convertFromSnakeCase
        return d
    }()

    /// A code typed by hand must stay one part of the path.
    private static func safe(_ token: String) -> String { token.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "" }

    /// The two calls made without a session.
    func open<T: Decodable>(_ path: String, _ body: [String: Any]) async throws -> T {
        try Self.decoder.decode(T.self, from: try await once("POST", path, JSONSerialization.data(withJSONObject: body), "application/json", token: nil))
    }

    private func get<T: Decodable>(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws -> T {
        try Self.decoder.decode(T.self, from: try await send(method, path, body.map { try JSONSerialization.data(withJSONObject: $0) }))
    }

    private func run(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws {
        _ = try await send(method, path, body.map { try JSONSerialization.data(withJSONObject: $0) })
    }

    private func send(_ method: String, _ path: String, _ body: Data? = nil, _ type: String = "application/json") async throws -> Data {
        do {
            return try await once(method, path, body, type, token: account.keys?.token)
        } catch let e as APIError where e.status == 401 && account.exists {
            try await account.renew()
            return try await once(method, path, body, type, token: account.keys?.token)
        }
    }

    private func once(_ method: String, _ path: String, _ body: Data?, _ type: String, token: String?) async throws -> Data {
        guard let url = URL(string: account.base + path) else { throw APIError(status: 404, code: "bad_path") }
        var r = URLRequest(url: url)
        r.httpMethod = method
        r.httpBody = body
        r.setValue(type, forHTTPHeaderField: "Content-Type")
        if let token { r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (data, reply) = try await Self.session.data(for: r)
        let status = (reply as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            struct Refusal: Decodable { let error: String }
            throw APIError(status: status, code: (try? Self.decoder.decode(Refusal.self, from: data).error) ?? "http_\(status)")
        }
        return data
    }
}
