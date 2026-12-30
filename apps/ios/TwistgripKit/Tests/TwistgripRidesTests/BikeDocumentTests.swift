import XCTest
@testable import TwistgripRides

/// A document from the day it is added to the day after it ran out, with made-up dates.
final class BikeDocumentTests: XCTestCase {
    private let india = TimeZone(identifier: "Asia/Kolkata")!
    private func day(_ y: Int, _ m: Int, _ d: Int) -> CalendarDay { CalendarDay(year: y, month: m, day: d) }
    private func at(_ d: CalendarDay, _ hour: Int) -> Date { d.at(hour: hour, in: india) }
    private func slots(_ d: BikeDocument, _ now: Date) -> [String] { d.reminders(after: now, in: india).map { "\($0.slot.rawValue) \($0.day.text)" } }

    func testAReminderShowsOnThePickedDayAndTheLastDay() {
        var d = BikeDocument(kind: .insurance, bikeKey: "a", until: day(2027, 1, 14))
        let added = at(day(2026, 11, 2), 18)
        XCTAssertEqual(slots(d, added), ["first 15 Dec 2026", "last 14 Jan 2027"])
        XCTAssertEqual(d.nextLine(now: added, in: india), "Next on 15 Dec")

        let first = day(2026, 12, 15)
        XCTAssertEqual(d.reminderTitle(on: first), "Insurance runs out in 30 days")
        XCTAssertEqual(d.reminderText(on: first, whose: "Your RTR 310."), "Your RTR 310. Valid until 14 Jan 2027.")
        XCTAssertEqual(slots(d, at(first, 10)), ["last 14 Jan 2027"], "shown at ten, so no longer to come")
        XCTAssertEqual(d.nextLine(now: at(first, 11), in: india), "Next on the last day, 14 Jan 2027")

        // "Remind me in a week", two days after it showed.
        XCTAssertTrue(d.offersAgain(on: first))
        d.remindAgain(day(2026, 12, 17))
        XCTAssertEqual(slots(d, at(day(2026, 12, 17), 12)), ["again 24 Dec 2026", "last 14 Jan 2027"])
        XCTAssertEqual(d.reminderTitle(on: day(2026, 12, 24)), "Insurance runs out in 21 days")

        let last = day(2027, 1, 14)
        XCTAssertFalse(d.offersAgain(on: day(2027, 1, 7)))
        XCTAssertEqual(d.reminderTitle(on: last), "Insurance runs out today")
        XCTAssertEqual(d.reminderText(on: last, whose: "Amma's Ronin."), "Amma's Ronin.")
        XCTAssertEqual(slots(d, at(last, 10)), [])
        XCTAssertEqual(d.nextLine(now: at(last, 10), in: india), "No more reminders for this date")

        // Renewed: the week asked for belonged to the old date.
        d.set(until: day(2028, 1, 14))
        XCTAssertNil(d.againOn)
        XCTAssertEqual(slots(d, at(last, 11)), ["first 15 Dec 2027", "last 14 Jan 2028"])
        d.set(remindDays: 0)
        XCTAssertEqual(slots(d, at(last, 11)), [])
        XCTAssertEqual(d.nextLine(now: at(last, 11), in: india), "No reminder is set")
    }

    func testOnlyWhatIsStillAheadIsScheduled() {
        // Added with ten days left: the 30-day reminder was already past, so it stays quiet.
        var d = BikeDocument(kind: .puc, bikeKey: "a", until: day(2027, 3, 11))
        XCTAssertEqual(slots(d, at(day(2027, 3, 1), 9)), ["last 11 Mar 2027"])
        // The button tapped with five days left, or on the day itself, does nothing.
        d.remindAgain(day(2027, 3, 6))
        d.remindAgain(day(2027, 3, 11))
        XCTAssertNil(d.againOn)
        // Eight days left: a week from then is the day before the last.
        d.remindAgain(day(2027, 3, 3))
        XCTAssertEqual(slots(d, at(day(2027, 3, 3), 12)), ["again 10 Mar 2027", "last 11 Mar 2027"])
        XCTAssertEqual(slots(BikeDocument(kind: .rc, bikeKey: "a"), at(day(2027, 3, 3), 12)), [])
    }

