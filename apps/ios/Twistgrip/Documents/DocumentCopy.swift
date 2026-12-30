import Foundation
import ImageIO
import PDFKit
import UIKit

/// A photo or a PDF the rider picked, ready to keep. A photo is written again as a plain JPEG, which turns it the right
/// way up and leaves out where it was taken. A PDF is kept as it is.
struct DocumentCopy: Equatable, Sendable {
    /// Why a file can't be kept, in words for the rider.
    enum Refused: Error {
        case tooBig, unreadable, wrongKind
        var text: String {
            switch self {
            case .tooBig: return "That file is over \(DocumentCopy.maxBytes >> 20) MB"
            case .unreadable: return "Couldn't read that file"
            case .wrongKind: return "That isn't a photo or a PDF"
            }
        }
    }

    /// A file past this is more likely a mistake than a policy, and it is read into memory.
    static let maxBytes = 25 << 20
    /// Long side of a kept photo: an A4 page stays readable at about 250 dots an inch.
    private static let maxPhotoPx = 3000

    let data: Data
    let pdf: Bool

    /// Reads all of it, so call it off the main thread.
    init(_ picked: Data) throws {
        guard picked.count <= Self.maxBytes else { throw Refused.tooBig }
        if picked.prefix(1024).range(of: Data("%PDF".utf8)) != nil {
            guard PDFDocument(data: picked) != nil else { throw Refused.unreadable }     // one with a password still opens
            (data, pdf) = (picked, true)
            return
        }
        guard let src = CGImageSourceCreateWithData(picked as CFData, nil), CGImageSourceGetType(src) != nil else { throw Refused.wrongKind }
        guard let photo = Self.photo(src, longSide: Self.maxPhotoPx) else { throw Refused.unreadable }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let size = photo.size
        // A JPEG has no see-through parts and would turn them black, under black text.
        data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.9) { c in
            UIColor.white.setFill()
            c.fill(CGRect(origin: .zero, size: size))
            photo.draw(in: CGRect(origin: .zero, size: size))
        }
        pdf = false
    }

    /// Reads a file from the Files picker, which lends it only while it is being read.
    static func read(_ url: URL) throws -> Data {
        let lent = url.startAccessingSecurityScopedResource()
        defer { if lent { url.stopAccessingSecurityScopedResource() } }
        if let n = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, n > maxBytes { throw Refused.tooBig }
        guard let d = try? Data(contentsOf: url) else { throw Refused.unreadable }
        return d
    }

    /// The right way up, and no larger than `longSide`.
    private static func photo(_ src: CGImageSource, longSide: Int) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: longSide, kCGImageSourceShouldCacheImmediately: true,
        ]
        return CGImageSourceCreateThumbnailAtIndex(src, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }

    /// The photo, or the PDF's first page, to show on the document's page. Nil when it can't be drawn, as with a PDF
    /// that has a password.
    static func picture(of url: URL) -> UIImage? {
        if url.pathExtension == "pdf" {
            guard let pdf = PDFDocument(url: url), !pdf.isLocked, let page = pdf.page(at: 0) else { return nil }
            let box = page.bounds(for: .cropBox).size
            guard box.width > 0, box.height > 0 else { return nil }
            return page.thumbnail(of: CGSize(width: 1200, height: min(3600, 1200 * box.height / box.width)), for: .cropBox)
        }
        return CGImageSourceCreateWithURL(url as CFURL, nil).flatMap { photo($0, longSide: 1600) }
    }
}
