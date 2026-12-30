import CoreImage.CIFilterBuiltins
import SwiftUI
import TwistgripGroups
import UIKit

// Pieces the group screens share.

/// A pushed group screen: its title, what just went wrong or right, and the rest.
struct GroupPage<Content: View>: View {
    let title: String
    var subtitle: String?
    var error: String?
    var said: String?
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: title, subtitle: subtitle)
                if let error { GroupNote(error, color: Pal.amber).accessibilityIdentifier("group-error") }
                if let said { GroupNote(said).accessibilityIdentifier("group-said") }
                content()
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .tint(Pal.tx1)
    }
}

struct GroupNote: View {
    let text: String
    let color: Color
    init(_ text: String, color: Color = Pal.tx2) { self.text = text; self.color = color }
    var body: some View {
        Text(text).font(TGFont.bodyS).foregroundStyle(color).fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A labelled card of rows.
struct GroupSection<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content
    var body: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) { content() }.card(padding: Space.s16)
        }
    }
}

struct RowDivider: View {
    var body: some View { Rectangle().fill(Pal.hairline).frame(height: 1) }
}

struct GroupField: View {
    let hint: String
    @Binding var text: String
    var max: Int
    var lines = 1
    var id: String
    var body: some View {
        TextField("", text: $text, prompt: Text(hint).foregroundStyle(Pal.tx3), axis: lines > 1 ? .vertical : .horizontal)
            .lineLimit(lines...Swift.max(lines, 4))
            .font(TGFont.body).foregroundStyle(Pal.tx1)
            .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
            .frame(minHeight: 52)
            .background(Pal.bg2, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
            .onChange(of: text) { _, v in if v.count > max { text = String(v.prefix(max)) } }
            .accessibilityLabel(hint)
            .accessibilityIdentifier(id)
    }
}

/// The group's picture, or its first letter.
struct GroupPicture: View {
    let title: String
    var image: UIImage?
    var size: CGFloat = 44
    var body: some View {
        Group {
            if let image { Image(uiImage: image).resizable().scaledToFill() }
            else { Text(title.prefix(1).uppercased()).font(TGFont.button).foregroundStyle(Pal.tx2) }
        }
        .frame(width: size, height: size)
        .background(Pal.bg3)
        .clipShape(Circle())
        .accessibilityHidden(true)
    }
}

func ridersText(_ n: Int) -> String { "\(n) \(n == 1 ? "rider" : "riders")" }

/// The code in an invite link, or a bare code, long or short.
func inviteCode(_ text: String) -> String {
    let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
    let afterHash = t.split(separator: "#").last.map(String.init) ?? ""
    return afterHash.split(separator: "/").last.map(String.init) ?? ""
}

/// `twistgrip://join/<code>` from the invite page's button, or the invite link itself.
func inviteCode(from url: URL) -> String? {
    let code: String
    switch url.scheme {
    case "twistgrip" where url.host() == "join": code = url.lastPathComponent
    case "https" where url.host() == "twistgrip.arunprakashg.com" && url.path().hasPrefix("/join"): code = url.fragment() ?? ""
    default: return nil
    }
    return code.isEmpty || code == "/" ? nil : code
}

// MARK: Signals

extension SignalKind {
    var title: String {
        switch self {
        case .fuel: return "Fuel"
        case .stop: return "Break"
        case .wait: return "Wait"
        case .help: return "Need help"
        }
    }

    var hint: String {
        switch self {
        case .fuel: return "I need to fill up"
        case .stop: return "Stop soon?"
        case .wait: return "I've dropped back"
        case .help: return "Hold to send"
        }
    }

    var icon: String {
        switch self {
        case .fuel: return "fuelpump"
        case .stop: return "cup.and.saucer"
        case .wait: return "pause.circle"
        case .help: return "exclamationmark.triangle"
        }
    }

    func color(_ p: Palette) -> Color {
        switch self {
        case .fuel: return p.warn
        case .help: return p.danger
        default: return p.tx1
        }
    }
}

private func ago(_ at: Date, _ now: Date) -> String {
    let min = Int(now.timeIntervalSince(at) / 60)
    return min < 1 ? "just now" : min < 60 ? "\(min) min ago" : "\(min / 60) h ago"
}

/// "Needs fuel · 2 min ago", with the rider's name in front where it isn't beside it.
struct SignalLine: View {
    @Environment(\.pal) private var p
    let signal: RiderSignal
    let now: Date
    var name: String?

