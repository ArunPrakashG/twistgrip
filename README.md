<p align="center">
  <a href="https://twistgrip.arunprakashg.com"><img src="store/github/banner.png" alt="Twistgrip. Your bike, live on your phone. Cockpit, ride replay, fuel cost and insights, on Android, iPhone and Wear OS." width="100%"></a>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.arunprakashg.twistgrip"><img src="https://img.shields.io/github/v/release/ArunPrakashG/twistgrip?label=Google%20Play&logo=googleplay&logoColor=white&labelColor=18191D&color=D0FA40&style=for-the-badge" alt="Get it on Google Play"></a>
  <a href="https://apps.apple.com/app/twistgrip/id6847713673"><img src="https://img.shields.io/itunes/v/6847713673?label=App%20Store&logo=appstore&logoColor=white&labelColor=18191D&color=D0FA40&style=for-the-badge" alt="Get it on the App Store"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/ArunPrakashG/twistgrip?labelColor=18191D&color=33353B&style=for-the-badge" alt="License: GPL-3.0"></a>
</p>

<p align="center">
  <a href="https://twistgrip.arunprakashg.com">Website</a> &nbsp;·&nbsp;
  <a href="https://github.com/ArunPrakashG/twistgrip/releases">What's new</a> &nbsp;·&nbsp;
  <a href="docs/RTR310-BLE-PROTOCOL.md">Bluetooth protocol</a> &nbsp;·&nbsp;
  <a href="https://github.com/ArunPrakashG/twistgrip/discussions">Discussions</a> &nbsp;·&nbsp;
  <a href="CONTRIBUTING.md">Contributing</a>
</p>

Twistgrip is a free app for TVS bikes with a Bluetooth cluster, on Android and iPhone, with a Wear OS app and watch face. It connects when you turn the key, shows what the bike reports as a live cockpit, records every ride and works out what it cost. No account needed, no ads and no analytics. Your rides stay on your phone. Only the ones you take on a group ride go to that group.

No bike nearby? The demo bike invents a ride, so you can try every screen.

<p align="center">
  <img src="store/github/screen-cockpit.png" alt="Live cockpit with speed, gear, revs and shift lights" width="24%">
  <img src="store/github/screen-replay.png" alt="Ride replay on the route, coloured by speed" width="24%">
  <img src="store/github/screen-insights.png" alt="Insights with a rider score and its parts" width="24%">
  <img src="store/github/screen-fuel.png" alt="Fuel left, range and what riding cost this month" width="24%">
</p>

## What it does