    func testHowItStandsAndWhatItSays() {
        let d = BikeDocument(kind: .puc, bikeKey: "a", until: day(2026, 12, 18), remindDays: 15)
        XCTAssertEqual(d.standing(day(2026, 12, 2)), .fine)
        XCTAssertEqual(d.standing(day(2026, 12, 3)), .runningOut)
        XCTAssertEqual(d.runsOut(day(2026, 12, 3)), "Runs out in 15 days")
        XCTAssertEqual(d.runsOut(day(2026, 12, 17)), "Runs out tomorrow")
        XCTAssertEqual(d.standing(day(2026, 12, 18)), .runningOut, "valid on its last day")
        XCTAssertEqual(d.standing(day(2026, 12, 19)), .ranOut)
        XCTAssertEqual(d.runsOut(day(2026, 12, 19)), "Ran out on 18 Dec")
        XCTAssertEqual(d.runsOut(day(2027, 1, 2)), "Ran out on 18 Dec 2026")
        XCTAssertNil(BikeDocument(kind: .rc, bikeKey: "a").runsOut(day(2026, 12, 19)))
    }

    func testTheOnesRunningOutComeFirstAndALicenceIsForEveryBike() {
        let today = day(2026, 12, 30)
        let all = [
            BikeDocument(kind: .other, name: " Loan papers ", bikeKey: "a"),
            BikeDocument(kind: .licence, bikeKey: "a", until: day(2039, 5, 2)),
            BikeDocument(kind: .rc, bikeKey: "a"),
            BikeDocument(kind: .insurance, bikeKey: "a", until: day(2027, 1, 14)),
            BikeDocument(kind: .puc, bikeKey: "a", until: day(2026, 12, 18)),
            BikeDocument(kind: .insurance, bikeKey: "b", until: day(2027, 9, 1)),
        ]
        XCTAssertEqual(all.under("a", today: today).map(\.title), ["PUC", "Insurance", "RC", "Driving licence", "Loan papers"])
        XCTAssertEqual(all.under("b", today: today).map(\.title), ["Insurance", "Driving licence"])
    }

    func testWhatCanBeKeptAndWhatItsCopyIsCalled() {
        XCTAssertFalse(BikeDocument.enough(.insurance, until: nil, hasCopy: true))
        XCTAssertTrue(BikeDocument.enough(.insurance, until: day(2027, 1, 14), hasCopy: false))
        XCTAssertFalse(BikeDocument.enough(.rc, until: nil, hasCopy: false))
        XCTAssertTrue(BikeDocument.enough(.rc, until: nil, hasCopy: true))
        XCTAssertEqual(BikeDocument(kind: .licence, bikeKey: "a").fileName(pdf: true), "Driving licence.pdf")
        XCTAssertEqual(BikeDocument(kind: .other, name: "../Loan: 2/3", bikeKey: "a").fileName(pdf: false), "Loan  2 3.jpg")
        XCTAssertEqual(BikeDocument(kind: .other, name: "???", bikeKey: "a").fileName(pdf: false), "Document.jpg")
        XCTAssertEqual(BikeDocument(kind: .other, name: "  ", bikeKey: "a").title, "Other document")
    }

    func testADayIsTheSameDayEverywhereAndSurvivesBeingKept() throws {
        // Midnight in India is still the evening before in London.
        XCTAssertEqual(CalendarDay(at(day(2026, 12, 31), 23), in: india), day(2026, 12, 31))
        XCTAssertEqual(CalendarDay(at(day(2027, 1, 1), 0), in: india), day(2027, 1, 1))
        XCTAssertEqual(CalendarDay(at(day(2027, 1, 1), 0), in: TimeZone(secondsFromGMT: 0)!), day(2026, 12, 31))
        XCTAssertEqual(day(2028, 2, 28).adding(2), day(2028, 3, 1))
        XCTAssertEqual(CalendarDay(year: 1969, month: 12, day: 31).number, -1)

        var d = BikeDocument(kind: .insurance, bikeKey: "a", until: day(2027, 1, 14), remindDays: 7)
        d.file = d.fileName(pdf: true)
        XCTAssertEqual(try JSONDecoder().decode([BikeDocument].self, from: JSONEncoder().encode([d])), [d])
    }
}
