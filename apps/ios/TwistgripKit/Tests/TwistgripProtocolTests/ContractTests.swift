import Foundation
import XCTest
@testable import TwistgripProtocol

/// The Swift protocol must read the bike exactly as the Android app does. The fixtures in
/// `shared/protocol-fixtures` were written by the Kotlin core (see its README); these tests replay them here.
final class ContractTests: XCTestCase {
    private static let repo = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    private func lines(_ path: String) throws -> [Substring] {
        let text = try String(contentsOf: Self.repo.appendingPathComponent(path), encoding: .utf8)
        return text.split(separator: "\n").filter { !$0.hasPrefix("#") }
    }

    private func hex(_ s: some StringProtocol) -> [UInt8] { s.split(separator: " ").compactMap { UInt8($0, radix: 16) } }

    /// The demo bike sends the same bytes on both platforms.
    func testDemoRideMatchesKotlin() throws {
        let expected = try lines("shared/protocol-fixtures/demo-ride-1min.txt")
        let frames = DemoRide.frames(minutes: 1)
        XCTAssertEqual(frames.count, expected.count)
        for (i, (f, line)) in zip(frames, expected).enumerated() {
            let parts = line.split(separator: " ", maxSplits: 1)
            XCTAssertEqual(Int((f.at * 1000).rounded()), Int(parts[0]), "offset of frame \(i)")
            XCTAssertEqual(f.bytes, hex(parts[1]), "bytes of frame \(i)")
            if f.bytes != hex(parts[1]) { return }
        }
    }

    func testDemoRideDecodesLikeKotlin() throws {
        try checkDecoded(DemoRide.frames(minutes: 1), against: "shared/protocol-fixtures/demo-ride-1min.decoded.txt")
    }

    /// A real ride capture from the bike, decoded on both platforms.
    func testCaptureDecodesLikeKotlin() throws {
        let text = try String(contentsOf: Self.repo.appendingPathComponent("research/captures/guided.out"), encoding: .utf8)
        let frames = CaptureReader.parse(text)
        XCTAssertGreaterThan(frames.count, 1000)
        try checkDecoded(frames, against: "shared/protocol-fixtures/guided.decoded.txt")
    }

    private func checkDecoded(_ frames: [TimedFrame], against path: String) throws {
        let expected = try lines(path)
        var t = Telemetry()
        var ok = 0
        var row = 0
        for (i, f) in frames.enumerated() {
            if FrameDecoder.decode(f.bytes, into: &t, at: Date(timeIntervalSince1970: f.at)) { ok += 1 }
            guard (i + 1) % 100 == 0 || i == frames.count - 1 else { continue }
            let p = expected[row].split(separator: " ")
            XCTAssertEqual(Int(p[0]), i + 1)
            XCTAssertEqual(Int(p[1]), ok, "accepted frames after \(i + 1)")
            XCTAssertEqual(p[2].split(separator: ",").map { Int($0)! }, t.values, "fields after \(i + 1)")
            XCTAssertEqual(String(p[3]), t.vin ?? "-")
            XCTAssertEqual(String(p[4]), t.clusterMAC ?? "-")
            row += 1
        }
        XCTAssertEqual(row, expected.count)
    }

    /// The handlebar buttons sit in 5A 10, and the voice bits differ per bike.
    func testHandlebarMatchesKotlin() throws {
        for line in try lines("shared/protocol-fixtures/handlebar.txt") {
            let p = line.split(separator: " ", maxSplits: 3)
            var t = Telemetry()
            XCTAssertTrue(FrameDecoder.decode(hex(p[3]), into: &t, at: Date(), model: Models.byID(String(p[0]))))
            XCTAssertEqual(t[Field.handlebar], Int(p[2])!, String(line))
        }
    }

    /// A gear the bike doesn't have is no reading, and the top gear differs per bike.
    func testGearMatchesKotlin() throws {
        for line in try lines("shared/protocol-fixtures/gear.txt") {
            let p = line.split(separator: " ", maxSplits: 3)
            var t = Telemetry()
            XCTAssertTrue(FrameDecoder.decode(hex(p[3]), into: &t, at: Date(), model: Models.byID(String(p[0]))))
            XCTAssertEqual(t[Field.gear], Int(p[2])!, String(line))
        }
    }

