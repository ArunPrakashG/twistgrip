# iOS spike: can an iPhone keep the bike talking?

The phone app only works on iOS if it can keep the RTR 310 streaming while the phone is locked in a pocket. Everything else (UI, ride logging, backup) is ordinary work. This spike answers that one question before any real iOS work starts.

Scope: phone only. No widgets, no watch, no UI beyond a debug screen.

> **Update 2026-12-08:** there will be no iPhone in the team. The checks below still stand, but testers run them through TestFlight builds, and the bike-side ones run from the Mac. See `IOS-RELEASE-PLAN.md`.

## The problem in one paragraph

The bike is silent until it gets a `5B 4A` and stops streaming about 9 s after the last one (`RTR310-BLE-PROTOCOL.md`, section 3). The link survives an ignition off, and the cluster reboots silently on the next ignition on. On Android, `BikeLink.kt` sends `5B 4A` every 2 s from a foreground service, including through the silence, so the cluster hears a keep-alive as soon as it wakes. iOS has no foreground service. A backgrounded app runs only when iOS wakes it: for a Bluetooth event (a notification, a connect or a disconnect) or because location updates are running. So:

- **While the bike streams**, each `5A 10` notification (about every 0.3 s) wakes the app, and it can write `5B 4A` from that callback. This should work.
- **After an ignition off with the link still up**, nothing arrives, iOS suspends the app, and on ignition on the cluster waits for a `5B 4A` that never comes. Nothing wakes the app, so the link is up but dead. This is the deadlock to test.
- **After a long stop**, the link dropped about 2 min after ignition off in the one Android test. A pending `connect()` then fires when the bike advertises again, which wakes the app, and it can send `5B 4A`. This should work, but only if the drop really happens.

## How other apps get around this

Research on 2026-12-05 (Apple docs, Apple Developer Forums, the TVS Connect App Store listing):

- iOS has no way for an app to ask to be woken at a set time. A `Timer` stops when the app is suspended.
- Every Core Bluetooth event (notification, write response, connect, disconnect) wakes an app with `bluetooth-central` and gives it a short window, about 10 s, before it is suspended again. Apps that stay alive do it by making sure some Bluetooth event keeps arriving. Apple DTS and forum answers suggest acknowledged writes for exactly this when the peripheral is quiet.
- **TVS Connect on iOS uses "Always" location.** Its App Store listing warns that it may use location while not open. That is how the stock app keeps the link going, and its parked-location and navigation features justify it to App Review.
- App Review rejects location used only to keep an app awake (guideline 2.5.4). Location is fine during a ride, because Twistgrip logs the route, but it's hard to justify while parked.

## Escape hatches to compare

0. **Write-ack ping-pong (try this first).** `5B 4A` goes out as a write with response, and the bike's ATT response is a Bluetooth event that wakes the app. In `didWriteValueFor`, schedule the next `5B 4A` 2 s later (inside the wake window), wrapped in `beginBackgroundTask` for margin. The chain keeps itself going with no stream and no location, as long as the bike's BLE module answers writes. It should, because the module stays powered with the ignition off. While parked, slow it to 5 s: the only job is to be there when the cluster boots. If a response never comes, the write error or the disconnect is itself an event, so the app can fall back to a pending `connect()`. This is the hatch most likely to fix the deadlock without location. Nothing documents that it holds for hours, so the spike has to prove it.
1. **Bluetooth only.** Keep-alive only from the notification callback and `didConnect`. This is the baseline that shows the deadlock.
2. **Bluetooth plus background location.** Standard location updates with `allowsBackgroundLocationUpdates = true` and `pausesLocationUpdatesAutomatically = false` keep the app running, so a plain 2 s timer works like Android. This is what TVS Connect does. Use it during a ride only. Also measure `kCLLocationAccuracyThreeKilometers`, which keeps the app alive at a much lower battery cost, but expect App Review pushback if it runs while parked.
3. **Force the drop.** On ignition off (`5A 10[11] = 0x80`, or silence), cancel the connection on purpose and leave a pending `connect()` (with `CBConnectPeripheralOptionEnableAutoReconnect` on iOS 17+). Only useful if the bike's advert changes or stops while the ignition is off; otherwise the pending connect fires right away and loops. P1 and P3 answer this. Risk: per `BikeLink.kt`, a badly closed link makes the bike stop advertising.

