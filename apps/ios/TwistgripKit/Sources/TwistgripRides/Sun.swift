import Foundation

/// Whether the sun is up at a place and time, worked out on the phone from the US Naval Observatory's short formula for
/// the sun's position. Good to about a minute this century. Hills and tall buildings are not in it. Android's `Sun`.
public enum Sun {
    /// 1 January 2000, noon UTC, which the formula counts days from.
    private static let j2000 = 946_728_000.0
    /// Sunset is when the top edge of the sun goes: half its width, and what the air bends the light.
    private static let horizonDeg = -0.833

    public static func isUp(_ at: Date, lat: Double, lon: Double) -> Bool {
        func rad(_ deg: Double) -> Double { deg * .pi / 180 }
        let d = (at.timeIntervalSince1970 - j2000) / 86_400
        let g = rad(357.529 + 0.98560028 * d)
        let l = rad(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
        let e = rad(23.439 - 0.00000036 * d)
        let rightAscension = atan2(cos(e) * sin(l), cos(l))
        let declination = asin(sin(e) * sin(l))
        let hourAngle = rad((18.697374558 + 24.06570982441908 * d) * 15 + lon) - rightAscension
        let height = asin(sin(rad(lat)) * sin(declination) + cos(rad(lat)) * cos(declination) * cos(hourAngle))
        return height * 180 / .pi > horizonDeg
    }
}
