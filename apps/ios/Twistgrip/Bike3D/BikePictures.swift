import ImageIO
import UIKit
import UniformTypeIdentifiers

/// The rider's own pictures for the bike: a small copy of what they pick, and one with its plain background cut out.
enum BikePictures {
    /// Long side of a kept picture: sharp on the tank at any size an iPhone shows it.
    private static let longest = 768
    private static let tight = 34.0, loose = 70.0

    static func open(_ name: String) -> CGImage? {
        guard let s = CGImageSourceCreateWithURL(BikeLooks.file(name) as CFURL, nil) else { return nil }
        return CGImageSourceCreateImageAtIndex(s, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary)
    }

    /// Keeps a small copy of a picture and returns its name, or nil when it isn't one. Leaves out where it was taken.
    static func take(_ data: Data) async -> String? {
        await Task.detached(priority: .userInitiated) {
            guard let s = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
            let how: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                                        kCGImageSourceThumbnailMaxPixelSize: longest, kCGImageSourceShouldCacheImmediately: true]
            return CGImageSourceCreateThumbnailAtIndex(s, 0, how as CFDictionary).flatMap(keep)
        }.value
    }

    private static func keep(_ image: CGImage) -> String? {
        let clear = ![.none, .noneSkipLast, .noneSkipFirst].contains(image.alphaInfo)
        let name = "\(UUID().uuidString).\(clear ? "png" : "jpg")"
        guard (try? BikeLooks.makeHome()) != nil,
              let d = CGImageDestinationCreateWithURL(BikeLooks.file(name) as CFURL, (clear ? UTType.png : .jpeg).identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(d, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
        return CGImageDestinationFinalize(d) ? name : nil
    }

    /// A copy of `name` without its background: everything joined to the edge that is close to the corners' colour, with
    /// what is left trimmed to its size. Nil when nothing would be left, as with a photo on no plain background.
    static func cutOut(_ name: String) async -> String? {
        await Task.detached(priority: .userInitiated) { open(name).flatMap(cut).flatMap(keep) }.value
    }

    private static func cut(_ from: CGImage) -> CGImage? {
        let w = from.width, h = from.height
        guard w > 1, h > 1, let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue), let data = c.data else { return nil }
        c.draw(from, in: CGRect(x: 0, y: 0, width: w, height: h))
        let px = data.bindMemory(to: UInt8.self, capacity: w * h * 4)
        /// A pixel's own colour, before its see-through share was taken off it.
        func color(_ p: Int) -> SIMD3<Double> {
            let a = Double(px[p * 4 + 3])
            return a == 0 ? .zero : SIMD3(Double(px[p * 4]), Double(px[p * 4 + 1]), Double(px[p * 4 + 2])) * (255 / a)
        }
        let plain = (color(0) + color(w - 1) + color((h - 1) * w) + color(w * h - 1)) / 4
        func far(_ p: Int) -> Double {
            let d = color(p) - plain
            return (d * d).sum().squareRoot()
        }
        var out = [Bool](repeating: false, count: w * h), queue: [Int] = []
        func add(_ p: Int) {
            guard !out[p], far(p) < loose else { return }
            out[p] = true
            queue.append(p)
        }
        for x in 0..<w { add(x); add((h - 1) * w + x) }
        for y in 0..<h { add(y * w); add(y * w + w - 1) }
        var at = 0
        while at < queue.count {
            let p = queue[at], x = p % w
            at += 1
            if x > 0 { add(p - 1) }
            if x < w - 1 { add(p + 1) }
            if p >= w { add(p - w) }
            if p < w * (h - 1) { add(p + w) }
        }
        var x0 = w, y0 = h, x1 = -1, y1 = -1
        for p in 0..<w * h {
            if out[p] {
                let share = max(0, (far(p) - tight) / (loose - tight))   // a soft edge
                for i in 0..<4 { px[p * 4 + i] = UInt8(Double(px[p * 4 + i]) * share) }
            }
            if px[p * 4 + 3] > 40 {
                (x0, x1, y0, y1) = (min(x0, p % w), max(x1, p % w), min(y0, p / w), max(y1, p / w))
            }
        }
        guard x1 > x0, y1 > y0 else { return nil }
        return c.makeImage()?.cropping(to: CGRect(x: x0, y: y0, width: x1 - x0 + 1, height: y1 - y0 + 1))
    }
}