    var body: some View {
        let says = signal.kind.says
        HStack(spacing: 6) {
            Image(systemName: signal.kind.icon).font(.system(size: 14, weight: .semibold)).accessibilityHidden(true)
            Text((name.map { "\($0) \(says)" } ?? says.prefix(1).uppercased() + says.dropFirst()) + " · " + ago(signal.at, now))
                .font(TGFont.archivo(14, weight: 600))
        }
        .foregroundStyle(signal.kind.color(p))
    }
}

/// The four signals, large enough for a glove. "Need help" takes a hold, so a bump can't send it.
struct SignalTiles: View {
    let onTell: (SignalKind) -> Void
    var body: some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible())], spacing: 10) {
            ForEach(SignalKind.allCases, id: \.self) { k in SignalTile(kind: k) { onTell(k) } }
        }
    }
}

private struct SignalTile: View {
    @Environment(\.pal) private var p
    let kind: SignalKind
    let onTell: () -> Void
    @State private var holding = false

    var body: some View {
        if kind == .help {
            tile
                .onLongPressGesture(minimumDuration: 0.8, perform: onTell) { on in
                    withAnimation(on ? .linear(duration: 0.8) : .easeOut(duration: 0.2)) { holding = on }
                }
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { onTell() }
        } else {
            Button(action: onTell) { tile }.buttonStyle(.plain)
        }
    }

    private var tile: some View {
        VStack(alignment: .leading, spacing: 0) {
            Image(systemName: kind.icon).font(.system(size: 26, weight: .medium)).foregroundStyle(kind.color(p)).frame(height: 30)
            Spacer(minLength: Space.s8)
            Text(kind.title).font(TGFont.archivo(19, weight: 700)).foregroundStyle(p.tx1)
            Text(holding ? "Keep holding" : kind.hint).font(TGFont.archivo(13)).foregroundStyle(p.tx3)
        }
        .padding(Space.s16)
        .frame(maxWidth: .infinity, minHeight: 116, alignment: .leading)
        .background(alignment: .leading) {
            GeometryReader { g in kind.color(p).opacity(0.25).frame(width: holding ? g.size.width : 0) }
        }
        .background(p.bg2)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("signal-\(kind.title)")
    }
}

/// The card a signal is told in: an icon, two lines, and what to do about it.
struct SignalCard<Action: View>: View {
    @Environment(\.pal) private var p
    let kind: SignalKind
    let title: String
    let detail: String?
    /// Grey while the signal hasn't gone out yet.
    var waiting = false
    @ViewBuilder let action: () -> Action

    var body: some View {
        let tint = waiting ? p.tx3 : kind.color(p)
        HStack(spacing: Space.s12) {
            Image(systemName: kind.icon).font(.system(size: 24, weight: .medium)).foregroundStyle(tint).frame(width: 32).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(TGFont.archivo(19, weight: 700)).foregroundStyle(p.tx1).lineLimit(1).minimumScaleFactor(0.7)
                if let detail { Text(detail).font(TGFont.archivo(13)).foregroundStyle(p.tx2) }
            }
            Spacer(minLength: Space.s8)
            action()
        }
        .padding(.leading, Space.s16).padding(.trailing, Space.s8)
        .frame(maxWidth: .infinity, minHeight: 72)
        .background(p.bg2, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(tint.opacity(0.4), lineWidth: 1.5))
    }
}

/// This rider's own signal, with a way to take it back. "Seen by" counts phones that have it, not riders who looked.
struct SentCard: View {
    @Environment(\.pal) private var p
    let mine: MySignal
    let onTakeBack: () -> Void

