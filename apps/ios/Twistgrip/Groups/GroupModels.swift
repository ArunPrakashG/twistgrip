import Foundation
import SwiftData

/// A group ride this rider tapped into. A ride recorded while it was on is what the group gets.
@Model
final class GroupSession {
    /// The server's id.
    var id: String
    var groupID: String
    var title: String
    var joinedAt: Date
    /// Nil while the rider is in it.
    var leftAt: Date?

    init(id: String, groupID: String, title: String, joinedAt: Date) {
        self.id = id
        self.groupID = groupID
        self.title = title
        self.joinedAt = joinedAt
    }
}

/// A position waiting for the room, about one each 100 m. They're kept until the group ride is over, because a server
/// that restarted asks for them again.
@Model
final class TrailPoint {
    var session: String
    /// Counts up from 1, in the order of the road.
    var seq: Int
    var lat: Double
    var lon: Double

    init(session: String, seq: Int, lat: Double, lon: Double) {
        self.session = session
        self.seq = seq
        self.lat = lat
        self.lon = lon
    }
}