What is in the store versions today: 0.29 on Android and 1.3.0 on iPhone. The iPhone app is newer and catching up; [#309](https://github.com/ArunPrakashG/twistgrip/issues/309) tracks what's left.

| | Android | iPhone |
|---|:-:|:-:|
| **Live cockpit**: speed, revs, gear, throttle and shift lights | ✓ | ✓ |
| **Rides**: recorded on their own, replayed second by second, exported as GPX and CSV | ✓ | ✓ |
| **Fuel**: range, litres and cost for each ride, priced from your fill-ups | ✓ | ✓ |
| **Insights**: a rider score, braking, shifting and economy by speed. Never a reward for top speed | ✓ | ✓ |
| **Bike health**: battery, engine temperature, fault lights, and tyre pressures if your bike has the sensors | ✓ | ✓ |
| **Alerts**: indicator left on, low fuel, key left on | ✓ | ✓ |
| **Group rides**: how far away everyone is, who has stopped, who needs fuel or a break | ✓ | ✓ |
| **Several bikes**, each with its own rides and figures | ✓ | ✓ |
| **Your bike in 3D**: turn it with a finger, choose its paint, and add a number, a name or your own picture. RTR 310 only | ✓ | ✓ |
| **Lock screen**: the ride in progress, and in the Dynamic Island on iPhone | ✓ | ✓ |
| **Mounted mode**: turn the phone for a full-width cockpit | ✓ | |
| **Your year or month** as a picture to share | ✓, with your own bike on it | ✓ |
| **Upkeep**: chain lube, service, and papers with a reminder before they run out | ✓ | ✓ |
| **Long trips, regular routes and running costs** | ✓ | ✓ |
| **On the bike's display**: caller, phone battery and signal; song and directions are experimental | ✓ | Your name and the time |
| **Spoken alerts, rain check and planned GPX routes** | ✓ | ✓ |
| **Action camera**: record with the ride | ✓ | Planned |
| **Widgets, and ride events** for Tasker, MacroDroid and Samsung Routines | ✓ | |
| **On the wrist**: a Wear OS ride screen, tile, complications and watch face | ✓ | |

## Which bikes

The TVS Apache RTR 310 is the one it was built on and tested with. These can be picked too, but nobody has reported a ride on one with Twistgrip yet, and the app says so: RR 310, RTR 160 and 180, newer Apache models, Apache N597, Ronin, Jupiter, Zest 110 and newer Ntorq 125. If you ride one, [tell us how it goes](https://github.com/ArunPrakashG/twistgrip/issues/new?template=bike.yml). [docs/MODELS.md](docs/MODELS.md) has the details for each.

Twistgrip is an independent project. It is not made, endorsed or supported by TVS Motor Company. See [Trademarks](#trademarks).

## What's in this repository

| Path | What it is |
|---|---|
| `docs/RTR310-BLE-PROTOCOL.md` | **Start here.** GATT layout, frame format, XOR and checksum, start-up handshake, every decoded field, commands, hidden data points. `[live]` = confirmed on the bike, `[code]` = not confirmed on a bike yet |
| `AGENTS.md`, `CLAUDE.md`, `.claude/rules/` | How to work in this repo: layout, commands, pull requests and the rules every change keeps. Read by people and by coding agents |
| `docs/DESIGN-SYSTEM.md` | Night Circuit, the design language: colour, type, space, motion, components and how the app writes |
| `docs/TECH-STACK.md` | The stack and architecture. The code calls the app Pitwall, its codename; its packages are `com.arunprakashg.pitwall` |
| `apps/site/` | The website: privacy policy, support, store links |
| `services/api/` | The optional server for groups and live group rides: one Rust binary on Postgres. See its README and `docs/BACKEND-PLAN.md` |
| `releases/` | Release notes and checksums for each app version |
| `store/` | Listing text and pictures for both stores and this page, and the scripts that lay them out from app captures |
| `apps/android/` | The Gradle project (Kotlin, Compose, Android 12 and later): `app/`, `wear/`, `watchface/`, `core/protocol/` (plain-Kotlin decoder, frame builder, replay source, demo ride), `core/designsystem/` (Night Circuit theme, fonts, components) |
| `apps/ios/` | The iPhone app, on the App Store: Swift and SwiftUI, iOS 17, with `TwistgripKit`, the Swift port of the protocol. See its README |
| `shared/protocol-fixtures/` | Frames and decoded values from the Kotlin core that the Swift tests replay, so both apps read the bike the same way |
| `research/tools/rtr310.py` | Mac/Linux CLI client (Python + bleak): connect, decode, `--watch` changed-bytes mode, `--replay` of captures |
| `research/tools/capture-scripts/` | Scan, probe and guided-capture scripts used for the live tests |
| `research/captures/` | Raw notification logs from the live sessions (`guided*.out` = spoken-prompt control mapping), plus the phone-side log of the first ignition off/on test. The VIN, MAC and Bluetooth name in them are replaced with made-up values |
| `research/screenshots/` | The first versions running against a real bike |

## How the bike talks

- Service `5456534D-5647-5341-5342-454E544F5251`; notify `0x5354`; write `0x5352` (with response). No auth on the RTR 310.
- 20-byte frames; bytes 2..18 XOR `0xEA`; checksum `sum(plain[0..18]) % 256 == 255`.
- The bike is silent until it receives a `5B 4A` status frame; resend every 2 s. Streaming stops about 9 s after the last one.
- Ignition off does **not** drop the BLE link; a client has to detect a silent link.
- Twistgrip writes only the `5B 4A` status frame and display frames (rider name, caller, music, navigation, short text). Other frames the official app can send change stored settings on the bike; don't experiment with them on a bike you rely on.

## Build it

Android:

```bash
cd apps/android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # or your SDK path; needs platform 37
./gradlew build                                      # JDK 17+; runs the protocol tests too
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

iPhone, on a Mac with Xcode and XcodeGen: see [apps/ios/README.md](apps/ios/README.md). Server: see [services/api/README.md](services/api/README.md). The tests and checks for each part are in [AGENTS.md](AGENTS.md).

On Android the app pairs through the system's companion-device picker and starts when the bike comes in range, so it needs no wake lock. With "Share ride events" on in Settings it broadcasts `com.arunprakashg.pitwall.action.*` events (bike connected or disconnected, ride started or ended, parked, alert) for automation apps.

## Open questions

- What `5A 11[14]` is.
- Whether the engine temperature offset is 25 or 40.
- The unit of the `5A 12[13..14]` fuel counter.

## Forks

You're welcome to fork and build on this under the license. If you publish a build, give it your own app name, icon and application ID (`applicationId` in `apps/android/app/build.gradle.kts`), and point `API_BASE` at your own server (`services/api`) if you want groups. Signing keys come from a `keystore.properties` you create; it is git-ignored.

## Contributing

Issues and pull requests are welcome. Captures from other TVS models are especially useful: replace the VIN, MAC and Bluetooth name before you share one. Start with [CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md). For security problems, see [SECURITY.md](SECURITY.md).

## License

Copyright (C) 2026 [Arun Prakash](https://arunprakashg.com).

- The app, the protocol library, the tools, the site and the docs: [GPL-3.0-or-later](LICENSE).
- The server in `services/api/`: [AGPL-3.0-or-later](services/api/LICENSE).

## Trademarks

TVS, Apache, RTR, Ronin, Jupiter, Zest and Ntorq are trademarks of TVS Motor Company. They are used here only to say which bikes the app works with. The Twistgrip name and icon are not covered by the code license; forks should use their own.
