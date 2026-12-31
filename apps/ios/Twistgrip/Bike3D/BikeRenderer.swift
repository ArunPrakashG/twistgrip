import Metal
import Observation
import QuartzCore
import UIKit
import simd

/// One picture of the bike: how it is painted, from where, and with how much fuel.
struct BikeShot {
    var look: BikeLook
    var camera: BikeCamera
    /// How see-through the tank is, 0 to 1.
    var glass: Float = 0
    var fuel: Float = 0
    var lowFuel = false
    /// The part lit up because the rider picked it, and how brightly.
    var picked = -1
    var glow: Float = 0
    var rings = true
}

/// Whether this iPhone can show the bike in 3D. When anything about it fails, the app shows its drawing.
@MainActor
@Observable
final class BikeGraphics {
    static let shared = BikeGraphics()
    fileprivate(set) var works = MTLCreateSystemDefaultDevice() != nil && !LaunchArgs.has("-no3d")
}

/// Draws the bike with Metal on a queue of its own. Nothing is drawn unless a `BikeWindow` asks for a new shot, so a
/// bike that isn't moving costs nothing.
final class BikeRenderer: @unchecked Sendable {
    static let queue = DispatchQueue(label: "bike-3d", qos: .userInteractive)
    private static var made: BikeRenderer?
    private static var failed = false

    /// The one renderer, made the first time the bike is drawn. Only on `queue`.
    fileprivate static func ready() -> BikeRenderer? {
        if let made { return made }
        guard !failed else { return nil }
        do {
            made = try BikeRenderer()
        } catch {
            failed = true
            NSLog("bike in 3D: %@", String(describing: error))
            Task { @MainActor in BikeGraphics.shared.works = false }
        }
        return made
    }

    /// A still of `shot`, for a ready-made look's tile. Nil when it can't be drawn.
    static func still(_ shot: BikeShot, width: Int, height: Int) async -> CGImage? {
        await withCheckedContinuation { then in
            queue.async { then.resume(returning: ready()?.still(shot, width, height)) }
        }
    }

    // MARK: What the shaders read, laid out as in `BikeShaders`

    private struct Shared {
        var view: simd_float4x4, eye, yaw, stripe, fuel, frame: SIMD4<Float>
    }
    private struct Pass { var origin, mode: SIMD4<Float> }
    private struct Missing: Error { let what: String }

