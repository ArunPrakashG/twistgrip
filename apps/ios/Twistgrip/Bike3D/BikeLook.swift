import Foundation

/// A paint on offer. The names and shades are the app's own, not a maker's.
struct BikePaint: Identifiable {
    let name: String
    let rgb: UInt32
    var id: UInt32 { rgb }

    static let ink: UInt32 = 0x17191C
    static let pearl: UInt32 = 0xECEAE3
    static let steel: UInt32 = 0x5A6069
    static let mist: UInt32 = 0xA3ABB2
    static let chilli: UInt32 = 0xC5161D
    static let turmeric: UInt32 = 0xE6B012

    static let all = [
        BikePaint(name: "Volt", rgb: 0xD0FA40), BikePaint(name: "Chilli", rgb: chilli), BikePaint(name: "Laterite", rgb: 0xB24A26),
        BikePaint(name: "Saffron", rgb: 0xEF8518), BikePaint(name: "Turmeric", rgb: turmeric), BikePaint(name: "Banana leaf", rgb: 0x2F7F4F),
        BikePaint(name: "Backwater", rgb: 0x0F6F6C), BikePaint(name: "Lagoon", rgb: 0x1D62C9), BikePaint(name: "Monsoon", rgb: 0x42708F),
        BikePaint(name: "Indigo", rgb: 0x2B2E88), BikePaint(name: "Jamun", rgb: 0x5C2A6C), BikePaint(name: "Lotus", rgb: 0xD8648E),
        BikePaint(name: "Pearl", rgb: pearl), BikePaint(name: "Ghat mist", rgb: mist), BikePaint(name: "Steel", rgb: steel), BikePaint(name: "Ink", rgb: ink),
    ]
}

/// A part the rider can paint. The raw names are what is saved, the same as on Android.
enum BikePart: String, CaseIterable, Identifiable {
    case tank = "Tank", tankFront = "TankFront", headlamp = "Headlamp", mudguard = "Mudguard"
    case frame = "Frame", wheels = "Wheels", forks = "Forks", accents = "Accents"

    var id: String { rawValue }
    var label: String { self == .tankFront ? "Tank front" : rawValue }
    /// Its number in the shader.
    var zone: Int { Self.allCases.firstIndex(of: self)! + 1 }
    /// Painted parts take the finish and the stripes.
    var painted: Bool { zone <= 4 }
    static func of(zone: Int) -> BikePart? { allCases.first { $0.zone == zone } }

    /// The model's names for it.
    var materials: [String] {
        switch self {
        case .tank: ["body_tank_red"]
        case .tankFront: ["body_tank"]
        case .headlamp: ["cheek"]
        case .mudguard: ["fender"]
        case .frame: ["frame", "subframe"]
        case .wheels: ["rim"]
        case .forks: ["gold"]
        case .accents: ["accent", "spring", "red"]
        }
    }

    /// Where to look from to show it.
    var view: (yaw: Float, pitch: Float) {
        switch self {
        case .tank: (0.35, 0.20)
        case .tankFront: (0.75, 0.30)
        case .headlamp: (1.05, 0.12)
        case .mudguard: (0.85, 0.08)
        case .frame: (0.12, 0.05)
        case .wheels: (0.35, 0.05)
        case .forks: (0.95, 0.08)
        case .accents: (0.40, 0.05)
        }
    }
}

enum BikeFinish: String, CaseIterable {
    case gloss = "Gloss", satin = "Satin", matt = "Matt"
    var rough: Float { self == .gloss ? 0.16 : self == .satin ? 0.40 : 0.68 }
}

enum BikeStripe: String, CaseIterable { case none = "None", centre = "Centre", twin = "Twin", offset = "Offset" }

enum BikeDecal: String, CaseIterable {
    case none = "None", number = "Number", name = "Name", slashes = "Slashes", peaks = "Peaks", contours = "Contours", route = "Route"
}

/// The rider's own picture on the bike. `file` is the copy shown and `raw` the one before its background was cut out.
/// `x` and `y` are the middle of it on the part's flat side, as shares of its width and height, seen from the right.
struct BikePicture: Equatable {
    enum Spot: String, CaseIterable {
        case sticker = "Sticker", whole = "Whole", tail = "Tail"
        var label: String { self == .sticker ? "Sticker on tank" : self == .whole ? "Whole tank" : "On tail" }
    }

    var file: String
    var raw: String
    var spot = Spot.sticker
    var x: Float = 0.40
    var y: Float = 0.52
    var size: Float = 0.62
    /// In degrees.
    var turn: Float = 0

    var cut: Bool { file != raw }
    var sizes: ClosedRange<Float> { spot == .whole ? 1...3 : 0.2...1.6 }

