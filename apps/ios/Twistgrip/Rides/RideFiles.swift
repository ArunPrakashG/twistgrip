import CoreTransferable
import Foundation
import TwistgripRides
import UniformTypeIdentifiers

/// The samples of one ride as the export files carry them.
enum RideRows {
    @MainActor
    static func of(_ ride: Ride, _ samples: [RideSample]) -> (title: String, startMs: Int64, name: String, rows: [ExportSample]) {
        let start = ride.start.timeIntervalSince1970
        let rows = samples.map { s in
            ExportSample(tMs: Int64(((start + s.t) * 1000).rounded()), speedKmh: s.speedKmh, rpm: s.rpm, throttlePct: s.throttlePct,
                         gear: s.gear, brake: s.brake, fuelPct: s.fuelPct, odoKm: s.odoKm, lat: s.lat, lon: s.lon, altM: s.altM)
        }
        return (ride.title, Int64((start * 1000).rounded()), RideExport.baseName(start: ride.start), rows)
    }

    /// Writes a file named for what it holds, ready for the share sheet.
    static func file(_ name: String, _ text: String) throws -> SentTransferredFile { try file(name, Data(text.utf8)) }

    static func file(_ name: String, _ data: Data) throws -> SentTransferredFile {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("exports", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let url = dir.appendingPathComponent(name)
        try data.write(to: url, options: .atomic)
        return SentTransferredFile(url)
    }
}

/// The ride's route as GPX, made when the rider shares it. Text from `RideExport`, the same as Android writes.
struct RideGPX: Transferable {
    let name: String
    let make: @Sendable () -> String

    @MainActor
    init(ride: Ride, samples: [RideSample]) {
        let r = RideRows.of(ride, samples)
        name = r.name + ".gpx"
        make = { RideExport.gpx(title: r.title, startMs: r.startMs, samples: r.rows) }
    }

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: UTType(filenameExtension: "gpx", conformingTo: .xml) ?? .xml) {
            try RideRows.file($0.name, $0.make())
        }
    }
}

/// Every sample of the ride as CSV, the same columns as Android's.
struct RideCSV: Transferable {
    let name: String
    let make: @Sendable () -> String

    @MainActor
    init(ride: Ride, samples: [RideSample]) {
        let r = RideRows.of(ride, samples)
        name = r.name + ".csv"
        make = { RideExport.csv(samples: r.rows) }
    }

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .commaSeparatedText) { try RideRows.file($0.name, $0.make()) }
    }
}
