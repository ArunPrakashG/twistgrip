# Twistgrip for iPhone

A native SwiftUI app, iOS 17 and later. It reads the same cluster over Bluetooth LE as the Android app and follows the same rules (see `AGENTS.md`). Version 1.0 is on the [App Store](https://apps.apple.com/app/twistgrip/id6847713673), with beta builds on TestFlight. One rider has connected it to a bike (#168); nobody has checked a whole ride on a real bike from an iPhone yet.

## Layout

| Path | What it is |
|---|---|
| `project.yml` | XcodeGen spec. `xcodegen` writes `Twistgrip.xcodeproj` and `Twistgrip/Info.plist`, both git-ignored |
| `TwistgripKit/` | Swift package `TwistgripProtocol`: frame decoder, frame builder, model profiles, demo ride and route, capture reader. No UIKit. A port of `apps/android/core/protocol` |
| `Twistgrip/App` | App entry and `BikeModel`, the one view of the bike the screens read |
| `Twistgrip/Link` | `BikeLink` (CoreBluetooth central), `DemoBike`, `LocationKeeper` |
| `Twistgrip/Rides` | SwiftData models (rides, one sample a second, fill-ups) and the `Recorder` |
| `Shared`, `RideWidget` | The ride on the lock screen and in the Dynamic Island: what it carries, and the widget extension that draws it. `App/LockScreenRide` starts, updates and ends it |
| `Twistgrip/UI` | Night Circuit theme and screens: first run, Garage, cockpit, Logbook with ride replay, Fuel, Bike health, Settings |
| `scripts/testflight.sh` | Archives, signs and uploads a build to App Store Connect (see TestFlight below) |
| `Twistgrip/Resources` | Fonts (Archivo and Martian Mono, variable), the asset catalogue and `PrivacyInfo.xcprivacy` |

## Build and check

On a Mac with Xcode and XcodeGen (`brew install xcodegen`), from this folder:

```bash
(cd TwistgripKit && swift test)    # protocol tests, against shared/protocol-fixtures
xcodegen
xcodebuild -project Twistgrip.xcodeproj -scheme Twistgrip -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath build/dd CODE_SIGNING_ALLOWED=NO build
xcrun simctl install booted build/dd/Build/Products/Debug-iphonesimulator/Twistgrip.app
xcrun simctl launch booted com.arunprakashg.twistgrip -uiPreview
```

`swift test` checks the Swift decoder against fixtures written by the Kotlin core: the demo ride must match byte for byte, and a real ride capture must decode to the same values. If you change the Kotlin protocol, regenerate them (see `shared/protocol-fixtures/README.md`).

Launch arguments for looking at screens in the simulator. They work in Debug builds only; a Release build ignores them.

| Argument | What it does |
|---|---|
| `-uiPreview` | In-memory store with demo rides logged on earlier days, and the demo bike running |
| `-previewLink searching`, `connecting`, `failed`, `notfound` | Shows the pairing screen, or with `-tab settings` the bike's row, in that state. The simulator has no Bluetooth |
| `-tab logbook`, `-tab fuel`, `-tab settings` | Opens on that tab |
| `-openCockpit` | Opens the cockpit |
| `-openFirstRide` | Opens the newest ride (with `-tab logbook`) |
| `-openHealth` | Opens Bike health |
| `-openAlerts` | Opens Alerts; add `-openAlertSettings` for its settings |
| `-openInsights`, `-openRecords` | Opens Insights or Records (with `-tab logbook`) |
| `-scrollTo gearing`, `-scrollTo end` | Scrolls Insights or Records down, for screenshots |
| `-previewAsReal` | With `-uiPreview`, logs the earlier demo rides as the bike's own, so Records has something to show |
| `-exportRide` | With `-openFirstRide`, writes that ride's GPX and CSV to the app's Documents folder (`xcrun simctl get_app_container booted com.arunprakashg.twistgrip data`) |

Signing uses the Twistgrip Apple team set in `project.yml` (`DEVELOPMENT_TEAM`). A fork that builds for a device needs its own team and bundle ID there.

## TestFlight

On the Mac, with Xcode signed in to the team's Apple account (Xcode > Settings > Accounts), from this folder:

```bash
scripts/testflight.sh 2          # archive, sign and upload build 2
scripts/testflight.sh 2 --check  # stop at build/upload/Twistgrip.ipa without uploading
```

The build number must be higher than every build already uploaded for this version; App Store Connect shows the last one under TestFlight. The version (`MARKETING_VERSION`) comes from `project.yml`. The script archives unsigned and lets the export sign with Apple's cloud-managed distribution certificate, so the Mac needs no development key of its own. App Store Connect then processes the build for a few minutes before testers see it.

## How it differs from Android

- **Background.** iOS suspends a backgrounded app, and the cluster stops streaming about 9 s after the last keep-alive. Two things keep the link going: each keep-alive's write acknowledgement wakes the app to send the next one, and, if the rider turns it on, background location while a ride records. Neither has been checked on a real bike yet.
- **Cockpit colours** are Night or Sunlight, from the sun button or Settings. Android's Auto reads the light sensor, which iOS doesn't give apps, so the iPhone has no Auto. As on Android, every other screen is Night.
- **Alerts** run Android's rules with its thresholds. Service due and chain lube wait for service tracking on iOS, and there is no speed chime yet. Notifications are asked for the first time the bike streams; the demo bike's alerts are logged and never notify.
- **Insights and records** cover this month's revs, shifting, slowing, gearing and riding hours, and five records. The rider score, braking levels, economy bands, the smoothest-ride record and the new-record moment are not ported yet.
- **Ride on the lock screen** (iPhone only) shows time, distance and fuel, and has a switch in Settings. iOS lets an app start it only while the app is open, so a ride that begins in the background appears the next time Twistgrip is opened during it. Without readings its clock stops after a minute, and iOS greys the values after about two, even if it has closed the app.
- **Pairing** is an in-app scan for the cluster's service. iOS has no companion-device picker. A try that doesn't finish is dropped and made again, and after three the screen says what to do. The link's steps and error codes are kept on the phone (`LinkLog`), and Settings → Connection report shares them.
- **Ride storage** is one sample a second in SwiftData. The Android frame file, GPX and CSV export, insights, records, groups, alerts and Shortcuts are not here yet.
- **Not possible on iOS**: answering calls from the handlebar, navigation and now playing on the cluster for other apps.