    /// Moved to another part of the bike, in the middle of it.
    func at(_ spot: Spot) -> BikePicture {
        var p = self
        p.spot = spot
        switch spot {
        case .whole: (p.x, p.y, p.size) = (0.5, 0.5, 1)
        case .tail: (p.x, p.y, p.size) = (0.24, 0.22, 0.42)
        case .sticker: (p.x, p.y, p.size) = (0.40, 0.48, 0.62)
        }
        return p
    }
}

/// How one bike is painted. Colours are 0xRRGGBB. Saved as the same JSON as on Android.
struct BikeLook: Equatable {
    /// The ready-made look this is, nil once the rider has changed anything.
    var name: String?
    var paint: [BikePart: UInt32]
    var finish = BikeFinish.gloss
    var stripe = BikeStripe.none
    var stripeRgb = BikePaint.pearl
    var decal = BikeDecal.none
    var decalRgb = BikePaint.pearl
    var number = "27"
    var words = ""
    /// The tank drawn as glass on the Garage, with the fuel in it, in place of its paint and decals.
    var glass = true
    var picture: BikePicture?

    static let maxWords = 12, maxNumber = 3

    func of(_ part: BikePart) -> UInt32 { paint[part] ?? Self.usual.paint[part]! }

    /// Everything the decals are drawn from, so that they are only drawn again when one of them changes.
    struct Markings: Equatable {
        let decal: BikeDecal, rgb: UInt32, number: String, words: String, picture: BikePicture?
        var any: Bool { picture != nil || decal != .none }
    }
    var markings: Markings { Markings(decal: decal, rgb: decalRgb, number: number, words: words, picture: picture) }

    private static func look(_ name: String, _ c: [UInt32], glass: Bool = false, _ more: (inout BikeLook) -> Void = { _ in }) -> BikeLook {
        var l = BikeLook(name: name, paint: Dictionary(uniqueKeysWithValues: zip(BikePart.allCases, c)), glass: glass)
        more(&l)
        return l
    }

    /// The looks to start from, painted in the order of `BikePart`. The first is what a bike has until the rider picks another.
    static let ready: [BikeLook] = {
        typealias P = BikePaint
        return [
            look("Night Circuit", [P.steel, P.ink, P.steel, P.steel, P.mist, P.ink, P.mist, 0xD0FA40], glass: true) { $0.finish = .satin },
            look("Chilli", [P.chilli, P.ink, P.chilli, P.chilli, P.pearl, P.ink, P.turmeric, P.chilli]) { $0.decal = .slashes; $0.decalRgb = P.ink },
            look("Laterite", [0xB24A26, P.pearl, 0xB24A26, P.pearl, P.ink, P.steel, P.ink, 0xB24A26]) { $0.finish = .satin; $0.decal = .peaks },
            look("Monsoon", [0x42708F, 0x42708F, 0x42708F, 0x42708F, P.steel, P.ink, P.mist, 0xEF8518]) { $0.finish = .matt; $0.decal = .contours; $0.decalRgb = P.mist },
            look("Backwater", [0x0F6F6C, 0x0F6F6C, 0x0F6F6C, 0x0F6F6C, P.pearl, P.turmeric, P.turmeric, P.turmeric]) { $0.stripe = .twin },
            look("Race day", [P.pearl, 0x1D62C9, 0x1D62C9, P.pearl, P.ink, 0x1D62C9, P.ink, P.chilli]) {
                $0.decal = .number; $0.decalRgb = P.ink; $0.stripe = .offset; $0.stripeRgb = P.chilli
            },
        ]
    }()
    static let usual = ready[0]

    // MARK: Saved

    var json: String {
        var j: [String: Any] = [
            "v": 1, "paint": Dictionary(uniqueKeysWithValues: BikePart.allCases.map { ($0.rawValue, Self.hex(of($0))) }),
            "finish": finish.rawValue, "stripe": stripe.rawValue, "stripeRgb": Self.hex(stripeRgb),
            "decal": decal.rawValue, "decalRgb": Self.hex(decalRgb), "number": number, "words": words, "glass": glass,
        ]
        if let name { j["name"] = name }
        if let p = picture {
            j["picture"] = ["file": p.file, "raw": p.raw, "spot": p.spot.rawValue, "x": Double(p.x), "y": Double(p.y), "size": Double(p.size), "turn": Double(p.turn)] as [String: Any]
        }
        return (try? JSONSerialization.data(withJSONObject: j, options: .sortedKeys)).map { String(decoding: $0, as: UTF8.self) } ?? "{}"
    }

