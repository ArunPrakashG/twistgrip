# Pitwall: tech stack

The stack recommended for building the Pitwall redesign into the Gradle project under `apps/android/`.

Versions were checked against Google Maven, Maven Central and Gradle on 19 Oct 2026. This doc is a high-level plan. The details get settled during implementation (see [Open questions](#open-questions)).

## In short

- **Platform.** Native Android in Kotlin. The UI is Jetpack Compose, with Pitwall's own design-system module on top of Compose Foundation (no Material components on the phone).
- **Data flow.** There is one Bluetooth link and one copy of the bike's state, which the decoder writes in place. Every surface (cockpit, ride recorder, Live Update, widgets, watch) reads that copy at its own rate.
- **Storage.** Room for indexes and summaries, plus an append-only file of raw frames for each ride.
- **Libraries.** Hilt for dependency injection, Navigation 3 for screens, Glance for widgets, Compose for Wear OS plus Tiles for the watch, and MapLibre with free OpenFreeMap tiles for the two map screens.
- **Not included.** No network layer, no analytics SDK, no web views.
- **Enforcement.** Baseline Profiles and benchmarks turn the five budgets on the Build board into tests.

## What drives the choices

1. **Budgets** (Build board):

   | Budget | Target |
   |---|---|
   | Cold start to cockpit | 400 ms |
   | Keep-alive to first number | 100 ms |
   | Allocations per bike frame | 0 |
   | Memory while riding | 80 MB |
   | Download size | 8 MB (12 MB with maps; see Maps choice) |

2. **Do nothing between rides** (protocol notes §7). No scanning, no wake locks, no polling. Android wakes Pitwall through Companion Device Manager (CDM) presence.
3. **The phone comes first.** Everything works with no account and no tracking. Signing in is optional and only adds backup, see [BACKEND-PLAN.md](BACKEND-PLAN.md).
4. **Motion runs in the draw phase.** Only transform, opacity and stroke length animate.
5. **Few dependencies.** Each one has to justify its cost in startup time, size or correctness.

## Platform and build

| | Choice | Why |
|---|---|---|
| Language | Kotlin 2.4.21 (K2) | Current stable |
| minSdk | 33 (as today) | CDM presence and the notification permission. Dropping to 31 costs a couple of API guards if Play reach matters |
| targetSdk | 36 | Play has required 36 for new apps and updates since 31 Aug 2026. Move to 37 after testing Android 17's behaviour changes |
| compileSdk | 37 | Latest stable platform |
| Build | Gradle 9.8.1, AGP 9.4.1 (built-in Kotlin), KSP 2.3.12 | The project is on AGP 8.7.3 / Kotlin 2.0.21 / BOM 2024.12.01; upgrade it in one step |
| Gradle setup | Version catalog plus a small `build-logic/` of convention plugins, configuration cache on | |
| iOS | Out of scope | `:core:protocol` is plain Kotlin, so it can become a Kotlin Multiplatform module later |

## Architecture

```
CompanionDeviceService ─ wakes ─▶ BikeService (foreground, connectedDevice, only while the bike is near)
                                        │
                                  BikeLink (GATT on its own HandlerThread)
                                        │  20-byte notifications, ~7/s
                                  FrameDecoder (reused buffer, 0 allocations)
                                        │
                                  Telemetry (the one copy)
   ┌───────────┬─────────────┬──────────┼────────────┬──────────────┬──────────┐
 Cockpit     Recorder       Alerts    Live Update    Widgets        Watch
 every frame every frame    rules     on change      ≤ 1 per 10 s   1 per s
 draw phase  frame file
```

**Key decisions**

- **One telemetry store, written in place.** Today every frame allocates a new XORed array, a list in `checksumOk`, a `BikeState.copy()` and a formatted trip-time string. Instead:
  - GATT callbacks run on a dedicated thread, via the `connectGatt(…, handler)` overload.
  - The decoder XORs into one reused buffer and writes changed fields into primitive Compose state (`mutableIntStateOf`, `mutableFloatStateOf`).
  - Gauges read that state inside draw lambdas, so a new frame redraws without recomposing. Text recomposes only when the value it shows changes.
- **The keep-alive runs only while something needs data.** That means a visible cockpit, a recording ride, a Live Update or a watch screen. When nothing needs data, Pitwall stops sending 5B 4A; the bike goes quiet but keeps the link.
- **Store raw frames and derive everything else.**
  - Each ride is one append-only, deflated file holding timestamped frames, GPS fixes and moments, at about 100–150 KB per 45-minute ride.
  - Room holds the ride index, summaries, fill-ups, alerts and moments.
  - Ride replay and the frame inspector read the same file.
  - When an open question gets answered (the engine-temperature offset, the fuel counter unit), old rides are re-derived.
- **One replay source behind every fake bike.** A single `FrameSource` interface with two implementations: live GATT, and replay from a file. The replay source drives:
  - "Explore with a demo bike"
  - functional tests (whole-app flows on Robolectric, later on a device)
  - benchmarks

  Ship a synthetic demo ride with an invented VIN and MAC. Never ship the raw `research/captures/`, because they contain the real VIN.
- **Pairing stays on CDM.**
  - Discovery needs no scan permission and no location.
  - On API 36 and later, use `ObservingDevicePresenceRequest` and `onDevicePresenceEvent`.
  - Keep `BikeLink.kt`'s reliability rules (deferred close, dial timeout, autoConnect fallback, resubscribe, silence detection), ported to coroutines on the GATT thread.

## Packages

### Core

| Package | Version | Use |
|---|---|---|
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.11.0 | Threads, Flow |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.11.0 | Navigation keys, typed settings, export |
| `androidx.core:core-ktx` | 1.19.1 | NotificationCompat (Live Updates), FileProvider |
| `androidx.core:core-splashscreen` | 1.2.0 | Splash held until the last known state is loaded |
| `androidx.activity:activity-compose` | 1.13.0 | Edge-to-edge, predictive back |
| `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-service` | 2.11.0 | Lifecycle-aware collection; sensors only while visible |

### UI

| Package | Version | Use |
|---|---|---|
| `androidx.compose:compose-bom` | 2026.09.00 (Compose 1.12.1) | `foundation`, `ui`, `animation`, tooling |
| `androidx.navigation3:navigation3-runtime`, `navigation3-ui` | 1.2.0 | You own the back stack. Supports predictive-back pop transitions and shared elements |
| `androidx.lifecycle:lifecycle-viewmodel-navigation3` | 2.11.0 | ViewModels scoped to navigation entries |

No extra libraries are needed for the following, because Compose 1.12 covers them:

| Compose API | Used for |
|---|---|
| `drawWithCache`, `graphicsLayer`, `Animatable` | Gauges, the digit roll, shift lights |
| `SharedTransitionLayout` (stable) | Cockpit ↔ focus, ride card ↔ replay |
| `Modifier.keepScreenOn()` | The cockpit setting |
| `Modifier.preferredFrameRate(…)` | High refresh rate only on moving gauges |
| `HapticFeedbackType.Confirm` and `.SegmentTick` | Holds, toggles, sliders |
| `rememberGraphicsLayer().toImageBitmap()` | Share card image |

Design-system assets:
- **Fonts.** Archivo is a variable font under the Open Font License. Bundle it in `res/font`, subset to the glyphs Pitwall uses, and keep the `wdth` and `wght` axes. Each role pins its own width and weight with `FontVariation.Settings`: labels use 87% width at weight 600, and numerals add `"tnum"`. Martian Mono stays in `res/font` only for the store screenshots and the website; the app no longer draws with it.
- **Icons.** An own set of `ImageVector` icons. Drop `material-icons-extended`.

### Bluetooth and system: framework only

| Need | API |
|---|---|
| The link | `BluetoothGatt` |
| Pairing and presence | `CompanionDeviceManager` and `CompanionDeviceService` |
| Quick Settings tile | `TileService` |
| Lean angle | `SensorManager`, `TYPE_GAME_ROTATION_VECTOR` (no magnetometer, so the bike's metal doesn't skew it) |
| Sunlight auto theme | `SensorManager`, `TYPE_LIGHT` |
| Calls on the cluster | Telephony / Telecom |
| Nav arrows, now playing | `NotificationListenerService` |
| Crash and ANR reasons in Diagnostics | `ApplicationExitInfo` |

**Why no BLE library.**
- Pitwall talks to one device with one notify and one write characteristic. There is no bonding, and the default MTU fits the 20-byte frame.
- The hard parts (teardown timing, dial timeout, silent-link detection) are specific to this bike and already solved in `BikeLink.kt`.
- Nordic's Kotlin BLE 2.0 is still in beta (2.0.0-beta07). Reconsider it when it's stable, because its mock device would help tests.

### Data

| Package | Version | Use |
|---|---|---|
| `androidx.room:room-runtime` + `room-compiler` (KSP) + Room Gradle plugin | 2.8.5 | Rides, fill-ups, alerts, moments, connection log |
| `androidx.datastore:datastore` | 1.2.1 | Typed settings (units, theme, accent, shift light, alerts, experimental features). Replaces SharedPreferences |
| `com.squareup.okio:okio` | 3.18.2 | Frame files, deflate, GPX/CSV export |
| `androidx.work:work-runtime` | 2.12.0 | After-ride processing (insights, gear ratios), service reminders, cleanup |
| `com.google.android.gms:play-services-location` | 21.4.0 | Route points during a ride and the parking fix |

Exports use the system file picker (`CreateDocument`). Auto Backup covers the database and settings; ride files are covered by export instead, because of the backup size limit.

### Surfaces beyond the app

| Surface | Package | Notes |
|---|---|---|
| Live Update (Android 16+) | `NotificationCompat` from core 1.19.1 | `setRequestPromotedOngoing`, `ProgressStyle`, `setShortCriticalText`. The ride time is a chronometer, so no per-second updates. Needs `POST_PROMOTED_NOTIFICATIONS`. Below API 36 it falls back to a normal ongoing notification |
| Home-screen widgets | `androidx.glance:glance-appwidget` 1.2.0 | `AndroidRemoteViews` with a `Chronometer` for ride time, `providePreview` for picker previews, at most one update per 10 s |
| Watch app (`:wear`) | `androidx.wear.compose:compose-material3` 1.7.1, `androidx.wear.tiles:tiles` 1.6.2, `androidx.wear.protolayout:protolayout-material3` 1.4.2, `androidx.wear:wear-ongoing` 1.1.0 | Live ride screen, parked tile |
| Phone ↔ watch | `com.google.android.gms:play-services-wearable` 20.0.1 | Data Layer: DataClient for parked state, MessageClient for 1 Hz ride updates |
| Maps (Find my bike, ride replay) | `org.maplibre.gl:android-sdk` 13.7.1, with [OpenFreeMap](https://openfreemap.org) vector tiles | Open-source renderer and free tiles: no API key, no account, no billing. Night Circuit is a style JSON in the app's assets; the route is coloured by speed with a `line-gradient` layer; walking directions are handed to the user's maps app with a `geo:` intent |

| Ride names (places) | A town list in the Android app's assets, which the iPhone app takes into its build too, from [GeoNames](https://www.geonames.org) (CC BY 4.0) | Names a ride by its start and end towns with no network: every place of 1,000 people or more in India and of 15,000 or more elsewhere, about 1 MB (0.5 MB compressed). Built by `apps/android/tools/build-places.py`. Not the platform Geocoder, which sends each point to Google |

**Maps choice: free only.**
- **Pick: MapLibre + OpenFreeMap.**
  - MapLibre Native is open source (BSD).
  - OpenFreeMap serves OpenStreetMap vector tiles free, with no key and no published limits.
  - Pitwall owns the whole style, so the map can match Night Circuit exactly, label font aside.
- **Cost: download size.** MapLibre's native library is about 4.5 MB compressed on arm64 (measured from 13.7.1). Ship only `arm64-v8a` and `armeabi-v7a`, and raise the download budget from 8 MB to 12 MB. If 8 MB must hold, move the two map screens into a Play on-demand feature module, but those don't work in sideloaded builds.
- **Risk: OpenFreeMap is donation-run, with no uptime guarantee.** Keep the tile URL in one place. Use MapLibre's offline regions to cache the home area. If the service ever goes away, the fallback is a single Protomaps `.pmtiles` file for India on any static host. That would cost a few dollars a month, so treat it as a fallback only.
- **Map data is OpenStreetMap.** It is good in Indian cities and thinner in small towns. That's fine here: the maps only show a route and a parked pin.
- **Still needs the network.** Map tiles are the only network traffic in the app.
- **Without a basemap.** The share card already draws the route on Canvas with no tiles. If the network is unavailable, ride replay can do the same.
- **Not chosen:**
  - Google Maps needs an API key on a billed Cloud project.
  - Mapbox needs a key and has paid tiers.
  - osmdroid uses raster tiles, and the public OSM tile servers forbid app-scale use.

### Dependency injection

| Package | Version |
|---|---|
| `com.google.dagger:hilt-android` + `hilt-compiler` (KSP) | 2.60.1 |
| `androidx.hilt:hilt-lifecycle-viewmodel-compose`, `hilt-work` | 1.4.0 |

Hilt was chosen for its Jetpack integration: services, workers, ViewModels, and entry points for Glance. Metro (1.4.5) is the fallback if KSP build times hurt.

### Performance

| Package | Version | Use |
|---|---|---|
| `androidx.profileinstaller:profileinstaller` | 1.4.1 | Ships the Baseline Profile |
| `androidx.baselineprofile` Gradle plugin | 1.5.0 | Baseline and startup profiles |
| `androidx.benchmark:benchmark-macro-junit4` | 1.5.0 | Startup, frame timing, memory |
| `androidx.benchmark:benchmark-junit4` | 1.5.0 | Decoder time and allocation count |
| `androidx.test.uiautomator:uiautomator` | 2.4.0 | Benchmark journeys |
| `androidx.metrics:metrics-performance` | 1.0.0 | JankStats from real rides, shown in Diagnostics |
| `androidx.tracing:tracing-perfetto` | 1.0.1 | Trace sections (keep-alive → first number) |
| `com.squareup.leakcanary:leakcanary-android` | 2.14 | Debug builds only |

Release builds use R8 with resource shrinking, and Compose compiler stability reports are checked.

| Budget | Test | Where it runs |
|---|---|---|
| 400 ms cold start | Macrobenchmark `StartupTimingMetric` with the demo bike, Baseline Profile installed | A reference mid-range phone |
| 100 ms keep-alive to first number | Trace section; also logged from real rides in Diagnostics | Field data |
| 0 allocations per frame | Not tested: a microbenchmark is a unit-level test, and this project has functional tests only. Checked by review | — |
| 80 MB while riding | Macrobenchmark `MemoryUsageMetric` during a replayed ride | Device |
| 12 MB download (8 MB without maps) | `bundletool get-size total` on the release bundle (arm64) | CI |
| 8.3 ms frames at 120 Hz | Macrobenchmark `FrameTimingMetric`, cockpit replay | Device |

### Tests and code quality

| Package | Version | Use |
|---|---|---|
| JUnit 4 | 4.13.2 | Runner for the functional tests |
| `org.robolectric:robolectric` | 4.17 | Runs whole-app functional tests on the JVM |
| `androidx.compose.ui:ui-test-junit4` | via BOM | Drives the app in functional tests: demo ride, cockpit, garage, hold-to-confirm |
| `com.slack.lint.compose:compose-lint-checks` | 1.6.1 | Compose lint rules, alongside Android Lint |
| `com.diffplug.spotless` with ktlint | 8.10.4 | Formatting |

## Deliberately not used

| Not using | Why |
|---|---|
| Material 3 components, `material-icons-extended` | The design system is custom; icons-extended is huge |
| Firebase, analytics or crash SDKs | No tracking. Play vitals, `ApplicationExitInfo` and the in-app log cover it |
| Retrofit, OkHttp, Ktor | No network features (MapLibre fetches its own tiles) |
| Lottie | Motion is code-driven in the draw phase |
| Chart libraries | The charts are bespoke; Canvas with cached `Path`s |
| Coil | No remote images |
| BLE libraries | See above |
| Accompanist, RxJava, Koin | Superseded by the Activity Result API, coroutines and compile-time DI |
| Downloadable fonts, WebView | Cold start, offline use, size |
| `sqlite-bundled` | Adds a native library per ABI; the framework SQLite is enough here |

## Paid services

There are none. Nothing in the stack needs a billing account or an API key.

| Item | Cost |
|---|---|
| MapLibre + OpenFreeMap | Free, no key |
| Play services (location, Wear Data Layer) | Free. Needs Google Play services on the phone, as nearly all Android phones in India have |
| Every library in this doc | Open source |
| Crash and ANR data | Free in the Play Console (Android vitals) |
| CI | GitHub Actions is free for public repos and has free minutes for private ones. Device benchmarks run locally on your phone |

Costs you only meet if you publish:
- **Google Play developer account:** a one-time $25 fee.
- **A privacy-policy URL:** Play requires one. A free GitHub Pages page works.

Things that would add a paid service, and so stay out:
- Google Maps or Mapbox
- A routing API for in-app walking steps
- A paid crash service
- Cloud sync

## Permissions the design implies

| Permission | Feature |
|---|---|
| `BLUETOOTH_CONNECT` | The link (onboarding: "Nearby devices") |
| `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS` | Ride notification, alerts, Live Update |
| `FOREGROUND_SERVICE_CONNECTED_DEVICE`, CDM presence permissions | Waking up when the bike is near |
| `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION` | Route while a ride records, one fix for the parking spot at key-off, and the last known location for the distance on Find my bike and its widget (read, not saved) |
| `ACCESS_BACKGROUND_LOCATION` | Routes for rides that start with the phone in a pocket (the current build has this; see open questions) |
| `READ_PHONE_STATE`, `ANSWER_PHONE_CALLS` | Calls on the cluster, requested in context. No call log or contacts, so the cluster says "Call" without a name |
| Notification access | Nav arrows, now playing |

The signal reading behind "Walked away, ignition on" and the key reminder comes from the live link (`readRemoteRssi`), so it needs no scan. It is compared in memory and never stored.

The action camera's waits (start after, stop after, cooldown) add no permission and hold no wake lock. They are checked each time the camera reports, with one timer and one alarm behind that for a sleeping phone. While a stop is still to come, `BikeService` stays for it, 15 minutes at most, and the camera's own signal is read the same way as the bike's, to stop it early when the rider walks off with the phone.

## Modules

```
apps/android/
  build-logic/          convention plugins (later, once there are enough modules to share config)
  gradle/libs.versions.toml
  core/protocol/        plain Kotlin: frames, XOR, checksum, decoder, keep-alive, FrameSource, replay, demo ride
  core/ble/             GATT link, CDM pairing and presence, BikeService
  core/data/            Room, DataStore, ride files, export
  core/designsystem/    Night Circuit tokens, fonts, icons, components, motion
  core/testing/         fixtures and test helpers
  app/                  features as packages, navigation, Live Update, widgets, QS tile
  wear/                 Wear OS app
  benchmark/            Macrobenchmark and Baseline Profile generator
```

Split the features into their own modules later, only if build times call for it.

## Testing

- No unit tests. Every test is a functional test that drives the real app.
- On the JVM, Robolectric and the Compose UI test launch `MainActivity` with the demo bike and check what the rider would see: the garage, then the cockpit's speed, gear and rev gauge, then the hold to leave.
- On a device, UI Automator runs the same journeys, and they double as the Macrobenchmark journeys.

## Build order

1. **Foundation.**
   - Upgrade the toolchain.
   - Extract `:core:protocol`.
   - Build the zero-allocation decoder and telemetry store, and the replay source.
   - Build the design-system module.
2. **Cockpit and Garage.**
   - Navigation, the four cockpit variants and the garage.
   - Baseline Profile and the startup benchmark in CI.
3. **Rides.** Recorder writing frame files plus Room, the logbook, ride replay, the share card, export.
4. **Health, fuel, alerts, insights, launch timer, Find my bike.**
5. **Surfaces.** Live Update, widgets, QS tile, Wear OS.

Phases 1–6 are built. On the API 34 emulator, cold start is 426 ms without the Baseline Profile and 341 ms with it. Demo-ride frames take 3.5 ms (P50) and 8.4 ms (P99) of CPU, with a 14 MB peak heap.

Phase 5 is not all covered by flows. The Live Update, its buttons and the deep links run as flows on the JVM and the emulator. The widgets and the QS tile were checked by hand on the emulator, because Glance can't be driven from a test. The watch flow runs on Robolectric only, since there is no Wear emulator or paired watch yet. On API 34 the widget picker shows the app icon, because generated previews need API 35.

6. **Cluster link and Play readiness.** Calls, experimental features, diagnostics; Play policy declarations.

Phase 6 is built but not yet tried on the bike. All outbound frames go through one queue that the link drains between keep-alives, one write in flight. The frames are calls, nav and music; the call state and missed-call count ride on the keep-alive. These things remain unverified:
- the nav checksum;
- the arrow codes, taken from TVS's app (Diagnostics has a "Next arrow" button that names each one and holds it for 5 seconds, to check against the cluster);
- whether the cluster clears a turn when told guidance is over (5A 4E with byte 11 at 0), or only once the repeats stop;
- the handlebar buttons: answer, reject and voice in `5A 10` byte 11, and the music buttons in `5A 6B`. Both follow TVS's code and neither has shown up in a capture;
- whether the voice button may open the assistant while Pitwall is in the background (the companion-device association should allow it);
- whether the cluster shows the 5B 4C custom message at all.

The Cluster screen (Settings → Cluster) follows the canvas board. It has a drawn preview of the cluster, the rider name (5B 52, sent five times 400 ms apart at each switch-on, as TVS does), and the backlight level read from the bike. The call switches and the voice button are under Settings → Calls and music. Parts of the board aren't built, because the protocol can't do them:
- the 12/24 h clock toggle: the keep-alive carries 12-hour time only;
- the backlight buttons: the level is in 5A F1, which Pitwall never sends, so the screen shows the level read from the bike;
- the birthday greeting: TVS's code and our notes disagree on its frame id.

Diagnostics is now the frame inspector:
- the last 400 frames in both directions, from the bike or the demo;
- frames per second;
- a byte grid with the plain and as-sent views;
- decoded fields (`FrameFields`), with changes from the previous frame of the same id marked;
- the connection log as a timeline;
- the open protocol questions;
- export through the share sheet.

The flows cover these with no bike linked, where frames are logged and not sent:
- the Diagnostics test buttons;
- an answered call, and the missed-call switch;
- the rider name and a custom message waiting for switch-on;
- the Experimental page, from nothing allowed to a turn on the cluster;
- the inspector decoding the demo stream;
- Maps guidance. The declarations, data safety answers and privacy policy are in [PLAY-POLICY.md](PLAY-POLICY.md). Settings shows a prominent disclosure before it asks for background location.

**Experimental** (Settings → Experimental) is where everything built from TVS's code and not yet confirmed on a bike is switched on: turn-by-turn directions, now playing and a custom message on 5B 4C. Each has its own switch, off by default. The page shows what is being sent to the cluster right now, or why nothing is, and asks for notification access. Something that works on a bike moves out of it. Versions up to 0.20 had a Labs master switch over the same three; an update leaves off whatever that switch held back.

Crash check (`alerts/CrashCheck.kt`) is on the same page because its limits are untried: a knock over 4 g (or just under what the phone's sensor can read, if that is lower), from 15 km/h or more, with the bike at a standstill within 5 seconds and staying there for 5. It reads the accelerometer only while a ride records, asks the rider and logs the answer (`CrashChecks`). It messages nobody.

**First run and Settings** follow the canvas boards.

The first run has five steps: Welcome, Permissions, Pairing, First contact and Personalize.
- `Settings.onboarded` gates it. Installs that were already paired, or had already been asked for permissions, skip it.
- It replaces the permission chain and location dialog that MainActivity used to show at launch. Each permission now has its own button and reason.
- Pairing uses the companion-device picker. The step shows the first frame time, the frame rate and the end of the cluster's MAC.
- Personalize also opens from the Settings profile row. Pairing also opens from the "Pair your bike" row.

Settings now uses the Pitwall components:
- a profile row;
- Bike: pair, cluster, alerts, auto-connect, diagnostics, and Forget bike with an inline confirm;
- Riding: a shift-light slider (sets where the cockpit lights flash), the speed alert (a chime and a cockpit flash at the rider's speed, with the cluster's own limit noted), recording, GPS, and background location with the Play disclosure inline;
- Display: Night, Sunlight or Auto (the light sensor, only while the cockpit is open), the accent, km/l or L/100 km, and keep the screen on;
- Your data: ride history size, export of every ride as one GPX and CSV zip, and delete-all with five seconds to undo.

Parts of the boards aren't built, because the app can't do them yet:
- mph units;
- a separate "name on the cluster" switch (an empty rider name sends nothing);
- lean calibration;
- the km/h-in-6th line under the shift slider (the gear ratio is unverified).

The board's "lean" feature line reads "Route, speed and revs" instead.

The flows on the JVM and the emulator cover:
- the demo path;
- the full first run with a simulated link (demo MAC);
- skipping pairing;
- First contact → Diagnostics and back;
- the shift slider, the display choices, the profile, the pair row, Forget bike, export and delete with undo.

## Open questions

These get settled during implementation.

- **Background location.** For Play, `ACCESS_BACKGROUND_LOCATION` needs a declaration and a prominent disclosure. The disclosure is built (phase 6); the declaration is drafted in PLAY-POLICY.md. The alternative is to record routes only for rides started from the app, a widget or the notification.
- **Calls on the cluster.** Play refused the call-log declaration on 2026-11-05, so `READ_CALL_LOG` and `READ_CONTACTS` are gone and the cluster shows "Call" instead of the caller, or the name in the phone's call notification if the rider turns that on. See PLAY-POLICY.md.
- **Keep-alive interval.** Is 4–5 s enough instead of 2 s? (§7)
- **OEM battery killers.** CDM presence is the right mechanism, but test it on Xiaomi, Oppo/Realme and Vivo.
- **Maps.** Do we need turn-by-turn walking steps in the app? Every routing API with a free tier needs a key, so the plan hands off to the maps app.
- **Turn-by-turn from Google Maps.** Google Maps sends no public broadcast for navigation events. While it navigates, though, it posts an ongoing notification:
  - The title is the distance, like "250 m".
  - The text is the instruction or street.
  - The large icon is the manoeuvre arrow.

  A `NotificationListenerService` (notification access, switched on under Experimental, off by default) can read that notification and forward it to the cluster or watch. This is the same approach TVS Connect takes; its manifest declares a NotificationListenerService.
  - **Fragile:** it isn't an API. The text changes with the app's language and with Maps updates.
  - **The arrow is an image.** `ArrowReader` compares it with its own simple drawings of each sign, so size and line weight don't matter. If it is close to none of them, or nearly as close to the opposite side, the cluster gets the unknown arrow. Diagnostics logs the shape of an arrow it couldn't read, never the street.
  - **Words are the fallback, in English only.** When they point the opposite way to the picture, neither is trusted.
  - **The cluster has to keep hearing it.** `Guidance` repeats the current turn every 400 ms, as TVS's app does, and ends it when Maps takes the notification down or reroutes.
  - **Free, and no key needed.** Google's official Navigation SDK is a paid product, so it stays out.
- **Download size.** Measured 2026-10-20 with phase 5, R8 and resource shrinking on: `bundleRelease`, then `bundletool get-size total` with an arm64-v8a device spec (xxhdpi, en-IN, API 34), gives a 7.2 MB download (7,159,964 bytes). An armeabi-v7a phone gets about 6.6 MB. That fits the 12 MB budget, and also the original 8 MB one, so the map screens don't need an on-demand module. On the phone it is about 18 MB, since MapLibre's native library is stored uncompressed (13 MB arm64 split plus a 4.8 MB base). The sideload APK, with both ARM ABIs, went from 73 MB to 28 MB. Measure again after adding fonts or large dependencies. The Wear APK is separate and doesn't count.
- **Service due.** `SERVICE_DUE` is a flag, not a distance, so Health shows due or not due. The distance has to come from the service interval and the odometer.
