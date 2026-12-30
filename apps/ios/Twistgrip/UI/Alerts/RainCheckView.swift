import SwiftUI
import TwistgripRides

/// The rain check: off until asked for, what it sends, and how the last one went. The board is
/// `design/mockups/2026-12-rain`.
struct RainCheckView: View {
    @Environment(RainCheck.self) private var rain
    @State private var asking = LaunchArgs.has("-openRainConsent")

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "Rain check", subtitle: "A heads-up when you switch the bike on and rain is likely in the next few hours.")
                VStack(alignment: .leading, spacing: Space.s8) {
                    Toggle(isOn: Binding(get: { rain.on }, set: { if $0 { asking = true } else { rain.set(false) } })) {
                        ListRow(title: "Check for rain", detail: rain.on ? "On" : "Off")
                    }
                    .tint(Pal.volt).accessibilityIdentifier("rain-on")
                    if rain.on {
                        line
                        ListRow(title: "Last check", detail: lastCheck).accessibilityElement(children: .combine).accessibilityIdentifier("rain-last")
                    }
                }
                .card(padding: Space.s16)
                if rain.on {
                    facts("After a long trip", [("Checked around your last ride", "If the bike has moved without the phone, this is the wrong area")],
                          note: "With no answer it says nothing at switch-on, rather than showing an old forecast.")
                }
                facts("What it sends", [
                    ("A rough area, about 10\u{00A0}km wide", "Where your last ride ended, rounded. Never your exact place"),
                    ("To Open-Meteo, a weather service", "Not to us. No name, no account, no bike"),
                    ("Once each time you switch the bike on", "At most once an hour"),
                ], note: "It never reads your location before a ride. The point it rounds is already saved with your last ride.")
                WeatherCredit(licence: true).padding(.horizontal, Space.s8)
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $asking) { RainConsent() }
    }

    private var line: some View { Rectangle().fill(Pal.hairline).frame(height: 1) }

    private func facts(_ title: String, _ rows: [(String, String)], note: String) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text(title).labelStyle()
            VStack(alignment: .leading, spacing: Space.s8) {
                ForEach(Array(rows.enumerated()), id: \.offset) { i, r in
                    if i > 0 { line }
                    ListRow(title: r.0, detail: r.1).accessibilityElement(children: .combine)
                }
            }
            .card(padding: Space.s16)
            Text(note).font(TGFont.caption).foregroundStyle(Pal.tx3).padding(.horizontal, Space.s8)
        }
    }

    /// What the latest check came to, as a sentence or two.
    private var lastCheck: String {
        let l = rain.last, at = l.forecast.map { moment($0.at) }, missed = moment(l.missAt ?? .now)
        switch l.miss {
        case nil:
            guard let f = l.forecast else { return "Not yet. The first is when you next switch the bike on" }
            return "\(moment(f.at)). \(f.rain != nil ? RainCheck.title(f) : "Rain wasn't likely in the next six hours")"
        case .noInternet: return at.map { "\($0). No internet since, so there's no forecast now" } ?? "\(missed). No internet, so there's no forecast"
        case .noAnswer: return at.map { "\($0). No answer since, so there's no forecast now" } ?? "\(missed). The service didn't answer, so there's no forecast"
        case .noArea: return "\(missed). Your last ride has no route, so there was no area to check"
        }
    }

    private func moment(_ d: Date) -> String { "\(CareDay.title(d)) \(d.formatted(date: .omitted, time: .shortened))" }
}

private struct RainConsent: View {
    @Environment(RainCheck.self) private var rain
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var large

    var body: some View {
        CareSheet(title: "Send a rough area to a weather service?", tall: large) {
            Text("Each time you switch the bike on, Twistgrip sends an area about 10\u{00A0}km wide to Open-Meteo, a weather service in Switzerland, and gets the forecast back. It also sees your internet address, as any website does, and says it deletes its logs after 90 days. You can turn this off any time.")
                .font(TGFont.bodyS).foregroundStyle(Pal.tx2).fixedSize(horizontal: false, vertical: true)
            Button("Turn on") { rain.set(true); dismiss() }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("rain-yes").padding(.top, Space.s8)
            Button("Not now") { dismiss() }.buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("rain-no")
        }
    }
}