    /// The Ronin keeps some values in other places than the Apaches.
    func testRoninMatchesKotlin() throws {
        var t = Telemetry()
        for line in try lines("shared/protocol-fixtures/ronin.txt") {
            let p = line.split(separator: " ", maxSplits: 1)
            XCTAssertTrue(FrameDecoder.decode(hex(p[1]), into: &t, at: Date(), model: Models.ronin))
            XCTAssertEqual(t.values.map(String.init).joined(separator: ","), String(p[0]), String(line))
        }
    }

    /// The scooters' frames have no checksum, so which ones count matters as much as what they say.
    func testScootersMatchKotlin() throws {
        var t = Telemetry()
        var id = ""
        for line in try lines("shared/protocol-fixtures/scooter.txt") {
            let p = line.split(separator: " ", maxSplits: 3)
            if String(p[0]) != id { t = Telemetry(); id = String(p[0]) }
            XCTAssertEqual(FrameDecoder.decode(hex(p[3]), into: &t, at: Date(), model: Models.byID(id)), p[1] == "true", String(line))
            XCTAssertEqual(t.values.map(String.init).joined(separator: ","), String(p[2]), String(line))
        }
        XCTAssertEqual(id, "ntorq")
    }

    /// The keep-alive is the frame Twistgrip writes most; it must match Android byte for byte.
    func testKeepAliveMatchesKotlin() throws {
        for line in try lines("shared/protocol-fixtures/keep-alive.txt") {
            let p = line.split(separator: " ", maxSplits: 9)
            let layout: ModelProfile.StatusLayout
            switch p[8] {
            case "CALL_STATE_AT_15": layout = .callStateAt15
            case "NO_CALL_STATE": layout = .noCallState
            case "SCOOTER": layout = .scooter
            case "ZEST": layout = .zest
            default: layout = .callStateAt18
            }
            let f = Frame.phoneStatus(hour24: Int(p[0])!, minute: Int(p[1])!, second: Int(p[2])!, day: Int(p[3])!,
                                      month: Int(p[4])!, year: Int(p[5])!, callStatus: UInt8(p[6])!,
                                      missedCalls: Int(p[7])!, layout: layout)
            XCTAssertEqual(f, hex(p[9]), String(line))
        }
    }
}

final class FrameTests: XCTestCase {
    func testXorRoundTrips() {
        var f = FrameBuilder.live(speedKmh: 58, odoDeciKm: 123_456, fuelPct: 64, topSpeedKmh: 101,
                                  throttlePct: 40, zeroTo60DeciS: 48, avgKmpl: 34, rpm: 7_200)
        let plain = f
        Frame.xor(&f)
        XCTAssertNotEqual(f, plain)
        Frame.xor(&f)
        XCTAssertEqual(f, plain)
        XCTAssertTrue(Frame.checksumOK(plain))
    }

    func testCorruptFrameLeavesTelemetryAlone() {
        var t = Telemetry()
        var f = FrameBuilder.live(speedKmh: 58, odoDeciKm: 1, fuelPct: 64, topSpeedKmh: 101,
                                  throttlePct: 40, zeroTo60DeciS: 48, avgKmpl: 34, rpm: 7_200)
        f[5] ^= 0x01
        XCTAssertFalse(FrameDecoder.decode(f, into: &t, at: Date()))
        XCTAssertEqual(t, Telemetry())
    }

    /// Twistgrip writes only the keep-alive and display frames.
    func testOnlyAllowedWrites() {
        for f in [Frame.phoneStatus(at: Date()), ClusterFrames.riderName("Raj"), ClusterFrames.navOff] { XCTAssertTrue(ClusterFrames.mayWrite(f)) }
        for start in [0x5A, 0x5B, 0x9A] as [UInt8] {
            for id in UInt8.min...UInt8.max where ![[0x5B, 0x4A], [0x5B, 0x52], [0x5A, 0x4E]].contains([start, id]) {
                XCTAssertFalse(ClusterFrames.mayWrite([start, id] + [UInt8](repeating: 0, count: 18)))
            }
        }
        XCTAssertEqual(Models.all.filter(\.clusterFeatures), [Models.rtr310])
        XCTAssertEqual(Array(Frame.phoneStatus(at: Date()).prefix(2)), [0x5B, 0x4A])
        XCTAssertEqual(Array(ClusterFrames.riderName("Raj").prefix(2)), [0x5B, 0x52])
    }

    func testClusterText() {
        XCTAssertEqual(ClusterFrames.clusterText("  Raj   Menon! 🏍️ "), "Raj Menon")
        XCTAssertEqual(ClusterFrames.clusterText("A very long rider name here"), "A very long rider")
    }
}