    var body: some View {
        SignalCard(kind: mine.kind, title: mine.sent ? "\(mine.kind.title) sent" : mine.kind.title,
                   detail: !mine.sent ? "Not sent yet" : mine.outOf == 0 ? "Nobody else is on the ride yet" : "Seen by \(mine.gotBy) of \(mine.outOf)", waiting: !mine.sent) {
            Button("Take back", action: onTakeBack)
                .font(TGFont.archivo(15, weight: 600)).foregroundStyle(p.tx1)
                .padding(.horizontal, Space.s12).frame(minHeight: 56)
                .buttonStyle(.plain)
        }
    }
}

// MARK: Sharing an invite

struct ShareSheet: UIViewControllerRepresentable {
    let text: String
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [text], applicationActivities: nil) }
    func updateUIViewController(_ c: UIActivityViewController, context: Context) {}
}

/// A short code to read out at a stop, for riders who can't scan or be sent a link. The screen stays on.
struct InviteCode: View {
    let title: String
    let code: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase

    var body: some View {
        ScrollView {
            VStack(spacing: Space.s20) {
                Text(title).font(TGFont.titleM).foregroundStyle(Pal.tx1).multilineTextAlignment(.center)
                VStack(spacing: Space.s4) {
                    Text("Code").labelStyle()
                    // One line whatever the text size: a code broken in two gets read out wrong.
                    Text(code).font(TGFont.numL).foregroundStyle(Pal.volt)
                        .lineLimit(1).minimumScaleFactor(0.4)
                        .accessibilityLabel(Self.spelledOut(code))
                }
                GroupNote("Riders open Groups, tap Join with a link or code, and type this. It works for 24 hours, or until you turn off old invites.")
                Button("Done") { dismiss() }.buttonStyle(PrimaryButtonStyle())
            }
            .padding(Space.s24)
        }
        .background(Pal.bg0)
        .presentationDetents([.medium, .large])
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
        .onChange(of: phase) { _, p in UIApplication.shared.isIdleTimerDisabled = p == .active }
    }

    /// "K 7 M, 4 2 Q", so VoiceOver says each letter.
    private static func spelledOut(_ code: String) -> String {
        code.split(separator: "-").map { $0.map(String.init).joined(separator: " ") }.joined(separator: ", ")
    }
}

/// An invite link as a QR code, for a phone held up to the group: full brightness, and the screen stays on.
struct InviteQR: View {
    let title: String
    let link: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var brightness: CGFloat?

    var body: some View {
        VStack(spacing: Space.s20) {
            Text(title).font(TGFont.titleM).foregroundStyle(Pal.tx1).multilineTextAlignment(.center)
            if let code = Self.code(link) {
                Image(uiImage: code.image).interpolation(.none).resizable().scaledToFit()
                    // Four modules of white around it, which readers need.
                    .padding(280 * 4 / CGFloat(code.modules + 8))
                    .frame(width: 280, height: 280)
                    .background(.white)
                    .clipShape(RoundedRectangle(cornerRadius: Space.card))
                    .accessibilityLabel("QR code to join \(title)")
            }
            GroupNote("Riders scan this with their phone's camera to join. It works for 30 days, and anyone with a photo of it can use it until you turn off old invites.")
            Button("Done") { dismiss() }.buttonStyle(PrimaryButtonStyle())
        }
        .padding(Space.s24)
        .frame(maxHeight: .infinity)
        .background(Pal.bg0)
        .presentationDetents([.large])
        .onAppear { bright(true) }
        .onDisappear { bright(false) }
        .onChange(of: phase) { _, p in bright(p == .active) }
    }

    private func bright(_ on: Bool) {
        UIApplication.shared.isIdleTimerDisabled = on
        if on, brightness == nil { brightness = UIScreen.main.brightness; UIScreen.main.brightness = 1 }
        else if !on, let b = brightness { UIScreen.main.brightness = b; brightness = nil }
    }

    private static func code(_ text: String) -> (image: UIImage, modules: Int)? {
        let f = CIFilter.qrCodeGenerator()
        f.message = Data(text.utf8)
        f.correctionLevel = "M"
        // The filter draws one pixel a module, with one module of white around it.
        guard let out = f.outputImage?.cropped(to: f.outputImage!.extent.insetBy(dx: 1, dy: 1)),
              let cg = CIContext().createCGImage(out, from: out.extent) else { return nil }
        return (UIImage(cgImage: cg), Int(out.extent.width))
    }
}
