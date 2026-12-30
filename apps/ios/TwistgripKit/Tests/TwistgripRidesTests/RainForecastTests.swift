import XCTest
@testable import TwistgripRides

final class RainForecastTests: XCTestCase {
    /// 1:40 PM in India, and the hours Open-Meteo stamps from 1 PM on.
    private let now = Date(timeIntervalSince1970: 1_798_704_600)

    private func answer(_ chances: String, from: Int = 1_798_702_200) -> Data {
        let times = (0..<7).map { String(from + $0 * 3600) }.joined(separator: ",")
        return Data(#"{"utc_offset_seconds":19800,"hourly":{"time":[\#(times)],"precipitation_probability":[\#(chances)]}}"#.utf8)
    }

    func testSixHoursFromNowAndWhenRainStarts() throws {
        // The first value is for the hour that has just ended.
        let f = try XCTUnwrap(RainForecast(answer: answer("90,10,20,40,70,80,60"), at: now))
        XCTAssertEqual(f.hours.map(\.pct), [10, 20, 40, 70, 80, 60])
        XCTAssertEqual(f.hours.first?.start, Date(timeIntervalSince1970: 1_798_702_200))
        XCTAssertEqual(f.rain?.pct, 70)
        XCTAssertEqual(f.rain?.start, Date(timeIntervalSince1970: 1_798_702_200 + 3 * 3600))
        XCTAssertTrue(f.fresh(at: now.addingTimeInterval(3599)))
        XCTAssertFalse(f.fresh(at: now.addingTimeInterval(3600)))
        XCTAssertFalse(f.fresh(at: now.addingTimeInterval(-1)))
    }

    func testDryAndUnreadable() {
        XCTAssertNil(RainForecast(answer: answer("0,10,20,40,49,null,30"), at: now)?.rain)
        XCTAssertEqual(RainForecast(answer: answer("0,10,20,40,49,null,30"), at: now)?.hours[4].pct, .some(nil))
        XCTAssertNil(RainForecast(answer: answer("null,null,null,null,null,null,null"), at: now))
        XCTAssertNil(RainForecast(answer: Data("<html>".utf8), at: now))
    }

    func testOnlyARoughAreaIsAsked() {
        XCTAssertEqual(RainForecast.question(lat: 28.61394, lon: -77.20902)?.absoluteString,
                       "https://api.open-meteo.com/v1/forecast?latitude=28.6&longitude=-77.2&hourly=precipitation_probability&forecast_hours=7&timeformat=unixtime&timezone=auto")
    }
}
