import Foundation
import XCTest
@testable import TwistgripGroups

/// What the server and the Android app agree on: the ride blob's shared test vector, the live frames in
/// `services/api/spec/live.md`, and the signal rules riders rely on when the connection comes and goes.
final class GroupContractTests: XCTestCase {
    private static let vectors = (0..<6).reduce(URL(fileURLWithPath: #filePath)) { u, _ in u.deletingLastPathComponent() }
        .appendingPathComponent("services/api/spec/vectors")

    func testReadsTheSharedBlobAndWritesItBack() throws {
        let xs = try XCTUnwrap(RideBlob.decode(Data(contentsOf: Self.vectors.appendingPathComponent("ride-1.tgs"))))
        XCTAssertEqual(xs.count, 3)
        XCTAssertEqual(xs[1].tMs, 1_700_000_001_000)
        XCTAssertEqual(xs[1].speedKmh, 42)
        XCTAssertNil(xs[1].rpm)
        XCTAssertEqual(xs[1].brake, true)
        XCTAssertEqual(xs[1].odoKm, 12345.2)
        XCTAssertEqual(xs[0].lat, 9.5)
        XCTAssertNil(xs[2].speedKmh)
        XCTAssertEqual(xs[2].engineTempRaw, 90)
        XCTAssertEqual(RideBlob.decode(try RideBlob.encode(xs)), xs)
        let long = try XCTUnwrap(RideBlob.decode(Data(contentsOf: Self.vectors.appendingPathComponent("score-1.tgs"))))
        XCTAssertGreaterThan(long.count, 60)
        XCTAssertEqual(RideBlob.decode(try RideBlob.encode(long)), long)
    }

    /// A rider without signal is where they were last heard from, and it says so, as on Android.
    func testAnOldPositionSaysHowOldItIs() {
        func r(_ status: LiveFrames.Status, _ age: Int?, _ gap: Int?, other: Bool = false) -> LiveRider {
            LiveRider(.init(short: 1, user: "u", name: "Asha", lead: true, sweep: false),
                      .init(short: 1, speedKmh: 40, status: status, fuelLow: false, otherRoad: other, ageS: age, gapM: gap), me: false)
        }
        XCTAssertEqual(r(.moving, 3, -1_200).gapText, "1.2 km behind")
        XCTAssertEqual(r(.moving, 3, -1_200).statusText, "40 km/h")
        let quiet = r(.noSignal, 190, -1_200)
        XCTAssertEqual(quiet.gapText, "Last seen 3 min ago, 1.2 km behind")
        XCTAssertEqual(quiet.whereText, "Last seen 3 min ago, 1.2 km behind you")
        XCTAssertEqual(quiet.statusText, "No signal")
        XCTAssertEqual(r(.noSignal, 120, 800, other: true).gapText, "Last seen 2 min ago, on another road, about 800 m away")
        XCTAssertEqual(r(.noSignal, 190, nil).statusText, "No signal for 3 min")
        XCTAssertEqual(r(.noSignal, nil, nil).statusText, "Not connected yet")
    }

    func testFramesAsTheSpecWritesThem() {
        XCTAssertEqual([UInt8](LiveFrames.state(speedKmh: 62, status: .moving, fuelLow: true, fix: (9.5, -1))),
                       [0x02, 62, 0, 0x81, 0x05, 0xA9, 0x95, 0xC0, 0xFF, 0x67, 0x69, 0x80])
        XCTAssertEqual([UInt8](LiveFrames.state(speedKmh: 0, status: .engineOff, fuelLow: false, fix: nil)), [0x02, 0, 2, 0])
        XCTAssertEqual([UInt8](LiveFrames.trail([.init(seq: 258, lat: 0, lon: 0)])), [0x03, 1, 0, 0, 1, 2] + [UInt8](repeating: 0, count: 8))
        XCTAssertEqual([UInt8](LiveFrames.signal(.help, id: 7, ageS: 300)), [0x04, 4, 0, 0, 0, 7, 1, 44])
        XCTAssertEqual([UInt8](LiveFrames.got(upto: 9)), [0x05, 0, 0, 0, 9])

        XCTAssertEqual(LiveFrames.read(Data([0x10, 0, 0, 0, 5, 3])), .welcome(acked: 5, you: 3))
        let id = [UInt8](0..<16)
        XCTAssertEqual(LiveFrames.read(Data([0x12, 1, 3, 2] + id + [5] + Array("Meera".utf8))),
                       .roster([.init(short: 3, user: "00010203-0405-0607-0809-0a0b0c0d0e0f", name: "Meera", lead: false, sweep: true)]))
        XCTAssertEqual(LiveFrames.read(Data([0x13, 2, 3, 40, 0, 1, 0, 4, 0xFF, 0xFF, 0xFF, 0x10, 4, 0, 3, 0, 0xFF, 0xFF, 0x7F, 0xFF, 0xFF, 0xFF])),
                       .room([.init(short: 3, speedKmh: 40, status: .moving, fuelLow: true, otherRoad: false, ageS: 4, gapM: -240),
                              .init(short: 4, speedKmh: 0, status: .noSignal, fuelLow: false, otherRoad: false, ageS: nil, gapM: nil)]))
        // The second signal is a kind from a newer server.
        XCTAssertEqual(LiveFrames.read(Data([0x15, 0, 0, 0, 2, 2, 3, 1, 0, 0, 0, 7, 0, 9, 1, 2, 4, 9, 0, 0, 0, 8, 0, 0, 0, 0])),
                       .signals(upto: 2, [.init(short: 3, kind: .fuel, id: 7, ageS: 9, gotBy: 1, outOf: 2)]))
        XCTAssertNil(LiveFrames.read(Data([0x13, 1, 3])), "cut short")
        XCTAssertNil(LiveFrames.read(Data([0x7F])), "a kind from a newer server")
    }

    func testASignalMadeOfflineGoesWhenTheRoomIsBack() {
        var b = SignalBook()
        let t = Date(timeIntervalSince1970: 1_000)
        XCTAssertEqual(b.tell(.fuel, id: 7, now: t), [], "no connection yet")
        XCTAssertEqual(b.mine?.sent, false)
        // The room's first list, without it: sent now, with its age.
        let back = b.heard(upto: 0, [], me: 1, name: { _ in nil }, now: t.addingTimeInterval(30))
        XCTAssertEqual(back.send, [LiveFrames.signal(.fuel, id: 7, ageS: 30)])
        _ = b.heard(upto: 1, [.init(short: 1, kind: .fuel, id: 7, ageS: 30, gotBy: 1, outOf: 2)], me: 1, name: { _ in nil }, now: t.addingTimeInterval(31))
        XCTAssertEqual(b.mine?.sent, true)
        XCTAssertEqual(b.mine?.gotBy, 1)
        XCTAssertEqual(b.takeBack(), [LiveFrames.signal(nil, id: 7, ageS: 0)])
        // An old list that still has it must not bring it back.
        _ = b.heard(upto: 1, [.init(short: 1, kind: .fuel, id: 7, ageS: 32, gotBy: 1, outOf: 2)], me: 1, name: { _ in nil }, now: t.addingTimeInterval(32))
        XCTAssertNil(b.mine)
    }

    func testACallForHelpIsNotCoveredByALesserSignal() {
        var b = SignalBook()
        let t = Date(timeIntervalSince1970: 1_000)
        let help = LiveFrames.Signal(short: 2, kind: .help, id: 1, ageS: 0, gotBy: 0, outOf: 0)
        let wait = LiveFrames.Signal(short: 3, kind: .wait, id: 2, ageS: 0, gotBy: 0, outOf: 0)
        XCTAssertEqual(b.heard(upto: 1, [help], me: 1, name: { $0 == 2 ? "Kabir" : nil }, now: t).fresh.map(\.name), ["Kabir"])
        XCTAssertEqual(b.heard(upto: 2, [help, wait], me: 1, name: { _ in "Anu" }, now: t.addingTimeInterval(5)).fresh.map(\.kind), [.wait], "heard once each")
        XCTAssertEqual(b.news?.kind, .help)
        XCTAssertTrue(b.others[2]!.stands(t.addingTimeInterval(3_600)), "until taken back")
        XCTAssertFalse(b.others[3]!.stands(t.addingTimeInterval(400)), "five minutes")
    }
}