    /// The buffers a picture of one size is drawn in.
    fileprivate final class Target {
        let width: Int, height: Int
        let color: MTLTexture, depth: MTLTexture

        init?(_ device: MTLDevice, _ width: Int, _ height: Int) {
            (self.width, self.height) = (width, height)
            func texture(_ format: MTLPixelFormat) -> MTLTexture? {
                let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: format, width: width, height: height, mipmapped: false)
                d.textureType = .type2DMultisample
                d.sampleCount = BikeRenderer.samples
                d.usage = .renderTarget
                #if targetEnvironment(simulator)
                d.storageMode = .private
                #else
                d.storageMode = .memoryless
                #endif
                return device.makeTexture(descriptor: d)
            }
            guard let color = texture(BikeRenderer.format), let depth = texture(.depth32Float) else { return nil }
            (self.color, self.depth) = (color, depth)
        }
    }

    fileprivate static let format = MTLPixelFormat.bgra8Unorm
    private static let samples = 4, palette = 64, tailZone = 9
    private static let partOf = Dictionary(uniqueKeysWithValues: BikePart.allCases.flatMap { p in p.materials.map { ($0, p) } })

    let device: MTLDevice
    private let commands: MTLCommandQueue
    private let shape: BikeShape
    private let corners: MTLBuffer
    private let solid, unseen, blended, floor, zones: MTLRenderPipelineState
    private let nearer, nearest, behind: MTLDepthStencilState
    private var decals: MTLTexture?
    private var decalsOf: BikeLook.Markings?
    private var picture: (file: String, image: CGImage?)?
    private var a = [SIMD4<Float>](repeating: .zero, count: palette)
    private var b = [SIMD4<Float>](repeating: .zero, count: palette)

    private init() throws {
        guard let device = MTLCreateSystemDefaultDevice(), let commands = device.makeCommandQueue() else { throw Missing(what: "device") }
        let shape = try BikeShape()
        guard shape.materials.count <= Self.palette, ["body", "wheel_f", "wheel_r", "tank", "fuel", "clear"].allSatisfy({ n in shape.parts.contains { $0.name == n } }),
              let corners = shape.data.withUnsafeBytes({ device.makeBuffer(bytes: $0.baseAddress!, length: $0.count) }) else { throw Missing(what: "shape") }
        let options = MTLCompileOptions()
        options.preserveInvariance = true
        let library = try device.makeLibrary(source: BikeShaders.source, options: options)
        func pipeline(_ vertex: String, _ fragment: String, blend: Bool = false, seen: Bool = true, samples: Int = BikeRenderer.samples) throws -> MTLRenderPipelineState {
            let d = MTLRenderPipelineDescriptor()
            d.vertexFunction = library.makeFunction(name: vertex)
            d.fragmentFunction = library.makeFunction(name: fragment)
            d.rasterSampleCount = samples
            d.depthAttachmentPixelFormat = .depth32Float
            let c = d.colorAttachments[0]!
            c.pixelFormat = Self.format
            if !seen { c.writeMask = [] }
            if blend {
                c.isBlendingEnabled = true
                c.sourceRGBBlendFactor = .one
                c.sourceAlphaBlendFactor = .one
                c.destinationRGBBlendFactor = .oneMinusSourceAlpha
                c.destinationAlphaBlendFactor = .oneMinusSourceAlpha
            }
            return try device.makeRenderPipelineState(descriptor: d)
        }
        solid = try pipeline("bikeCorner", "bikePixel")
        unseen = try pipeline("bikeCorner", "bikePixel", seen: false)
        blended = try pipeline("bikeCorner", "bikePixel", blend: true)
        floor = try pipeline("floorCorner", "floorPixel", blend: true)
        zones = try pipeline("bikeCorner", "bikePixel", samples: 1)
        func depth(_ compare: MTLCompareFunction, write: Bool) throws -> MTLDepthStencilState {
            let d = MTLDepthStencilDescriptor()
            d.depthCompareFunction = compare
            d.isDepthWriteEnabled = write
            guard let s = device.makeDepthStencilState(descriptor: d) else { throw Missing(what: "depth") }
            return s
        }
        nearer = try depth(.less, write: true)
        nearest = try depth(.lessEqual, write: true)
        behind = try depth(.less, write: false)
        (self.device, self.commands, self.shape, self.corners) = (device, commands, shape, corners)
    }

    // MARK: Drawing, only on `queue`

    /// Every material's colour, roughness and part, as the rider painted it.
    private func paint(_ look: BikeLook) {
        let front = look.of(.tankFront)
        for (i, m) in shape.materials.enumerated() {
            let part = Self.partOf[m.name]
            let rgb: UInt32
            var rough = m.rough, zone = part?.zone ?? 0
            switch m.name {
            // The lamp's surround goes with the tank's front, a touch lighter than ink so its edges still show.
            case "mask": rgb = front == BikePaint.ink ? 0x1D1F22 : front; rough = max(0.3, look.finish.rough); zone = BikePart.tankFront.zone
            case "vent": rgb = 0x7D7F80
            case "cowl": rgb = Self.rgb(m.color); rough = 0.5; zone = Self.tailZone
            default:
                rgb = part.map(look.of) ?? Self.rgb(m.color)
                if let part { rough = part.painted ? look.finish.rough : part == .forks ? 0.36 : 0.42 }
            }
            a[i] = SIMD4(Self.linear(rgb), m.metal)
            b[i] = SIMD4(rough, m.glow, Float(zone), 0)
        }
    }

    private static func rgb(_ hex: String) -> UInt32 { UInt32(hex.drop { $0 == "#" }, radix: 16) ?? 0x808080 }

    /// sRGB to the light the shader adds up.
    private static func linear(_ rgb: UInt32) -> SIMD3<Float> {
        func one(_ shift: UInt32) -> Float {
            let v = Float(rgb >> shift & 255) / 255
            return v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4)
        }
        return SIMD3(one(16), one(8), one(0))
    }

    /// Draws the decals again if they aren't the ones of this look.
    private func mark(_ look: BikeLook, _ buffer: MTLCommandBuffer) {
        let marks = look.markings
        guard decals == nil || decalsOf != marks else { return }
        if let p = marks.picture {
            if picture?.file != p.file { picture = (p.file, BikePictures.open(p.file)) }
        } else {
            picture = nil
        }
        let w = marks.any ? BikeDecals.width : 1, h = marks.any ? BikeDecals.height : 1
        let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: w, height: h, mipmapped: marks.any)
        d.usage = .shaderRead
        guard let texture = device.makeTexture(descriptor: d) else { return }
        if marks.any, let drawn = BikeDecals.texture(look, picture?.image), let bytes = drawn.data {
            texture.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0, withBytes: bytes, bytesPerRow: drawn.bytesPerRow)
            if let blit = buffer.makeBlitCommandEncoder() {
                blit.generateMipmaps(for: texture)
                blit.endEncoding()
            }
        } else {
            let nothing = [UInt8](repeating: 0, count: w * 4)
            for y in 0..<h { texture.replace(region: MTLRegionMake2D(0, y, w, 1), mipmapLevel: 0, withBytes: nothing, bytesPerRow: w * 4) }
        }
        decals = texture
        decalsOf = marks
    }

    private func encode(_ shot: BikeShot, _ e: MTLRenderCommandEncoder, _ width: Int, _ height: Int, picking: Bool = false) {
        paint(shot.look)
        let view = shot.camera.view(aspect: Float(width) / Float(height))
        let fade = shot.rings ? Float(height) * 0.16 : 0.001   // the stage melts into the page under it
        var u = Shared(view: view.matrix, eye: SIMD4(view.eye, fade),
                       yaw: SIMD4(cos(shot.camera.yaw), sin(shot.camera.yaw), Float(shot.picked), shot.glow),
                       stripe: SIMD4(Self.linear(shot.look.stripeRgb), Float(BikeStripe.allCases.firstIndex(of: shot.look.stripe)!)),
                       fuel: SIMD4(Self.linear(shot.lowFuel ? 0xFFB02B : 0xD0FA40), shape.fuelHeight(shot.fuel)),
                       frame: SIMD4(Float(height), shot.rings ? 1 : 0, 0, 0))
        e.setVertexBytes(&u, length: MemoryLayout<Shared>.stride, index: 1)
        e.setFragmentBytes(&u, length: MemoryLayout<Shared>.stride, index: 1)
        e.setVertexBytes(a, length: Self.palette * 16, index: 3)
        e.setVertexBytes(b, length: Self.palette * 16, index: 4)
        e.setFragmentTexture(decals, index: 0)
        func go(_ name: String, _ mode: Float, _ alpha: Float = 1) {
            guard let p = shape.parts.first(where: { $0.name == name }), p.indices > 0 else { return }
            var pass = Pass(origin: SIMD4(p.origin, 0), mode: SIMD4(picking ? 4 : mode, alpha, 0, 0))
            e.setVertexBuffer(corners, offset: p.vertexAt, index: 0)
            e.setVertexBytes(&pass, length: MemoryLayout<Pass>.stride, index: 2)
            e.setFragmentBytes(&pass, length: MemoryLayout<Pass>.stride, index: 2)
            e.drawIndexedPrimitives(type: .triangle, indexCount: p.indices, indexType: .uint16, indexBuffer: corners, indexBufferOffset: p.indexAt)
        }
        let painted = picking || shot.glass < 0.02
        e.setDepthStencilState(nearer)
        e.setRenderPipelineState(picking ? zones : solid)
        go("body", 0); go("wheel_f", 0); go("wheel_r", 0)
        if painted { go("tank", 0) }
        guard !picking else { return }
        if !painted { go("fuel", 1) }
        e.setRenderPipelineState(floor)
        e.setDepthStencilState(behind)
        e.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)
        e.setDepthStencilState(nearer)
        if !painted {
            // The glass: its nearest surface only, over the fuel.
            e.setRenderPipelineState(unseen)
            go("tank", 0)
            e.setRenderPipelineState(blended)
            e.setDepthStencilState(nearest)
            go("tank", 2, shot.glass)
            e.setDepthStencilState(nearer)
        }
        e.setRenderPipelineState(blended)
        go("clear", 3)
    }

    private func pass(_ target: Target, into: MTLTexture) -> MTLRenderPassDescriptor {
        let d = MTLRenderPassDescriptor()
        d.colorAttachments[0].texture = target.color
        d.colorAttachments[0].resolveTexture = into
        d.colorAttachments[0].loadAction = .clear
        d.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        d.colorAttachments[0].storeAction = .multisampleResolve
        d.depthAttachment.texture = target.depth
        d.depthAttachment.loadAction = .clear
        d.depthAttachment.clearDepth = 1
        d.depthAttachment.storeAction = .dontCare
        return d
    }

    /// Draws `shot` on `layer`. `shown` is called once it is there.
    fileprivate func draw(_ shot: BikeShot, on layer: CAMetalLayer, _ target: Target, shown: (@Sendable () -> Void)?) -> Bool {
        guard let buffer = commands.makeCommandBuffer() else { return false }
        mark(shot.look, buffer)
        // As late as it can be: there are only a few to go round.
        guard let drawable = layer.nextDrawable(), drawable.texture.width == target.width, drawable.texture.height == target.height,
              let e = buffer.makeRenderCommandEncoder(descriptor: pass(target, into: drawable.texture)) else {
            buffer.commit()   // the decals may be in it
            return false
        }
        encode(shot, e, target.width, target.height)
        e.endEncoding()
        buffer.present(drawable)
        if let shown { buffer.addCompletedHandler { b in if b.status == .completed { shown() } } }
        buffer.commit()
        return true
    }

    /// Which part of the bike is at a pixel: the bike drawn once more, every part in a colour of its own, one pixel of it.
    fileprivate func zone(_ shot: BikeShot, _ width: Int, _ height: Int, _ x: Int, _ y: Int) -> Int {
        let c = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: Self.format, width: 1, height: 1, mipmapped: false)
        c.usage = .renderTarget
        c.storageMode = .shared
        let z = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .depth32Float, width: 1, height: 1, mipmapped: false)
        z.usage = .renderTarget
        z.storageMode = .private
        guard let color = device.makeTexture(descriptor: c), let depth = device.makeTexture(descriptor: z), let buffer = commands.makeCommandBuffer() else { return 0 }
        mark(shot.look, buffer)
        let d = MTLRenderPassDescriptor()
        d.colorAttachments[0].texture = color
        d.colorAttachments[0].loadAction = .clear
        d.colorAttachments[0].storeAction = .store
        d.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        d.depthAttachment.texture = depth
        d.depthAttachment.loadAction = .clear
        d.depthAttachment.clearDepth = 1
        guard let e = buffer.makeRenderCommandEncoder(descriptor: d) else { return 0 }
        e.setViewport(MTLViewport(originX: Double(-x), originY: Double(-y), width: Double(width), height: Double(height), znear: 0, zfar: 1))
        encode(shot, e, width, height, picking: true)
        e.endEncoding()
        buffer.commit()
        buffer.waitUntilCompleted()
        guard buffer.status == .completed else { return 0 }
        var px = [UInt8](repeating: 0, count: 4)
        color.getBytes(&px, bytesPerRow: 4, from: MTLRegionMake2D(0, 0, 1, 1), mipmapLevel: 0)
        return px[3] == 0 ? 0 : (Int(px[2]) + 5) / 10
    }

    private func still(_ shot: BikeShot, _ width: Int, _ height: Int) -> CGImage? {
        let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: Self.format, width: width, height: height, mipmapped: false)
        d.usage = .renderTarget
        d.storageMode = .shared
        guard let target = Target(device, width, height), let into = device.makeTexture(descriptor: d), let buffer = commands.makeCommandBuffer() else { return nil }
        mark(shot.look, buffer)
        guard let e = buffer.makeRenderCommandEncoder(descriptor: pass(target, into: into)) else { return nil }
        encode(shot, e, width, height)
        e.endEncoding()
        buffer.commit()
        buffer.waitUntilCompleted()
        guard buffer.status == .completed,
              let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue), let bytes = c.data else { return nil }
        into.getBytes(bytes, bytesPerRow: width * 4, from: MTLRegionMake2D(0, 0, width, height), mipmapLevel: 0)
        return c.makeImage()
    }
}