## What you need

- A Mac with Xcode and a real iPhone. The simulator has no Bluetooth.
- **No paid account.** Free provisioning with a personal Apple ID installs on your own phone for 7 days, which is enough for the spike. Background modes for Bluetooth and location work with a personal team. AccessorySetupKit is left out of the spike.
- The bike, a safe place to idle, and at least one real ride of 30 min or more.
- nRF Connect or LightBlue on the iPhone for check P1.

## The spike app

One SwiftUI target, about 300 lines. Nothing from it ships.

- `Info.plist`: `UIBackgroundModes` = `bluetooth-central`, `location`; `NSBluetoothAlwaysUsageDescription`; `NSLocationWhenInUseUsageDescription` and `NSLocationAlwaysAndWhenInUseUsageDescription`.
- `CBCentralManager` created with `CBCentralManagerOptionRestoreIdentifierKey` and handling `willRestoreState`, so iOS can relaunch the app for Bluetooth events.
- Connect by stored peripheral UUID (`retrievePeripherals(withIdentifiers:)`), discover service `5456534D-…-5251`, subscribe to `0x5354`, write `5B 4A` with response to `0x5352`.
- Port only the frame code needed: XOR `0xEA` over bytes 2..18, the checksum, and `Frame.writePhoneStatus` from `core/protocol/.../Frame.kt`. Decode just speed, RPM and the ignition-off bit from `5A 10`.
- Keep-alive sent from the notification callback (throttled to one every 2 s), `didConnect` after subscribing, and, for hatch 0, `didWriteValueFor` 2 s after the previous ack.
- Debug-screen switches: escape hatch 0 / 1 / 2 / 3, location accuracy (best or 3 km), keep-alive interval 2 s or 5 s.
- **Log everything** to a file in Documents, with a timestamp and the app state (`UIApplication.applicationState`) on each line: connect, disconnect with error, restore, every keep-alive sent and its ack, the first frame after any gap, gaps over 3 s, ignition-off bit, location on or off, app launch reason. Export with a share button. Also log with `os_log` so a tethered phone shows it live in Console.app.

## Before the iPhone: bike-side checks from the Mac

P3, P4, T11 and the deadlock premise are about the bike, not iOS, so any central can answer them. Run them first: if P4 fails, hatch 0 is out and the iOS app has to use location the way TVS Connect does, which is worth knowing before buying or borrowing a phone. From the MacBook Air next to the bike, in Terminal.app:

```bash
cd research/tools
uv run --with bleak python rtr310.py --bench             # p + Enter pauses keep-alives, r resumes, q quits
uv run --with bleak python rtr310.py --bench --every 5   # T11
uv run --with bleak python rtr310.py --adverts           # P3, with nothing connected to the bike
```

| # | Steps with `--bench` | Answers |
|---|---|---|
| B-P4 | Stream running. Ignition off. Watch for 5 min | Do `ka ACKED (stream quiet)` lines keep coming? When does `DISCONNECTED` happen, if at all? |
| B-D | Stream running. `p` to pause. Ignition off, wait 60 s, ignition on, wait 30 s. Then `r` | Does the stream stay silent until `r`? If it comes back without a keep-alive, the deadlock doesn't exist and hatch 1 is enough |
| B-T11 | `--every 5`, engine idling, 10 min | Any `stream SILENT` lines? |
| B-P3 | `--adverts`, ignition on, then off for 5 min, then on | Does the advert stop or change with the ignition? |

