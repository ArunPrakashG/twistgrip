# iOS release plan

Status: draft, 2026-12-08. Phone app only: no widgets, no watch.

Changed 2026-12-15 (#88): **the iOS app is native Swift and SwiftUI**, in `apps/ios`, not Kotlin Multiplatform with Compose Multiplatform. The protocol is ported to Swift (`apps/ios/TwistgripKit`) and kept in step with the Kotlin core by shared fixtures (`shared/protocol-fixtures`) that both test suites read, which covers the main risk the KMP route was chosen for. The approach and UI sections below are kept for the record; the milestones, testers and background strategy still apply. #9 and #10 are superseded by #88.

Changed 2026-12-13 (#133): the Android app dropped Google sign-in and server backup for a device account used only by groups. iOS follows: no Google Sign-In SDK and no Sign in with Apple, since the app offers no third-party login. Read the sign-in items below with that in mind.

**Constraint that shapes everything: there will be no iPhone in the team.** Builds, the simulator and the Mac (an M5 MacBook Air) cover everything except one thing: how iOS treats the app in a locked phone next to the bike. Only testers' iPhones can show that. This plan supersedes the "needs a real iPhone" assumption in `IOS-SPIKE-PLAN.md`: the spike's checks still apply, but testers run them through TestFlight.

## Approach

1. **Share code with Android through Kotlin Multiplatform**, so the protocol, ride logic, fuel maths, insights and sync that are already proven on Android run on iOS without being rewritten blind.
2. **Compose Multiplatform for the UI** (recommended, see "UI decision" below).
3. **A thin native layer per platform**: Bluetooth, background, location, sign-in, notifications and sharing. On iOS this starts from the spike's `BikeLink.swift`.
4. **Ship the safe background strategy first.** Background location during rides, which is how TVS Connect works. The write-ack chain (spike hatch 0) comes later, switched on from the server once testers' logs show it holds.
5. **Testers instead of a phone.** TestFlight builds for 2 or 3 RTR 310 riders with iPhones, an opt-in link log that uploads to our server, and the background strategy switchable from the server so a change doesn't need a new build.

## What iOS gets and doesn't get

Same as Android: live dashboard, ride logging with GPX and CSV, fuel and cost, records, insights, alerts, Find my bike, backup and sign-in, groups and live group rides.

Different on iOS:
- **Ride notification** becomes a Live Activity on the Lock Screen and in the Dynamic Island.
- **Pairing** uses AccessorySetupKit on iOS 18+, or an in-app scan before that.
- **Automations** become App Intents for Shortcuts. There are no outgoing events for other apps.

Not on iOS, so the listing must not promise them:
- Answering or rejecting calls from the handlebar. The cluster can still show "Call" and the missed-call count.
- Google Maps directions on the cluster.
- Now playing on the cluster, except Apple Music.
- Tasker, MacroDroid and Samsung Routines events.

## UI decision

`app/` holds about 21,000 of the roughly 24,000 lines of Kotlin, and almost all of it is Compose UI and screen logic.

| | Compose Multiplatform (recommended) | Shared logic, SwiftUI screens |
|---|---|---|
| New UI code | Little: the existing screens move to shared code | Every screen rewritten in Swift |
| Android churn | High: screens move out of `app/`, Android APIs go behind interfaces | Low: only logic moves |
| Looks native on iOS | Close, not exact. Night Circuit is a custom design anyway | Yes |
| Blind-testing risk | Low: UI runs in the simulator either way | Same |

Recommendation: Compose Multiplatform. The Night Circuit design is already custom and not Material-native, so "not quite native" costs little, and rewriting 21k lines of UI in Swift costs a lot. The UI is not the untestable part: the simulator covers it.

## Library check

From `libs.versions.toml`. **Unverified** means not checked against current releases; check each one at the start of M1.

| Android today | Shared / iOS | Status |
|---|---|---|
| Kotlin 2.4, coroutines, Okio | Multiplatform as is | Known KMP |
| Room 2.8 (`core/data`, schema v5) | Room KMP with the bundled SQLite driver | Room supports iOS since 2.7. Migration path for the existing v5 schema unverified |
| Compose BOM, Material 3, icons | Compose Multiplatform | Version mapping to the Android BOM unverified |
| Compose Google Fonts | Bundle the font files as resources | Downloadable fonts are Android only |
| Navigation3 1.2 | Navigation3 in Compose Multiplatform | **Unverified.** Fallback: JetBrains navigation-compose |
| MapLibre Android 13.7 | MapLibre Compose multiplatform | **Unverified** for feature parity with the current map screens |
| OkHttp | Ktor client (OkHttp engine on Android, Darwin on iOS) | Known KMP |
| WorkManager | Android stays; iOS uses `BGTaskScheduler` | Platform code |
| Credentials + googleid | Android stays; iOS uses the Google Sign-In SDK plus Sign in with Apple | Platform code |
| Glance widgets, Wear, watch face | Android only | Out of scope |

## Milestones

Ranges are rough: they assume part-time work and slow feedback through testers.

### M0: Gates (no code), #99

- Decide on the Apple Developer account ($99 a year). TestFlight and the App Store both need it.
- Find 2 or 3 RTR 310 riders with iPhones on iOS 17+ who will install TestFlight builds and ride with them.
- Run the bike-side checks from the Mac (`rtr310.py --bench` and `--adverts`, spike plan "Before the iPhone"). If the bike doesn't ack writes with the ignition off, hatch 0 is out for good and location stays the only strategy.

**Stop here if no testers can be found.** Without them, nobody can check the background behaviour, and shipping it unchecked would hurt the TVS pitch more than having no iOS app.

### M1: Move shared code into Kotlin Multiplatform, #100 (about 2 to 4 weeks)

Without breaking the live Android app. One module at a time, and after each step the Android app is built, installed on a real phone, run against the bike, and released before the next step starts.

1. `core/protocol`: plain Kotlin with no Android imports. Becomes `commonMain` as it is. Its replay tests keep running on the JVM.
2. `core/designsystem`: Compose Multiplatform. Fonts move to bundled resources.
3. `core/data`: the risky one. Room KMP, the bundled SQLite driver and the existing v5 schema and migrations. `Rides.kt` is the only file with an Android import (`Context`), for building the database. Done when an Android phone upgrading from the current Play version keeps every ride.
4. Logic out of `app/`: rides, fuel, trips, maintenance, analytics, insights, sync and the API client (OkHttp to Ktor). Android APIs (`Context`, services, notifications, location) go behind small interfaces.
5. Screens out of `app/` into a shared UI module. `app/` keeps the Android shell: services, receivers, widgets, Wear bridge.

### M2: iOS shell, #101 (about 2 to 3 weeks)

- An iOS app target hosting the shared Compose UI, generated with XcodeGen like the spike.
- The Bluetooth link from the spike's `BikeLink.swift`, behind the same interface the Android link uses. State restoration, auto-reconnect, AccessorySetupKit pairing.
- Background strategy: location during rides (`CLBackgroundActivitySession`, always on while connected and moving), switchable from the server to the write-ack chain.
- Ride recording, Live Activity, GPX and CSV export through the share sheet, Find my bike.
- Demo mode from `DemoRide` and the replay source, for App Review and for development without the bike.
- Check on the Mac: the app runs as "Designed for iPad" against the real bike in the foreground, which checks the link code. It can't check background behaviour.

### M3: Backend and policy work, #102 (in parallel with M2, about 1 to 2 weeks)

- **Sign in with Apple** on the server (`auth.rs` only knows Google today) and in the app. Required by guideline 4.8 because the app offers Google sign-in. The `identities` table already allows one user with both providers.
- Google sign-in on iOS: an iOS OAuth client in the same Google Cloud project (`twistgrip-app`), so a Google account lands on the same user.
- **Opt-in link log upload**: connection events, keep-alive acks, gaps and app-state changes only. Never raw frames or the VIN, never coordinates (backend rule 6). Kept 30 days. The privacy page changes in the same release.
- **Server switch** for the background strategy, per user, so testers can try hatch 0 without a new build.
- Account deletion in the app: already in the API, needs the iOS screen.

### M4: TestFlight, #103 (about 2 to 4 weeks of riding, mostly waiting)

- Internal testing is limited to App Store Connect team members, so the riders use external testing. That needs Beta App Review, with demo-mode instructions in the review notes.
- Testers run the spike's checks (T2 to T10) on the location strategy first, then on the write-ack chain. Their uploaded logs replace the iPhone the team doesn't have.
- A tester records a short video of the app connected to the bike. App Review may ask for it, and the listing needs screenshots from a real phone.
- Exit: no dropped stream on locked-phone rides for two weeks across all testers, and no lost rides.

### M5: App Store submission, #104 (about 1 to 2 weeks, review time included)

- `PrivacyInfo.xcprivacy` privacy manifest (UserDefaults and file timestamps are required-reason APIs), plus the manifests of any SDKs.
- App Privacy labels matching the Play data-safety form: name, email, location, and the opt-in diagnostic log.
- Export compliance: HTTPS only, so the standard exemption.
- Location justification for review (guideline 2.5.4): the route is recorded during rides and the parked spot is saved. The usage strings say so.
- Listing with no TVS or Apache trademarks in the name, icon or screenshots (guideline 5.2), and the same non-commercial, educational wording as the Play listing.
- Review notes: demo mode steps, the tester's video, and an explanation that the app talks to the rider's own motorcycle over Bluetooth.
- Don't submit Android and iOS changes that touch policy at the same time as another review (backend plan rule).

## Risks

| Risk | Effect | Answer |
|---|---|---|
| Testers drop out | Background behaviour can't be checked | Find 3, need 2. Without them, stop at M0 |
| The write-ack chain doesn't hold | Location runs during rides and for a while after ignition off | Already the default. Battery cost goes in the listing |
| A short stop hangs the stream (the deadlock) | The rider has to open the app after a fuel stop | Location keeps running a few minutes after ignition off. Testers measure how long is needed |
| Room migration fails on Android | Riders lose history on the live app | M1 step 3 tested against a real upgrade from the Play build before release |
| App Review rejects for trademarks or third-party hardware | Release blocked | Neutral listing and clear review notes. Accept that a rejection may need a change of framing |
| A Compose Multiplatform library is missing on iOS | A screen needs platform code | Library check at the start of M1. Map is the likeliest gap |

## Related

- `IOS-SPIKE-PLAN.md` and #95: the background checks. They now run through testers in M4, and the bike-side ones from the Mac in M0.
- #97: the spike app. Its `BikeLink.swift` and `Frame.swift` carry into M2. Its debug screen becomes a hidden diagnostics page.
- #98: `rtr310.py --bench` and `--adverts`, needed for M0.
- `BACKEND-PLAN.md`: this replaces milestone 6 there.
