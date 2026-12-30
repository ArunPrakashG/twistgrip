import XCTest
@testable import TwistgripRides

/// The picture of a month and of a year, from a rider's first ride in October to the January after.
final class RidePictureTests: XCTestCase {
    private let cal = RidePicture.calendar(TimeZone(identifier: "Asia/Kolkata")!)

    private func at(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 8) -> Date { cal.date(from: DateComponents(year: y, month: m, day: d, hour: h))! }

    private func ride(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 8, km: Double, min: Double = 60, top: Int = 80, fuel: Int? = nil) -> RidePicture.Ride {
        .init(start: at(y, m, d, h), km: km, seconds: min * 60, topKmh: top, fuelPct: fuel)
    }

    /// 100 km over three rides in October, 210 km over two in December, on a tank of 0.11 L a point.
    private var logbook: [RidePicture.Ride] {
        [ride(2026, 10, 4, km: 40, fuel: 12), ride(2026, 10, 4, 18, km: 30, top: 121, fuel: 8), ride(2026, 10, 20, km: 30),
         ride(2026, 12, 1, 0, km: 200, min: 300, fuel: 50), ride(2026, 12, 31, 23, km: 10)]
    }

    private func figures(_ year: Int, _ month: Int?, _ rides: [RidePicture.Ride], today: Date, pump: Double? = nil, price: Double? = nil) -> PictureFigures? {
        RidePicture.figures(year: year, month: month, every: rides, today: today, pumpKmpl: pump, price: price, litresPerPoint: 0.11, calendar: cal)
    }

    func testAYearThatBeganInOctober() throws {
        let y = try XCTUnwrap(figures(2026, nil, logbook, today: at(2027, 1, 2), price: 100))
        XCTAssertEqual(y.km, 310, accuracy: 0.001)
        XCTAssertEqual(y.rides, 5)
        XCTAssertEqual(y.days, [1004, 1020, 1201, 1231], "a ride just after midnight and one just before it stay on their own days")
        XCTAssertEqual(y.longestKm, 200, "a day's rides count together")
        XCTAssertEqual(y.best, 12)
        XCTAssertEqual(y.covers, "Since 4 Oct")
        // 270 km on 70 points of the gauge; the 40 km it wasn't read for go at the same mileage.
        let kmpl = 270 / 7.7
        XCTAssertEqual(try XCTUnwrap(y.kmpl), kmpl, accuracy: 0.001)
        XCTAssertEqual(try XCTUnwrap(y.fuelRs), (7.7 + 40 / kmpl) * 100, accuracy: 0.001)

        var o = PictureOptions()
        XCTAssertEqual(RidePicture.tiles(y, o).map { "\($0.value) \($0.label)" },
                       ["5 RIDES", "4 DAYS RIDDEN", "200 km LONGEST DAY", "9 h 00 RIDING", "35.1 KM/L", "Dec BEST MONTH"], "speed and money are off to start with")
        o.mileage = false; o.best = false; o.top = true; o.fuel = true
        XCTAssertEqual(RidePicture.tiles(y, o).suffix(2).map { "\($0.value) \($0.label)" }, ["121 TOP KM/H", "≈ ₹ 884 FUEL"])

        XCTAssertEqual(try XCTUnwrap(figures(2026, nil, logbook, today: at(2026, 12, 31))).covers, "Since 4 Oct · So far")
        // The year after the first one is whole, even with nothing ridden in January.
        XCTAssertNil(try XCTUnwrap(figures(2027, nil, logbook + [ride(2027, 3, 1, km: 5)], today: at(2028, 1, 1))).covers)
    }

    func testAMonth() throws {
        let m = try XCTUnwrap(figures(2026, 10, logbook, today: at(2026, 10, 30)))
        XCTAssertEqual(m.name, "October")
        XCTAssertEqual(m.longestKm, 40, "a month names its longest ride, not its longest day")
        XCTAssertNil(m.best)
        XCTAssertNil(m.covers)
        XCTAssertNil(m.fuelRs, "no price set")
        XCTAssertEqual(RidePicture.tiles(m, .init()).map(\.label), ["RIDES", "DAYS RIDDEN", "LONGEST", "RIDING", "KM/L"])
        XCTAssertNil(figures(2026, 11, logbook, today: at(2026, 12, 1)), "nothing ridden, no picture")
    }

