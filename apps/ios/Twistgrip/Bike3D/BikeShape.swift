import CoreGraphics
import Foundation
import simd

/// Where the bike is seen from. The model is in metres, Z up, facing +X with its left at +Y; a `yaw` of 0 looks at its
/// right side. The bike is always framed whole, whatever the shape of the view.
struct BikeCamera: Equatable {
    var yaw: Float = 0.42
    var pitch: Float = 0.10
    var targetZ: Float

    static let pitches: ClosedRange<Float> = -0.02...1.1
    /// The wheels' middles, front and back of the origin.
    static let axleX: Float = 0.679
    private static let f = 1 / tan(Float(0.19)), near: Float = 0.5, far: Float = 20

    func view(aspect: Float) -> (matrix: simd_float4x4, eye: SIMD3<Float>) {
        let cp = cos(pitch), sp = sin(pitch), cy = cos(yaw), sy = sin(yaw), f = Self.f
        let dir = SIMD3(sy * cp, -cy * cp, sp), target = SIMD3(-0.01, 0, targetZ)
        let dist = max(2.2 * f / (2 * aspect), 1.26 * f / 2) + 0.15 + 0.5 * max(0, pitch - 0.2)   // from above, the near wheel reaches further down
        let eye = target + dir * dist, right = SIMD3(cy, sy, 0), up = SIMD3(-sp * sy, sp * cy, cp)
        let v = simd_float4x4(columns: (
            SIMD4(right.x, up.x, dir.x, 0), SIMD4(right.y, up.y, dir.y, 0), SIMD4(right.z, up.z, dir.z, 0),
            SIMD4(-dot(right, eye), -dot(up, eye), -dot(dir, eye), 1)))
        // Metal's depth runs from 0 to 1.
        let p = simd_float4x4(columns: (
            SIMD4(f / aspect, 0, 0, 0), SIMD4(0, f, 0, 0), SIMD4(0, 0, -Self.far / (Self.far - Self.near), -1),
            SIMD4(0, 0, -Self.far * Self.near / (Self.far - Self.near), 0)))
        return (p * v, eye)
    }

    /// Where a point of the bike is in a view of this size, from its top left.
    func project(_ x: Float, _ y: Float, _ z: Float, in size: CGSize) -> CGPoint {
        guard size.width > 0, size.height > 0 else { return .zero }
        let q = view(aspect: Float(size.width / size.height)).matrix * SIMD4(x, y, z, 1)
        return CGPoint(x: CGFloat(q.x / q.w * 0.5 + 0.5) * size.width, y: CGFloat(0.5 - q.y / q.w * 0.5) * size.height)
    }
}

/// The bike's shape: our own model, made for the app, one copy for both apps (`assets/bike3d` in the Android app). The
/// file is "TGB1", the number of parts, each part's name, origin and sizes, then every part's corners (12 bytes each:
/// place, material, shade, facing) and then every part's triangles. The JSON beside it holds the materials, in the order
/// the corners count them, and the height of the fuel at every tenth of a tank.
struct BikeShape {
    struct Part {
        let name: String, origin: SIMD3<Float>, vertices: Int, indices: Int
        fileprivate(set) var vertexAt = 0, indexAt = 0
    }
    struct Material: Decodable { let name: String, color: String, metal: Float, rough: Float, glow: Float }
    private struct Notes: Decodable { let palette: [Material], fuel_z: [Float] }
    private struct Unreadable: Error {}

    let data: Data
    let parts: [Part]
    let materials: [Material]
    private let fuelZ: [Float]

    static let corner = 12
    static let scale: Float = 28_000

    init() throws {
        guard let shape = Bundle.main.url(forResource: "rtr310", withExtension: "tgb"),
              let notes = Bundle.main.url(forResource: "rtr310", withExtension: "json") else { throw Unreadable() }
        let data = try Data(contentsOf: shape), n = try JSONDecoder().decode(Notes.self, from: Data(contentsOf: notes))
        guard data.count > 5, data.prefix(4) == Data("TGB1".utf8), n.fuel_z.count == 11 else { throw Unreadable() }
        var at = 5
        func take<T>(_ type: T.Type) throws -> T {
            guard at + MemoryLayout<T>.size <= data.count else { throw Unreadable() }
            defer { at += MemoryLayout<T>.size }
            return data.withUnsafeBytes { $0.loadUnaligned(fromByteOffset: at, as: type) }
        }
        var parts: [Part] = []
        for _ in 0..<data[4] {
            let count = Int(try take(UInt8.self))
            guard at + count <= data.count else { throw Unreadable() }
            let name = String(decoding: data[at..<at + count], as: UTF8.self)
            at += count
            let origin = SIMD3(try take(Float.self), try take(Float.self), try take(Float.self))
            parts.append(Part(name: name, origin: origin, vertices: Int(try take(UInt32.self)), indices: Int(try take(UInt32.self))))
        }
        at = (at + 3) & ~3
        for i in parts.indices { parts[i].vertexAt = at; at += parts[i].vertices * Self.corner }
        for i in parts.indices { parts[i].indexAt = at; at += (parts[i].indices * 2 + 3) & ~3 }
        guard at <= data.count else { throw Unreadable() }
        self.data = data
        self.parts = parts
        materials = n.palette
        fuelZ = n.fuel_z
    }

    func fuelHeight(_ level: Float) -> Float {
        let at = min(max(level, 0), 1) * 10, i = min(Int(at), 9)
        return fuelZ[i] + (fuelZ[i + 1] - fuelZ[i]) * (at - Float(i))
    }

    /// The right side of `names` in `part`, flat, for the pad where a picture is placed: one outline per material, in a
    /// `rect` of the bike (in metres) scaled to 0...1 with the top at 0.
    func flatSide(_ part: String, _ names: [String], in rect: BikeDecals.Side) -> [String: CGPath] {
        guard let p = parts.first(where: { $0.name == part }) else { return [:] }
        let out = Dictionary(uniqueKeysWithValues: names.map { ($0, CGMutablePath()) })
        data.withUnsafeBytes { raw in
            func short(_ at: Int) -> Float { Float(raw.loadUnaligned(fromByteOffset: at, as: Int16.self)) }
            func point(_ i: Int) -> CGPoint {
                let v = p.vertexAt + i * Self.corner
                return CGPoint(x: CGFloat((short(v) / Self.scale + p.origin.x - rect.left) / rect.width),
                               y: CGFloat(1 - (short(v + 4) / Self.scale + p.origin.z - rect.bottom) / rect.height))
            }
            func index(_ i: Int) -> Int { Int(raw.loadUnaligned(fromByteOffset: p.indexAt + i * 2, as: UInt16.self)) }
            for t in stride(from: 0, to: p.indices, by: 3) {
                let a = index(t), v = p.vertexAt + a * Self.corner, m = Int(raw[v + 6])
                guard m < materials.count, let path = out[materials[m].name], short(v + 2) < 0 else { continue }   // not the far side
                let (q, r, s) = (point(a), point(index(t + 1)), point(index(t + 2)))
                // All wound the same way, so that two that overlap don't cancel each other out.
                let turned = (r.x - q.x) * (s.y - q.y) - (s.x - q.x) * (r.y - q.y) < 0
                path.addLines(between: turned ? [q, s, r] : [q, r, s])
                path.closeSubpath()
            }
        }
        return out
    }
}
