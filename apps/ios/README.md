# Twistgrip for iPhone

A native SwiftUI app, iOS 17 and later. It reads the same cluster over Bluetooth LE as the Android app and follows the same rules (see `AGENTS.md`). It is on the [App Store](https://apps.apple.com/app/twistgrip/id6847713673), with beta builds on TestFlight. One rider has connected it to a bike (#168); nobody has checked a whole ride on a real bike from an iPhone yet.

## Layout

| Path | What it is |
|---|---|
| `project.yml` | XcodeGen spec. `xcodegen` writes `Twistgrip.xcodeproj`, `Twistgrip/Info.plist` and `Twistgrip/Twistgrip.entitlements`, all git-ignored |
| `TwistgripKit/` | Swift package `TwistgripProtocol`: frame decoder, frame builder, model profiles, demo ride and route, capture reader. No UIKit. A port of `apps/android/core/protocol`. `TwistgripGroups` beside it holds the live group ride's frames, signals and the ride upload format, which `services/api` reads too |
| `Twistgrip/App` | App entry and `BikeModel`, the one view of the bike the screens read |
| `Twistgrip/Link` | `BikeLink` (CoreBluetooth central), `DemoBike`, `LocationKeeper` |
| `Twistgrip/Rides` | SwiftData models (rides, one sample a second, fill-ups) and the `Recorder` |
| `Twistgrip/Documents` | The rider's copies of their papers (insurance, PUC and so on) and the reminders before they run out. The rules are `BikeDocument` in the package |
| `Twistgrip/Bike3D` | The bike in 3D, drawn with Metal: the model (`BikeShape`, the same file as Android's), its look (`BikeLook`), decals and the rider's picture, and the stage it turns on. Nothing is drawn while nothing moves. The shaders are text compiled on the phone, so a build needs no Metal toolchain |
| `Twistgrip/Groups` | Group account (Keychain), the server's API, the live group ride and the upload of rides taken with a group |
| `Shared`, `RideWidget` | The ride on the lock screen and in the Dynamic Island: what it carries, and the widget extension that draws it. `App/LockScreenRide` starts, updates and ends it |
| `Twistgrip/UI` | Night Circuit theme and screens: first run, Garage, cockpit, Logbook with ride replay, Fuel, Bike health, Groups, Settings |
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
| `-previewLink waiting`, `connected`, `searching`, `connecting`, `failed`, `notfound` | Shows the pairing screen, or with `-tab settings` the bike's row, in that state. The simulator has no Bluetooth |
| `-tab logbook`, `-tab fuel`, `-tab settings` | Opens on that tab |
| `-openCockpit` | Opens the cockpit |
| `-openFirstRide` | Opens the newest ride (with `-tab logbook`) |
| `-openHealth` | Opens Bike health |
| `-previewTyres 33,21` | With `-uiPreview`, leaves the demo bike off and shows these as the last tyre pressures read, front then rear, in psi |
| `-previewUpkeep 320` | With `-openHealth`, a chain and service record to look at, with that many km since the last lube. From 500 the lube is due |
| `-previewCosts`, `-previewCosts early`, `-previewCosts long` | With `-uiPreview`, invented fill-ups and expenses, enough for a figure, too few yet, or enough for several pages of the history report. Add `-tab fuel -openCosts` for Running costs, or `-openExpense insurance` (any type) for its sheet |
| `-previewFillUp` | With `-uiPreview -tab fuel`, a fill-up the app has just noticed in the gauge. Add `-openFillUp` for its sheet (the newest fill-up's), or use `-openNewFillUp` for an empty one |
| `-previewFuels` | With `-uiPreview -tab fuel -openFuelPrices`, a fuel of the rider's own and a few tanks of another, enough to compare |
| `-previewPump` | With `-uiPreview -tab fuel`, a bike on its stand in place of the demo bike, filled up with the key off. The app notices it after some 50 seconds |
| `-previewBikes` | With `-uiPreview`, three bikes to switch between. Add `-previewSwitched` for the strip that says the app moved to one, `-openBikes` for the list, `-openAddBike` for the page that adds one |
| `-previewDocuments` | With `-uiPreview -previewBikes`, made-up documents under the bike, in Settings and on Bike health. Add `-openDocument` to open one, or `-previewDocumentReminder 5` for its notification after 5 seconds |
| `-openAddDocument` | With `-uiPreview -previewBikes -tab settings`, opens the page that adds a document |
| `-previewFuel 9` | The bike in 3D on the Garage with that much fuel in its tank |
| `-openLook paint` | Opens Your bike's look on that page: `looks`, `paint`, `stripes` or `decals`. With `decals`, add `-previewPicture sticker` (or `whole`, `tail`) for a drawing in place of one picked from Photos, and `-previewCut` to cut out its background |
| `-no3d` | The Garage's drawing, as on an iPhone that can't show the bike in 3D |
| `-previewScooter 4` | With `-uiPreview`, a scooter riding along with that many bars of fuel, in place of the demo bike |
| `-previewUpdate 9.0` | Shows the Garage and Settings as if the App Store had that version |
| `-openLaunch` | Opens the launch timer |
| `-previewLaunch armed` | With `-uiPreview -openLaunch`, the timer armed on the demo bike, which pulls away after some 8 seconds. `best` shows a new best, `slower` a run behind the best and `braked` a cancelled one. Nothing is kept |
| `-openFindBike` | Opens Find my bike. With `-uiPreview` it shows where the newest demo ride ended |
| `-openAlerts` | Opens Alerts; add `-openAlertSettings` for its settings, `-openLowFuel` for a scooter's low fuel page, and `-openCrashCheck` for the crash check |
| `-previewCrash asked` | With `-uiPreview`, a hard knock on the newest ride that waits for an answer; `fine` is a false alarm and `off` a fall with a note. Add `-openCrash` to open it |
| `-previewKnock 20` | With `-uiPreview -crash_check YES`, a ride in place of the demo bike's, with a hard knock and a stop after 20 seconds. With `-previewDark` the link drops right after it, and with `-previewRideOn` the bike rides away again |
| `-openDay` | Opens the day of the newest ride (with `-tab logbook`) |
| `-openInsights`, `-openRecords` | Opens Insights or Records (with `-tab logbook`) |
| `-openPicture month`, `-openPicture year` | With `-openInsights`, opens the picture to share. Add `-pictureStyle paper` for another look and `-pictureAll` for everything on it |
| `-pictureDay 2027-01-02` | Makes pictures as if it were that day, such as for the year's row in January |
| `-openNewRecord` | Shows the new-record screen for the latest ride, if it set one (with `-uiPreview -previewAsReal`) |
| `-insightPage economy` | With `-openInsights`, opens the page behind a tile: `economy`, `braking`, `shifting`, `engine`, `climb`, `roads`, `standing` or `hours` |
| `-openScore` | With `-openInsights`, opens the parts of the rider score |
| `-scrollTo technique`, `-scrollTo end`, `-scrollTo replay` | Scrolls Insights or Records down, or a ride to its replay, for screenshots |
| `-previewMonths` | With `-uiPreview`, half a year of invented riding, so Insights has every figure and chart to show |
| `-previewStops` | With `-uiPreview`, a newest ride of a few legs, with a fuel stop, a break and a stretch the phone didn't hear |
| `-previewTrip`, `-previewTrip bare` | With `-uiPreview`, a made-up weekend away, or one without a name, costs, fill-ups or a route on its last ride. Add `-tab logbook -openTrip` to open it, with `-scrollTo costs`, or `-openTripEdit` to change it. `-openNewTrip` opens the page that makes one |
| `-previewRoutes`, `-previewRoutes out` | With `-uiPreview`, seven weeks of made-up rides on three regular routes, one of them named, or with the way home left out. Add `-tab logbook -openRoute` to open the most ridden, with `-scrollTo uses` or `-scrollTo name`, `-openFirstRide -openRideRoute` to open it from a ride, or `-tab settings -openRoutesLeftOut` |
| `-previewAsReal` | With `-uiPreview`, logs the earlier demo rides as the bike's own, so Records and the pictures have something to show |
| `-apiBase http://127.0.0.1:18080/api/v1` | Uses that group server. Without it, groups talk to the live one, so never test groups without it |
| `-demoInGroup` | With the demo bike, shares its invented position in a group ride and uploads the ride |
| `-openRidePicture` | With `-openFirstRide`, opens the picture of that ride. Add `-pictureStyle heat` for another look, `-pictureEnds` to show its start and finish, or `-previewShortRide` to cut it down to its first kilometre |
| `-openReport` | With `-uiPreview -previewBikes -tab settings`, opens the history report's choices. Use `-openReportReady` for the finished pages, which also writes the PDF to the app's Documents folder, and add `-reportAll` for the amounts and the name. `-previewAsReal -previewCosts` give it something to say |
| `-exportRide` | With `-openFirstRide`, writes that ride's GPX and CSV to the app's Documents folder (`xcrun simctl get_app_container booted com.arunprakashg.twistgrip data`) |

To try groups, run the server from `services/api` (see its README) on the Mac or forward its port there, then launch with `-uiPreview -demoInGroup -apiBase …`. An invite opens with `xcrun simctl openurl booted twistgrip://join/<code>`.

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
- **Text size** follows the one set in iPhone Settings, up to about twice the usual. `TGType` in `Theme.swift` scales it, so use the `TGFont` styles and never a font of a set size. Figures from 40 pt up, the cockpit, the tab bar and the lock screen card keep their size, because they fill a set space.
- **Several bikes.** `Bikes` holds them and which one is active; each ride, fill-up and alert carries its bike's key. With none connected, `BikeLink` asks iOS for every paired bike at once and talks to the first that answers. Checked in the simulator only, which has no Bluetooth.
- **Alerts** run Android's rules with its thresholds. The speed alert and spoken alerts (`SpeedAlert`, `SpokenLines`, `Voice`) follow them too. Both need the `audio` background mode, because iOS plays nothing for an app that isn't in front without it; the sound is on only while an alert lasts. `CXCallObserver` says whether a call is going on, so nothing is said over one. Neither has been tried with a real headset or bike yet. The break reminder (`BreakReminder`) is off by default, is not logged and never counts the demo bike. The rain check (`RainCheck`) is off until the rider agrees to what it sends; its last answer sits in the caches, out of the backup. The crash check (`CrashCheck`, `CrashChecks`) is off by default too. It asks if the rider came off and logs the answer with the ride, and tells nobody. The motion sensor runs only while a ride records from the bike, and its readings are never kept. The question has a window of its own, so it shows over any page. It has never been tried on a real iPhone or in a crash, and the simulator has no motion sensor. Notifications are asked for the first time the bike streams; the demo bike's alerts are logged and never notify.
- **Service and chain** (`Upkeep`, `UpkeepStore`) are logged on Bike health and count on the last odometer read, so they show with the bike off too. Not here yet: engine hours since a service, and a battery log, so Insights has no battery ring.
- **Running costs** (`RunningCost`) use Android's sums and words, and are on the Fuel page. Expenses are kept in SwiftData under their bike. The button at the top of Running costs shares every fill-up and expense as a spreadsheet; Android has that in Settings.
- **History report** (`BikeHistory`, `ReportPDF`) makes Android's PDF from the same figures. It is in Settings, under the documents, because the iPhone has no Your bike page.
- **Fuel prices and fill-ups** (`FuelStore`, `FuelJump`, `FuelPrice`) follow Android's rules: a price for each fuel, and a fill-up logged when the gauge holds a higher level than it last held in the same position. The iPhone sees that only while it is connected to the bike, before and after. A scooter's bars are too coarse for it. The litres are typed in, where Android asks for the amount paid.
- **Find my bike** shows the last GPS fix of the bike's latest ride, and a circle when the bike went on without GPS after it (`ParkedSpot`). Android also shows the distance, the walk time and spots tagged from the handlebar. The iPhone's privacy page says location is never read outside a ride, so there is no distance here; Apple Maps shows the way.
- **Documents** are in Settings and on Bike health, with Android's rules and words. The copies are encrypted while the phone is locked and left out of its backups. iOS shows the reminders itself, scheduled ahead, so they come with the app closed. A copy comes from Photos or Files; taking a photo in the app would need the camera permission, so it isn't here yet.
- **Insights and records** score riding and work out stops and economy speed with the same sums as Android and the server. What it works out per ride and per past month is kept in files on the phone, out of its backup, and made again if they are gone. The 90-day efficiency score is worked out for each bike and is the same as Android's for the same rides.
- **Launch timer** (`LaunchTimer`, `LaunchStore`) times by Android's rules, with one more: a second without a speed reading ends the run. Best times are kept for each bike. The screen stays on while it is armed. Android has it among the Garage's tiles, the iPhone in the list below them and on Records.
- **Planned routes** (`Gpx`, `RouteFollower`, `PlannedRide`) follow a GPX file by Android's rules, and are in the Logbook. A road ridden both ways is told apart by the way the bike is heading. A bike that is standing hasn't lost GPS, because iOS sends no position until it moves. A switch on the route's page, off by default, repeats the next turn to the bike's display (`TurnStep`, `BikeLink.showTurn`), for the RTR 310 only. That has never been seen on a bike. Android has the switch under Experimental, a page the iPhone doesn't have. The files are copied into the app's storage, out of the backup.
- **Ride names** (`Places`, `RidePlaces`) use Android's town list and words, and nothing is looked up online. The list is read from `apps/android/app/src/main/assets/places`, so the build needs that folder beside `apps/ios`. A name is worked out once and kept in a file, out of the backup. Rides on the demo bike keep the time of day as their name.
- **Regular routes** (`RegularRoute`, `RouteBook`) are found by Android's rules: three rides or more between the same two places, with starts and ends within 300 m. Where each ride started and ended is kept with its name, out of the backup. The names a rider gives and the routes left out are in the backup. A scooter's route shows no fuel.
- **Ride on the lock screen** (iPhone only) shows time, distance and fuel, and has a switch in Settings. iOS lets an app start it only while the app is open, so a ride that begins in the background appears the next time Twistgrip is opened during it. Without readings its clock stops after a minute, and iOS greys the values after about two, even if it has closed the app.
- **Groups** work with Android riders in the same group and follow the same rules. Riders join with a link, a QR code or a short code read out (24 hours). iOS suspends the app when it isn't in front and location in the background is off, and then the others see "No signal". The group account's key is in the Keychain, so it comes back if the app is deleted and installed again. Delete it in Settings > Groups.
- **A newer version.** Apple has no in-app update, so once a day at most the app reads its own public App Store page, and the Garage offers a link. Only a copy from the App Store does this, and only such a copy asks iOS for its rating window, by the limits in `RatingRules`.
- **Pairing** is an in-app scan for the cluster's service. iOS has no companion-device picker. A try that doesn't finish is dropped and made again, and after three the screen says what to do. The link's steps and error codes are kept on the phone (`LinkLog`), and Settings → Connection report shares them.
- **Ride storage** is one sample a second in SwiftData. The Android frame file and Shortcuts are not here yet.
- **Not possible on iOS**: answering calls from the handlebar, navigation and now playing on the cluster for other apps.