/// Its licence asks for a link wherever its forecast shows.
private struct WeatherCredit: View {
    var licence = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            link("Weather data by Open-Meteo.com", "https://open-meteo.com/").accessibilityIdentifier("rain-credit")
            if licence { link("Licence: CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/").accessibilityIdentifier("rain-licence") }
        }
    }

    private func link(_ words: String, _ to: String) -> some View {
        Link(destination: URL(string: to)!) {
            Text(words).font(TGFont.caption).underline().foregroundStyle(Pal.tx3).multilineTextAlignment(.leading)
                .frame(minHeight: 44, alignment: .leading).contentShape(Rectangle())
        }
    }
}

/// At the top of Garage while rain is likely and the forecast is under an hour old; nothing at all otherwise.
struct RainHeadsUp: View {
    @Environment(RainCheck.self) private var rain
    let now: Date
    @State private var open = true

    var body: some View {
        // A forecast that has just come can be newer than the time the page was drawn for.
        if let f = rain.headsUp(at: max(now, rain.last.forecast?.at ?? now)) {
            VStack(alignment: .leading, spacing: Space.s8) {
                Button { open.toggle() } label: {
                    HStack(spacing: Space.s12) {
                        Image(systemName: "cloud.rain").font(.system(size: 24)).foregroundStyle(Pal.coolant).frame(width: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(RainCheck.title(f)).font(TGFont.button).foregroundStyle(Pal.tx1)
                            Text(RainCheck.whereText(f)).font(TGFont.caption).foregroundStyle(Pal.tx2)
                        }
                        .multilineTextAlignment(.leading)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, Space.s16).padding(.vertical, Space.s12)
                    .frame(minHeight: 56)
                    .background(Pal.bg2, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine)
                .accessibilityValue(open ? "Hours shown" : "Hours hidden")
                .accessibilityIdentifier("rain-heads-up")
                if open { RainHours(forecast: f) }
            }
        }
    }
}

private struct RainHours: View {
    let forecast: RainForecast
    private let tall = 72.0

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s12) {
            Text("Chance of rain, %").labelStyle()
            HStack(alignment: .bottom, spacing: 6) {
                ForEach(forecast.hours, id: \.start) { h in
                    VStack(spacing: 2) {
                        RoundedRectangle(cornerRadius: 6, style: .continuous)
                            .fill((h.pct ?? 0) >= RainForecast.likely ? Pal.coolant : Pal.bg3)
                            .frame(height: h.pct.map { max(4, tall * Double($0) / 100) } ?? 0)
                            .padding(.bottom, Space.s4)
                        Text(h.pct.map(String.init) ?? "–").font(TGFont.numS).monospacedDigit().foregroundStyle(h.pct == nil ? Pal.tx3 : Pal.tx1)
                        Text(RainCheck.hour(h.start)).font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                    .lineLimit(1).minimumScaleFactor(0.6)
                    .frame(maxWidth: .infinity)
                }
            }
            // Six across: past this size the hours would no longer fit.
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Chance of rain: " + forecast.hours.map { "\(RainCheck.hour($0.start)) \($0.pct.map { "\($0) percent" } ?? "not known")" }.joined(separator: ", "))
            .accessibilityIdentifier("rain-chart")
            VStack(alignment: .leading, spacing: 0) {
                Text("Forecast from \(forecast.at.formatted(date: .omitted, time: .shortened))").font(TGFont.caption).foregroundStyle(Pal.tx3)
                WeatherCredit()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding([.horizontal, .top], Space.s16).padding(.bottom, Space.s4)
        .background(Pal.bg1, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }
}