/// A place on the screen the bike is drawn in. Used from the main thread; the drawing is done on the renderer's queue.
final class BikeWindow: @unchecked Sendable {
    private let layer: CAMetalLayer
    private let onFirst: @Sendable () -> Void
    private let lock = NSLock()
    private var next: BikeShot?
    // Only on the queue from here.
    private var size = (width: 0, height: 0)
    private var target: BikeRenderer.Target?
    private var last: BikeShot?
    private var first = true

    init(_ layer: CAMetalLayer, onFirst: @escaping @Sendable () -> Void) {
        self.layer = layer
        self.onFirst = onFirst
    }

    /// Draws `shot` as soon as the last one is done. One that comes while another waits takes its place.
    func show(_ shot: BikeShot) {
        lock.lock()
        let waiting = next != nil
        next = shot
        lock.unlock()
        if !waiting { BikeRenderer.queue.async { [self] in draw() } }
    }

    func resize(_ width: Int, _ height: Int) {
        BikeRenderer.queue.async { [self] in
            guard size != (width, height), width > 0, height > 0 else { return }
            size = (width, height)
            layer.drawableSize = CGSize(width: width, height: height)
            target = nil
        }
    }

    private func draw() {
        lock.lock()
        let shot = next
        next = nil
        lock.unlock()
        guard let shot, size.width > 0, let r = BikeRenderer.ready() else { return }
        if layer.device == nil {
            layer.device = r.device
            layer.pixelFormat = BikeRenderer.format
        }
        if target == nil { target = BikeRenderer.Target(r.device, size.width, size.height) }
        guard let target else { return }
        last = shot
        if r.draw(shot, on: layer, target, shown: first ? onFirst : nil) { first = false }
    }

    /// Which part of the bike is at a pixel, from the top left.
    func pick(_ x: Int, _ y: Int, then: @escaping @MainActor (BikePart?) -> Void) {
        BikeRenderer.queue.async { [self] in
            guard let last, size.width > 0, let r = BikeRenderer.ready() else { return }
            let zone = r.zone(last, size.width, size.height, min(max(x, 0), size.width - 1), min(max(y, 0), size.height - 1))
            Task { @MainActor in then(BikePart.of(zone: zone)) }
        }
    }
}
