# Twistgrip

A free Android and iPhone app (with a Wear OS watch app and watch face) for TVS bikes with a Bluetooth cluster. The TVS Apache RTR 310 is the first model tested on a real bike; others are listed in the app's model picker, marked by how far along they are. It talks to the bike's cluster over Bluetooth LE and shows live telemetry, logs rides, and raises alerts, with no wake locks and no always-on location. It's on [Google Play](https://play.google.com/store/apps/details?id=com.arunprakashg.twistgrip) and the [App Store](https://apps.apple.com/app/twistgrip/id6847713673), and the site is [twistgrip.arunprakashg.com](https://twistgrip.arunprakashg.com). Made by [Arun Prakash](https://arunprakashg.com).

This repository also holds the BLE protocol notes, the capture logs and tools used to work it out, and the optional group-ride server.

Twistgrip is an independent project. It is not made, endorsed or supported by TVS Motor Company. See [Trademarks](#trademarks).

## Contents

| Path | What it is |
|---|---|
| `docs/RTR310-BLE-PROTOCOL.md` | **Start here.** GATT layout, frame format, XOR and checksum, start-up handshake, every decoded field, commands, hidden data points. `[live]` = confirmed on the bike, `[code]` = from analysing the official app only |
| `AGENTS.md`, `CLAUDE.md`, `.claude/rules/` | How to work in this repo: layout, commands, pull requests and the rules every change keeps. Read by people and by coding agents |
| `docs/DESIGN-SYSTEM.md` | Night Circuit, the design language: colour, type, space, motion, components and how the app writes |
| `docs/TECH-STACK.md` | The stack, architecture and build order for the Pitwall redesign (the app ships as **Twistgrip**, package `com.arunprakashg.pitwall`; Pitwall stays the codename in code) |
| `apps/site/` | The website: privacy policy, support, store links |
| `services/api/` | The optional backend for groups and live group rides: one Rust binary on Postgres. See its README and `docs/BACKEND-PLAN.md` |
| `releases/` | Release notes and checksums for each app version |
| `store/` | Play Store listing text and graphics, Instagram carousel and story, and `compose.py` that lays them out from emulator captures |
| `apps/android/` | The Gradle project (Kotlin, Compose, minSdk 31: Android 12): `app/`, `core/protocol/` (plain-Kotlin decoder, frame builder, replay source, demo ride), `core/designsystem/` (Night Circuit theme, fonts, components) |
| `apps/ios/` | The iPhone app, on the App Store: Swift and SwiftUI, iOS 17, with `TwistgripKit`, the Swift port of the protocol. See its README |
| `shared/protocol-fixtures/` | Frames and decoded values from the Kotlin core that the Swift tests replay, so both apps read the bike the same way |
| `research/tools/rtr310.py` | Mac/Linux CLI client (Python + bleak): connect, decode, `--watch` changed-bytes mode, `--replay` of captures |
| `research/tools/capture-scripts/` | Scan, probe and guided-capture scripts used for the live tests |
| `research/captures/` | Raw notification logs from the live sessions (`guided*.out` = spoken-prompt control mapping), plus the phone-side log of the first ignition off/on test. The VIN, MAC and Bluetooth name in them are replaced with made-up values |
| `research/screenshots/` | The v0.x app running against the live bike |

## Key facts

- Service `5456534D-5647-5341-5342-454E544F5251`; notify `0x5354`; write `0x5352` (with response). No auth on the RTR 310.
- 20-byte frames; bytes 2..18 XOR `0xEA`; checksum `sum(plain[0..18]) % 256 == 255`.
- The bike is silent until it receives a `5B 4A` status frame; resend every 2 s. Streaming stops about 9 s after the last one.
- Ignition off does **not** drop the BLE link; a client has to detect a silent link.
- Twistgrip writes only the `5B 4A` status frame and display frames (rider name, caller, music, navigation, short text). Other frames the official app can send change stored settings on the bike; don't experiment with them on a bike you rely on.

## App build and install

```bash
cd apps/android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # or your SDK path; needs platform 37
./gradlew build                                      # JDK 17+; runs the protocol tests too
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app pairs through the Android companion-device picker (Settings tab), auto-starts when the bike advertises, logs rides to CSV/GPX, and raises alerts for indicator left on, battery, MIL and low fuel. Each ride shows the litres it burned and what they cost, priced from your last fill-up with a price (there is no free, keyless fuel-price API for India). With "Share ride events" on in Settings, it broadcasts `com.arunprakashg.pitwall.action.*` events (bike connected or disconnected, ride started or ended, parked, alert) for Tasker, MacroDroid and Samsung Routines; static shortcuts open the cockpit, Find my bike, fuel and the launch timer.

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

TVS, Apache and RTR are trademarks of TVS Motor Company. They are used here only to say which bikes the app works with. The Twistgrip name and icon are not covered by the code license; forks should use their own.
