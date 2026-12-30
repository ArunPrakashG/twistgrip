import SwiftUI
import TwistgripRides

/// The day something was done, in the middle of a sentence or on its own.
enum CareDay {
    /// "today", "yesterday", "14 Dec", "14 Dec 2025" for another year.
    static func words(_ d: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(d) { return "today" }
        if cal.isDateInYesterday(d) { return "yesterday" }
        let day = Date.FormatStyle.dateTime.day().month(.abbreviated)
        return d.formatted(cal.isDate(d, equalTo: .now, toGranularity: .year) ? day : day.year())
    }

    static func title(_ d: Date) -> String {
        let w = words(d)
        return w.prefix(1).uppercased() + w.dropFirst()
    }
}

/// A card's name with how things stand beside it.
struct CareTitle: View {
    let title: String
    let chip: (text: String, color: Color)

    var body: some View {
        HStack {
            Text(title).font(TGFont.button).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
            Spacer()
            Chip(text: chip.text, color: chip.color)
        }
    }

    static func chip(_ c: Upkeep.Care) -> (text: String, color: Color) {
        switch c {
        case .good: return ("On track", Pal.volt)
        case .soon: return ("Soon", Pal.amber)
        case .due: return ("Due", Pal.amber)
        case .unknown: return ("Waiting", Pal.tx3)   // no odometer yet, so nothing to count from
        }
    }
}

/// How much of a distance is used up. The words beside it say the same.
struct CareBar: View {
    let done: Double
    let color: Color
    let height: CGFloat

    var body: some View {
        GeometryReader { g in
            Capsule().fill(color).frame(width: g.size.width * CGFloat(min(max(done, 0), 1)))
        }
        .frame(height: height)
        .background(Pal.bg3)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }
}

struct CareNote: View {
    private let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, Space.s4)
    }
}

/// The page the lube and service sheets share.
struct CareSheet<Content: View>: View {
    /// A small line above the title.
    var kicker: String? = nil
    let title: String
    /// More in it than half the screen holds.
    var tall = false
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s12) {
                VStack(alignment: .leading, spacing: Space.s4) {
                    if let kicker { Text(kicker).labelStyle() }
                    Text(title).font(TGFont.titleM).foregroundStyle(Pal.tx1).accessibilityAddTraits(.isHeader)
                }
                content()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Space.s20)
            .padding(.top, Space.s32)
            .padding(.bottom, Space.s20)
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Pal.bg1)
        .presentationDetents(tall ? [.large] : [.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Pal.bg1)
    }
}

/// A labelled box in a sheet, with what it holds under the label.
struct CareField<Content: View>: View {
    let label: String
    /// As tall as the box beside it.
    var stretch = false
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s4) {
            Text(label).labelStyle().accessibilityHidden(true)
            content()
        }
        .padding(.horizontal, Space.s16)
        .padding(.vertical, Space.s12)
        .frame(maxWidth: .infinity, maxHeight: stretch ? .infinity : nil, alignment: .topLeading)
        .background(Pal.bg2, in: RoundedRectangle(cornerRadius: Space.card, style: .continuous))
    }
}

/// One of a few to pick from. The one picked is filled in.
struct PickChip: View {
    let text: Text
    let picked: Bool
    let pick: () -> Void

    var body: some View {
        Button(action: pick) {
            text.font(TGFont.bodyS).foregroundStyle(picked ? Pal.inkOnFill : Pal.tx1)
                .padding(.horizontal, Space.s16).padding(.vertical, Space.s8).frame(minHeight: 44)
                .background(picked ? Pal.volt : Pal.bg2, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(picked ? .isSelected : [])
    }
}

/// What is typed into a sheet's box. `keep` takes out what doesn't belong there.
struct EntryField: View {
    @Binding var text: String
    let empty: String
    let name: String
    let id: String
    let font: TGType
    let keyboard: UIKeyboardType
    let keep: (String) -> String

    var body: some View {
        TextField("", text: $text, prompt: Text(empty).foregroundStyle(Pal.tx4))
            .keyboardType(keyboard)
            .font(font).monospacedDigit().foregroundStyle(Pal.tx1).tint(Pal.volt)
            .accessibilityLabel(name)
            .accessibilityIdentifier(id)
            .onChange(of: text) { _, t in
                let kept = keep(t)
                if kept != t { text = kept }
            }
    }

    /// Digits and one kind of decimal mark, up to `most` characters.
    static func amount(_ most: Int) -> (String) -> String {
        { String($0.filter { ("0"..."9").contains($0) || $0 == "." || $0 == "," }.prefix(most)) }
    }
}

struct DateField: View {
    @Binding var at: Date

    var body: some View {
        CareField(label: "When") {
            DatePicker("When", selection: $at, in: ...Date.now).labelsHidden().tint(Pal.volt)
        }
    }
}

/// Whole kilometres, typed.
struct DigitsField: View {
    @Binding var text: String
    let digits: Int
    let name: String
    let id: String

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.s4) {
            TextField("", text: $text, prompt: Text("–").foregroundStyle(Pal.tx4))
                .keyboardType(.numberPad)
                .font(TGFont.numM).monospacedDigit().foregroundStyle(Pal.tx1).tint(Pal.volt)
                .accessibilityLabel(name)
                .accessibilityIdentifier(id)
                .onChange(of: text) { _, t in
                    let kept = String(t.filter { ("0"..."9").contains($0) }.prefix(digits))
                    if kept != t { text = kept }
                }
            Text("km").font(TGFont.bodyS).foregroundStyle(Pal.tx3).accessibilityHidden(true)
        }
    }
}

/// An odometer reading as typed. Untouched, it keeps the exact reading rather than the rounded one on show.
struct OdoText {
    private let from: Double?
    private let start: String
    var text: String

    init(_ km: Double?) {
        from = km
        start = km.map { String(Int($0.rounded())) } ?? ""
        text = start
    }

    var km: Double? {
        let v = text == start ? from : Double(text)
        return v.flatMap { $0 > 0 ? $0 : nil }
    }
}

struct OdoField: View {
    @Environment(BikeModel.self) private var bike
    @Binding var typed: OdoText
    let known: UpkeepStore.Odometer?
    /// Changing one logged before, whose reading isn't the bike's of now.
    let changing: Bool
    let id: String

    var body: some View {
        CareField(label: "Odometer") {
            DigitsField(text: $typed.text, digits: 6, name: "Odometer in kilometres", id: id)
            Text(note).font(TGFont.caption).foregroundStyle(Pal.tx3).fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("\(id)-note")
        }
    }

    private var note: String {
        guard let known else { return "The bike hasn't sent its odometer yet. Type what its display shows." }
        if let km = typed.km, km > known.km + 1 { return "That's more than the \(Upkeep.km(known.km)) the bike last showed." }
        if changing { return "The bike last showed \(Upkeep.km(known.km))." }
        if bike.source == .bike { return "Read from the bike now. Change it if it isn't right." }
        return "Last read \(Tyre.when(known.at)). Change it if it isn't right."
    }
}
