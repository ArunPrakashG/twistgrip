import Foundation
import XCTest
@testable import TwistgripRides

/// The expected text is what Android's `RideFiles.writeGpx` and `writeCsv` write for the same samples. Change both
/// apps together.
final class RideExportTests: XCTestCase {
    // 2026-12-15 02:40:00 UTC, an invented ride on the demo loop.
    let start: Int64 = 1_797_302_400_000
    lazy var samples: [ExportSample] = [
        ExportSample(tMs: start, speedKmh: 0, rpm: 1450, throttlePct: 6, gear: 0, brake: false, fuelPct: 64, odoKm: 1234.5,
                     lat: 12.9716, lon: 77.5946, altM: 920.04),
        ExportSample(tMs: start + 1_250, speedKmh: 36, rpm: 5200, throttlePct: 40, gear: 2, brake: true, fuelPct: 64, odoKm: 1234.56,
                     lat: 12.97161234, lon: 77.59475),
        // No fix this second: left out of the GPX, empty cells in the CSV.
        ExportSample(tMs: start + 2_000, speedKmh: 40, rpm: nil, throttlePct: nil, gear: 3),
    ]

    func testGpxMatchesAndroid() {
        let expected = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="Twistgrip" xmlns="http://www.topografix.com/GPX/1/1">
          <metadata><name>Home to &lt;Hills&gt; &amp; back</name><link href="https://twistgrip.arunprakashg.com"><text>Twistgrip</text></link><time>2026-12-15T02:40:00Z</time></metadata>
          <trk>
            <name>Home to &lt;Hills&gt; &amp; back</name>
            <desc>Apache RTR 310, logged with Twistgrip</desc>
            <trkseg>
              <trkpt lat="12.971600" lon="77.594600"><ele>920.0</ele><time>2026-12-15T02:40:00Z</time><extensions><speed>0.00</speed></extensions></trkpt>
              <trkpt lat="12.971612" lon="77.594750"><time>2026-12-15T02:40:01.250Z</time><extensions><speed>10.00</speed></extensions></trkpt>
            </trkseg>
          </trk>
        </gpx>

        """
        XCTAssertEqual(RideExport.gpx(title: "Home to <Hills> & back", bike: "Apache RTR 310", startMs: start, samples: samples), expected)
    }

    func testCsvMatchesAndroid() {
        let expected = """
        t_ms,speed_kmh,rpm,throttle_pct,gear,brake,fuel_pct,odo_km,lat,lon,alt_m
        1797302400000,0,1450,6,0,0,64,1234.5,12.971600,77.594600,920.0
        1797302401250,36,5200,40,2,1,64,1234.6,12.971612,77.594750,
        1797302402000,40,,,3,,,,,,

        """
        XCTAssertEqual(RideExport.csv(samples: samples), expected)
    }

    /// Each expected value was printed by Java's String.format(Locale.US, ...).
    func testRoundsLikeJava() {
        XCTAssertEqual(RideExport.fixed(920.25, 1), "920.3")   // C's printf gives 920.2
        XCTAssertEqual(RideExport.fixed(0.15, 1), "0.2")
        XCTAssertEqual(RideExport.fixed(12.9716, 6), "12.971600")
        XCTAssertEqual(RideExport.fixed(-0.04, 1), "-0.0")
        XCTAssertEqual(RideExport.fixed(-33.8688197, 6), "-33.868820")
        XCTAssertEqual(RideExport.fixed(0, 2), "0.00")
        XCTAssertEqual(RideExport.fixed(1e-7, 6), "0.000000")
    }

    func testNames() {
        let utc = TimeZone(identifier: "UTC")!
        XCTAssertEqual(RideExport.baseName(start: Date(timeIntervalSince1970: 1_797_302_400), timeZone: utc), "twistgrip-ride-20261215-0240")
        XCTAssertEqual(RideExport.instant(0), "1970-01-01T00:00:00Z")
        XCTAssertEqual(RideExport.instant(1_797_302_400_007), "2026-12-15T02:40:00.007Z")
        XCTAssertFalse(RideExport.hasRoute([samples[2]]))
        XCTAssertTrue(RideExport.hasRoute(samples))
    }
}
