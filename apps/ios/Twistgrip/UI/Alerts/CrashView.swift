import SwiftUI
import TwistgripRides
import UIKit

/// Holds the question in a window of its own, so it comes up over the cockpit, a sheet or a dialog alike.
@MainActor
final class CrashWindow {
    private var window: UIWindow?
    private weak var before: UIWindow?

    func show(_ view: some View) {
        guard window == nil, let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        before = scene.keyWindow
        before?.endEditing(true)
        let w = UIWindow(windowScene: scene)
        w.windowLevel = .alert + 1
        w.overrideUserInterfaceStyle = .dark
        w.rootViewController = UIHostingController(rootView: view)
        w.alpha = 0
        w.makeKeyAndVisible()
        window = w
        UIView.animate(withDuration: 0.2) { w.alpha = 1 }
    }

    func hide() {
        guard let w = window else { return }
        window = nil
        w.endEditing(true)
        before?.makeKey()
        UIView.animate(withDuration: 0.2) { w.alpha = 0 } completion: { _ in w.isHidden = true }
    }
}

/// One hard knock: the question, until the rider says they came off, and then what happened, in their words. The board
/// is `design/mockups/2026-12-crash-check`.
struct CrashView: View {
    let id: Int64
    @Environment(CrashChecks.self) private var crash

    var body: some View {
        ZStack {
            Pal.bg0.ignoresSafeArea()
            if let r = crash.of(id) {
                if r.answer == .cameOff { CrashNote(record: r) } else { CrashQuestion(record: r) }
            }
        }
        .tint(Pal.volt)
    }
}

private struct CrashQuestion: View {
    let record: CrashRecord
    @Environment(CrashChecks.self) private var crash
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    var body: some View {
        GeometryReader { g in
            if large {
                // No room for both at the largest sizes, so the answers come first after the question.
                ScrollView {
                    VStack(alignment: .leading, spacing: Space.s24) {
                        question
                        answers
                        facts
                        small
                    }
                    .padding(Space.s20)
                }
            } else {
                VStack(spacing: Space.s12) {
                    ScrollView {
                        VStack(alignment: .leading, spacing: Space.s24) {
                            question
                            facts
                        }
                        .padding(.horizontal, Space.s8)
                        .frame(maxWidth: .infinity, minHeight: g.size.height * 0.55, alignment: .leading)
                    }
                    .scrollBounceBehavior(.basedOnSize)
                    answers
                    small
                }
                .padding(Space.s16)
            }
        }
        .scrollIndicators(.hidden)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("crash-question")
    }

    private var question: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 40, weight: .medium)).foregroundStyle(Pal.amber).accessibilityHidden(true)
                .padding(.bottom, Space.s8)
            Text("Did you come off?").font(TGFont.archivo(40, width: 112, weight: 700)).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
            Text("The phone felt a hard knock and the bike stopped.").font(TGFont.body).foregroundStyle(Pal.tx2)
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private var facts: some View {
        VStack(spacing: Space.s12) {
            fact("Time", record.time)
            RowDivider()
            fact("Speed before it", record.speed)
            RowDivider()
            fact("Bike since then", record.moved ? "Moved" : "Not moved").accessibilityIdentifier("crash-moved")
        }
        .card()
    }

    private func fact(_ name: String, _ value: String) -> some View {
        SideBySide(alignment: .firstTextBaseline) {
            Text(name).font(TGFont.bodyS).foregroundStyle(Pal.tx3)
            if !large { Spacer(minLength: Space.s8) }
            Text(value).font(TGFont.button).foregroundStyle(Pal.tx1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    private var answers: some View {
        VStack(spacing: Space.s12) {
            Button { crash.answer(record.id, .falseAlarm) } label: { Text("I'm fine, false alarm").frame(minHeight: 72) }
                .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("crash-fine")
            Button { crash.answer(record.id, .cameOff) } label: { Text("Yes, I came off").frame(minHeight: 72) }
                .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("crash-came-off")
        }
    }

    private var small: some View {
        Text("Only this phone keeps your answer. Twistgrip doesn't call or message anyone. If someone is hurt, call 112.")
            .font(TGFont.caption).foregroundStyle(Pal.tx3)
            .multilineTextAlignment(large ? .leading : .center)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: large ? .leading : .center)
    }
}

/// After a yes, and again from the ride's page: what happened, now or later.
private struct CrashNote: View {
    let record: CrashRecord
    @Environment(CrashChecks.self) private var crash
    @State private var text: String

    init(record: CrashRecord) {
        self.record = record
        _text = State(initialValue: record.note)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s16) {
                ScreenHeader(title: "Logged with this ride", subtitle: "\(record.summary). You can add to it now or later.")
                CareField(label: "What happened") {
                    TextField("", text: $text, prompt: Text("Gravel on a left turn…").foregroundStyle(Pal.tx4), axis: .vertical)
                        .font(TGFont.body).foregroundStyle(Pal.tx1)
                        .lineLimit(1...8)
                        .onChange(of: text) { _, v in if v.count > CrashRecord.noteMax { text = String(v.prefix(CrashRecord.noteMax)) } }
                        .accessibilityLabel("What happened")
                        .accessibilityIdentifier("crash-note-field")
                }
                SideBySide(spacing: Space.s8) {
                    Button("Not now") { crash.close() }.buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("crash-note-later")
                    Button("Save") { crash.note(record.id, text); crash.close() }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("crash-note-save")
                }
            }
            .padding(.horizontal, Space.s20)
            .padding(.vertical, Space.s32)
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
    }
}