    func testWhatTheGaugeCantSay() throws {
        // Two points are rounding: no mileage, and the cost comes from the pump's.
        let few = [ride(2026, 5, 1, km: 15, fuel: 1), ride(2026, 5, 2, km: 15, fuel: 1)]
        let f = try XCTUnwrap(figures(2026, 5, few, today: at(2026, 5, 3), pump: 30, price: 100))
        XCTAssertNil(f.kmpl)
        XCTAssertEqual(try XCTUnwrap(f.fuelRs), 100, accuracy: 0.001)
        XCTAssertNil(try XCTUnwrap(figures(2026, 5, few, today: at(2026, 5, 3), price: 100)).fuelRs, "nothing to work litres out from")
        // 300 km on three points can't be right.
        XCTAssertNil(try XCTUnwrap(figures(2026, 5, [ride(2026, 5, 1, km: 300, fuel: 3)], today: at(2026, 5, 3))).kmpl)
    }

    func testWhenItIsOffered() throws {
        func offer(_ today: Date, opened: Set<String> = [], _ rides: [RidePicture.Ride]? = nil) -> RidePicture.Offer? {
            RidePicture.offer(rides ?? logbook, today: today, bike: "a", opened: opened, calendar: cal)
        }
        XCTAssertEqual(offer(at(2026, 11, 7))?.title, "October is ready to share")
        XCTAssertNil(offer(at(2026, 11, 8)), "for a week")
        XCTAssertNil(offer(at(2026, 12, 3)), "November wasn't ridden")
        XCTAssertNil(offer(at(2026, 12, 24)))
        XCTAssertEqual(offer(at(2026, 12, 25))?.title, "Your 2026 so far")
        let jan = try XCTUnwrap(offer(at(2027, 1, 1, 0)))
        XCTAssertEqual(jan.title, "Your 2026 is ready to share", "the year takes the place of December")
        XCTAssertEqual(jan.detail, "310 km over 5 rides")
        XCTAssertNotNil(offer(at(2027, 1, 31, 23)))
        XCTAssertNil(offer(at(2027, 2, 1)), "January wasn't ridden, and the year has had its month")

        let early = RidePicture.key(year: 2026, month: nil, soFar: true, bike: "a"), whole = RidePicture.key(year: 2026, month: nil, soFar: false, bike: "a")
        XCTAssertNil(offer(at(2026, 12, 28), opened: [early]))
        XCTAssertNotNil(offer(at(2027, 1, 2), opened: [early]), "the finished year is another picture")
        XCTAssertNil(offer(at(2027, 1, 2), opened: [whole]))
        XCTAssertNotNil(RidePicture.offer(logbook, today: at(2027, 1, 2), bike: "b", opened: [whole], calendar: cal), "each bike has its own")
        XCTAssertNil(offer(at(2027, 1, 2), []))

        XCTAssertEqual(RidePicture.currentYear(logbook, today: at(2027, 1, 31), calendar: cal), 2026)
        XCTAssertEqual(RidePicture.currentYear(logbook, today: at(2027, 2, 1), calendar: cal), 2027)
        XCTAssertEqual(RidePicture.currentYear([], today: at(2027, 1, 31), calendar: cal), 2027)
    }

    func testTextAndCalendar() {
        XCTAssertEqual([0.44, 9.94, 9.96, 999.6, 12_345.4, 1_234_567].map(RidePicture.distance), ["0.4", "9.9", "10", "1,000", "12,345", "1,234,567"])
        XCTAssertEqual(RidePicture.riding(59 * 60 + 40, wholeHours: true), "1 h 00")
        XCTAssertEqual(RidePicture.riding(47 * 60, wholeHours: false), "47 min")
        XCTAssertEqual(RidePicture.riding(31.1 * 3600, wholeHours: false), "31 h 06")
        XCTAssertEqual(RidePicture.riding(1_234.6 * 3600, wholeHours: true), "1,235 h")
        // 1 March 2026 was a Sunday, 1 June 2026 a Monday; February 2028 has 29 days.
        XCTAssertEqual(RidePicture.cells(year: 2026, month: 3, calendar: cal).first, 6)
        XCTAssertEqual(RidePicture.cells(year: 2026, month: 3, calendar: cal).last, 36)
        XCTAssertEqual(RidePicture.cells(year: 2026, month: 6, calendar: cal).first, 0)
        XCTAssertEqual(RidePicture.cells(year: 2028, month: 2, calendar: cal).count, 29)
    }
}