The Swift link code can also run on the Mac ("My Mac (Designed for iPad)" in Xcode) to check the port against the bike. That checks the plumbing only: macOS does not suspend the app, so it says nothing about background behaviour.

## Checks

Run each check with hatch 1 once to confirm the deadlock, then with hatch 0. Repeat anything hatch 0 fails with 2, then 3. Phone locked and in a pocket unless the check says otherwise.

| # | Check | Pass |
|---|---|---|
| P1 | Read the bike's advert in nRF Connect: does it carry the service UUID or only the name? | **Answered 2026-12-08 from `research/captures/scan.out`:** the advert carries the name and the service UUID, so iOS background scans can filter on it |
| P2 | First connect: does iOS show a pairing prompt? | Recorded. Android bonds, macOS did not |
| P3 | Ignition off for 5 min: does the bike keep advertising, and does the advert change from ignition on? | Recorded. Decides whether hatch 3 can work |
| P4 | Ignition off, link up, app in foreground: does a `5B 4A` write still get its response? | Yes. Hatch 0 depends on it |
| T1 | Foreground, engine idling, 10 min | No gap over 1 s. Baseline |
| T2 | Locked, engine idling, 20 min | No gap over 3 s. Keep-alives keep coming while the app is in the background |
| T3 | Locked, real ride of 30 min or more, with Google Maps and music running | Same as T2. No reconnects |
| T4 | Short stop: ignition off 60 s, then on. Don't touch the phone | Stream back within 10 s of ignition on |
| T5 | Long stop: ignition off 5 min, then on | Stream back within 15 s. Log shows whether the link dropped and when |
| T6 | Overnight: park in the evening, ignition on the next morning, phone untouched | Stream back within 15 s |
| T7 | Phone rebooted and unlocked once, app not opened, then ignition on | Recorded. Expected to fail. Note what the rider has to do |
| T8 | App swiped away in the app switcher, then ignition on | Expected to fail. Confirm it fails cleanly and recovers on the next launch |
| T9 | Bluetooth off and back on in Control Center during a ride | Stream back within 15 s |
| T10 | Memory pressure during a ride: open the camera and a heavy game for 2 min | Stream survives, or the restore relaunch brings it back within 15 s |
| T11 | Keep-alive at 5 s instead of 2 s, repeat T2 | Recorded. Answers the open question in the protocol doc |
| B1 | Battery: 1 h locked ride with hatch 0, then hatch 2 | Recorded, as % per hour |
| B2 | Battery: 8 h parked overnight with hatch 0 at 5 s | Recorded. Under 2 % is fine |

## Decision

- **Go** if T2, T3, T4, T5 and T6 pass with hatch 0. The real app then needs location only for ride logging.
- **Go, TVS-style** if hatch 0 fails but hatch 2 passes. The real app keeps location running during rides and for a set time after ignition off, the way TVS Connect does, and the App Store notes have to justify it.
- **Go with caveats** if only T4 fails with every hatch. Short stops would then need the rider to open the app, which is weak but may be acceptable. Decide after seeing the logs.
- **No-go** if T2 or T3 fails with every hatch. A ride that drops while the phone is in a pocket makes the app pointless on iOS.

T7 and T8 failing is expected and is not a blocker. They decide what the app tells the rider.

## Output

- Log exports from every run, kept under `research/ios-spike/` (logs only: check them for the VIN before committing, as with `research/captures/`).
- A short results table added to the bottom of this file, with the decision and which escape hatch the real app uses.
- Section 3 of `RTR310-BLE-PROTOCOL.md` updated with what iOS showed: whether the advert has the service UUID, the pairing behaviour, the link-drop timing after ignition off, and the 5 s keep-alive result.

## Effort

About 1 day to build the spike app and 2 to 3 days of riding and parking to run the checks, mostly waiting on T5, T6 and B1.