    /// What `json` wrote, or nil when it can't be read. Anything missing or unknown in it takes the usual look's place.
    init?(json: String?) {
        guard let json, let j = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any] else { return nil }
        let paint = j["paint"] as? [String: String] ?? [:]
        self.init(name: j["name"] as? String,
                  paint: Dictionary(uniqueKeysWithValues: BikePart.allCases.map { ($0, Self.rgb(paint[$0.rawValue]) ?? Self.usual.of($0)) }))
        finish = (j["finish"] as? String).flatMap(BikeFinish.init) ?? Self.usual.finish
        stripe = (j["stripe"] as? String).flatMap(BikeStripe.init) ?? .none
        stripeRgb = Self.rgb(j["stripeRgb"] as? String) ?? BikePaint.pearl
        decal = (j["decal"] as? String).flatMap(BikeDecal.init) ?? .none
        decalRgb = Self.rgb(j["decalRgb"] as? String) ?? BikePaint.pearl
        number = Self.digits(j["number"] as? String ?? "27")
        words = String((j["words"] as? String ?? "").prefix(Self.maxWords))
        glass = j["glass"] as? Bool ?? true
        if let p = j["picture"] as? [String: Any], let file = p["file"] as? String {
            func f(_ key: String, _ usual: Float) -> Float { (p[key] as? Double).map(Float.init) ?? usual }
            picture = BikePicture(file: file, raw: p["raw"] as? String ?? file, spot: (p["spot"] as? String).flatMap(BikePicture.Spot.init) ?? .sticker,
                                  x: f("x", 0.4), y: f("y", 0.5), size: f("size", 0.6), turn: f("turn", 0))
        }
    }

    init(name: String?, paint: [BikePart: UInt32], glass: Bool = true) {
        self.name = name
        self.paint = paint
        self.glass = glass
    }

    static func digits(_ t: String) -> String { String(t.filter { ("0"..."9").contains($0) }.prefix(maxNumber)) }
    private static func hex(_ rgb: UInt32) -> String { String(format: "#%06X", rgb & 0xFFFFFF) }
    private static func rgb(_ hex: String?) -> UInt32? { hex.flatMap { $0.count == 7 && $0.hasPrefix("#") ? UInt32($0.dropFirst(), radix: 16) : nil } }
}

/// The colour sliders' shades: a hue (0 to 360) at one strength, from nearly black to nearly white.
enum Shade {
    static func of(hue: Float, light: Float) -> UInt32 {
        let a = 0.62 * min(light, 1 - light)
        func f(_ n: Float) -> UInt32 {
            let k = (n + hue / 30).truncatingRemainder(dividingBy: 12)
            return UInt32(min(max((255 * (light - a * max(-1, min(k - 3, 9 - k, 1)))).rounded(), 0), 255))
        }
        return f(0) << 16 | f(8) << 8 | f(4)
    }

    /// The hue and lightness nearest to `rgb`, to put the sliders where a colour is.
    static func nearest(_ rgb: UInt32) -> (hue: Float, light: Float) {
        let r = Float(rgb >> 16 & 255) / 255, g = Float(rgb >> 8 & 255) / 255, b = Float(rgb & 255) / 255
        let hi = max(r, g, b), lo = min(r, g, b), d = hi - lo
        let hue: Float = d < 0.001 ? 200 : hi == r ? 60 * ((g - b) / d) : hi == g ? 60 * ((b - r) / d + 2) : 60 * ((r - g) / d + 4)
        return ((hue + 360).truncatingRemainder(dividingBy: 360), (hi + lo) / 2)
    }
}

/// Each bike's look, kept with its other settings, and the rider's pictures, which stay in the app's own storage on
/// this iPhone and out of its backups.
enum BikeLooks {
    /// The active bike's. `Bikes` keeps the others' beside it.
    static let key = "bikeLook"

    /// The look saved as `json`. A picture that is no longer there (an iPhone restored from a backup) is left out.
    static func read(_ json: String) -> BikeLook {
        guard var look = BikeLook(json: json) else { return .usual }
        if let p = look.picture {
            let there = { FileManager.default.fileExists(atPath: file($0).path) }
            if !there(p.file) { look.picture = nil } else if !there(p.raw) { look.picture?.raw = p.file }
        }
        return look
    }

    static var active: BikeLook { read(UserDefaults.standard.string(forKey: key) ?? "") }

    static func save(_ look: BikeLook) {
        UserDefaults.standard.set(look.json, forKey: key)
        sweep()
    }

    private static let home = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Looks", isDirectory: true)
    static func file(_ name: String) -> URL { home.appendingPathComponent((name as NSString).lastPathComponent) }

    /// Nothing is kept unless it can be kept out of backups.
    static func makeHome() throws {
        try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var url = home
        try url.setResourceValues(values)
    }

    /// Deletes the pictures no bike's look uses: replaced, removed, or picked and never saved.
    static func sweep() {
        let looks = UserDefaults.standard.dictionaryRepresentation().filter { $0.key == key || $0.key.hasPrefix(key + ".") }.values
        let used = Set(looks.compactMap { BikeLook(json: $0 as? String)?.picture }.flatMap { [$0.file, $0.raw] })
        Task.detached(priority: .utility) {
            for name in (try? FileManager.default.contentsOfDirectory(atPath: home.path)) ?? [] where !used.contains(name) {
                try? FileManager.default.removeItem(at: file(name))
            }
        }
    }
}
