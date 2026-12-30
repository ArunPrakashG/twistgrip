import AVFoundation
import CallKit
import Observation
import TwistgripRides

/// The switches for spoken alerts and the speed alert, under Android's preference keys and defaults. Each alert that can
/// be read out also has its own, `Says.rawValue`.
enum VoicePrefs {
    static let on = "voice_on"
    static let headsetOnly = "voice_headset_only"

    static func flag(_ key: String, _ usual: Bool = true, _ d: UserDefaults = .standard) -> Bool {
        d.object(forKey: key) == nil ? usual : d.bool(forKey: key)
    }
}

/// What a rider hears: the speed alert's chime, and the important alerts read out in the phone's own voice, so what is
/// said never leaves it. Music gets quieter meanwhile. Android's `alerts/Voice.kt`.
///
/// It needs the `audio` background mode: with the phone in a pocket the app isn't in front, and iOS then plays nothing
/// for an app without it. The sound is only switched on for as long as an alert lasts.
@MainActor
@Observable
final class Voice {
    /// Whether the rider would hear the phone in their ears. Kept up as headsets come and go.
    private(set) var headset = Voice.listening()

    @ObservationIgnored private var lines = SpokenLines()
    @ObservationIgnored private var chiming = false
    @ObservationIgnored private let sound = Sound()
    @ObservationIgnored private let talker = AVSpeechSynthesizer()
    @ObservationIgnored private let calls = CXCallObserver()
    @ObservationIgnored private let ends = Ends()
    @ObservationIgnored private lazy var beeps: AVAudioPlayer? = {
        let p = try? AVAudioPlayer(data: Chime.wav)
        p?.delegate = ends
        return p
    }()
    @ObservationIgnored private var watching: [NSObjectProtocol] = []

    init() {
        talker.delegate = ends
        ends.said = { [weak self] in
            self?.lines.done()
            self?.next()
        }
        ends.chimed = { [weak self] in
            self?.chiming = false
            self?.quiet()
        }
        let c = NotificationCenter.default
        watching = [
            c.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.headset = Voice.listening() }
            },
            // A call or an alarm takes over.
            c.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
                let began = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt) == AVAudioSession.InterruptionType.began.rawValue
                MainActor.assumeIsolated { if began { self?.stop() } }
            },
        ]
    }

    static func listening() -> Bool {
        let ears: Set<AVAudioSession.Port> = [.bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .headphones, .usbAudio]
        return AVAudioSession.sharedInstance().currentRoute.outputs.contains { ears.contains($0.portType) }
    }

    /// Two short beeps.
    func chime() {
        guard !inCall, !chiming else { return }
        chiming = true
        Task {
            guard await sound.open(), beeps?.play() == true else { chiming = false; return quiet() }
        }
    }

    /// Reads out an alert that has just fired, if the rider wants this one.
    func alert(_ says: Says, _ text: String) {
        guard VoicePrefs.flag(VoicePrefs.on, false), VoicePrefs.flag(says.rawValue) else { return }
        guard !VoicePrefs.flag(VoicePrefs.headsetOnly) || Self.listening() else { return }
        lines.add(text, rank: says.rank, nowMs: Self.nowMs)
        next()
    }

    /// The settings page's sample. The rider asked for it, so it plays without a headset too.
    func sample(_ text: String) {
        guard !lines.saying else { return }
        lines.add(text, rank: 0, nowMs: Self.nowMs)
        next()
    }

    func stop() {
        lines.clear()
        talker.stopSpeaking(at: .immediate)
        beeps?.stop()
        chiming = false
        quiet()
    }

    /// Never over a call: the alert still shows, and is in the history.
    private var inCall: Bool { calls.calls.contains { !$0.hasEnded } }

    private func next() {
        if inCall { lines.clear() }
        guard let text = lines.next(nowMs: Self.nowMs) else { return quiet() }
        Task {
            guard let id = await Self.voice(), await sound.open() else { lines.clear(); return quiet() }
            let u = AVSpeechUtterance(string: text)
            u.voice = AVSpeechSynthesisVoice(identifier: id)
            // The alert's own sound goes first, and the music has a moment to get quieter.
            u.preUtteranceDelay = 0.45
            talker.speak(u)
        }
    }

    /// The music comes back.
    private func quiet() {
        guard !lines.saying, !chiming else { return }
        Task { await sound.close() }
    }

    private static var nowMs: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

    /// The English voice the phone reads with, or nil without one. Every voice on an iPhone works offline. The list of
    /// them takes a moment to read, so not on the main thread.
    nonisolated static func voice() async -> String? {
        await Task.detached {
            let own = AVSpeechSynthesisVoice.currentLanguageCode()
            let codes = (own.hasPrefix("en") ? [own] : []) + ["en-\(Locale.current.region?.identifier ?? "IN")", "en-GB", "en-US"]
            return (codes.lazy.compactMap { AVSpeechSynthesisVoice(language: $0) }.first { $0.language.hasPrefix("en") }
                ?? AVSpeechSynthesisVoice.speechVoices().first { $0.language.hasPrefix("en") })?.identifier
        }.value
    }

    /// The phone's sound, switched on and off in turn and away from the main thread, which it can hold up.
    private actor Sound {
        private var on = false

        /// Spoken guidance over music, as navigation does it: the music gets quieter, and a podcast pauses.
        func open() -> Bool {
            if on { return true }
            let s = AVAudioSession.sharedInstance()
            do {
                try s.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
                try s.setActive(true)
                on = true
            } catch {}
            return on
        }

        func close() {
            guard on else { return }
            on = false
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    /// Tells when the words or the beeps are over.
    private final class Ends: NSObject, AVSpeechSynthesizerDelegate, AVAudioPlayerDelegate {
        @MainActor var said: (() -> Void)?
        @MainActor var chimed: (() -> Void)?

        func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
            Task { @MainActor in said?() }
        }

        func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
            Task { @MainActor in chimed?() }
        }
    }
}

/// The speed alert's sound, two short beeps, made here instead of shipped as a file.
private enum Chime {
    static let wav: Data = {
        let rate = 44_100
        var pcm: [Int16] = []
        for beep in 0..<2 {
            let n = rate * 12 / 100
            for i in 0..<n {
                let t = Double(i) / Double(rate)
                // Faded in and out over 8 ms, so it doesn't click.
                let edge = min(1, Double(min(i, n - i)) / (Double(rate) * 0.008))
                pcm.append(Int16(edge * (0.55 * sin(2 * .pi * 1_200 * t) + 0.25 * sin(2 * .pi * 2_400 * t)) * 32_000))
            }
            if beep == 0 { pcm += [Int16](repeating: 0, count: rate * 9 / 100) }
        }
        var d = Data()
        func put<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        let bytes = UInt32(pcm.count * 2)
        d += Data("RIFF".utf8); put(36 + bytes); d += Data("WAVEfmt ".utf8)
        put(UInt32(16)); put(UInt16(1)); put(UInt16(1)); put(UInt32(rate)); put(UInt32(rate * 2)); put(UInt16(2)); put(UInt16(16))
        d += Data("data".utf8); put(bytes)
        pcm.forEach { put($0) }
        return d
    }()
}
