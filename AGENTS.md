# Working on Twistgrip

Guidance for anyone changing this repository, person or coding agent. `CLAUDE.md` imports this file, and the path-scoped rules in `.claude/rules/` add detail for each area.

## What this is

Twistgrip is a free Android app, with a Wear OS app and watch face, for TVS bikes with a Bluetooth cluster. A native iPhone app is being built beside it in `apps/ios`. It reads the cluster over Bluetooth LE and shows a live cockpit, logs rides, tracks fuel and raises alerts. The TVS Apache RTR 310 is the bike it was built and tested on.

**Naming.** The product is Twistgrip. The codename is Pitwall: packages are `com.arunprakashg.pitwall`, the theme is `PitwallTheme`. Don't rename code from Pitwall to Twistgrip; use Twistgrip in anything a rider sees.

## Layout

| Path | What it is |
|---|---|
| `apps/android/app` | The phone app: Kotlin, Jetpack Compose, minSdk 31 (Android 12). Feature packages under `com/arunprakashg/pitwall/` (`ble`, `rides`, `ui`, `alerts`, `groups` and more) |
| `apps/android/core/protocol` | Plain Kotlin: frame decoder, frame builder, replay source, demo ride. No Android imports |
| `apps/android/core/designsystem` | Night Circuit theme, tokens, fonts and shared components |
| `apps/android/core/data` | Shared data code |
| `apps/android/wear`, `apps/android/watchface` | Wear OS app and watch face (minSdk 33) |
| `apps/android/benchmark` | Baseline profile and macrobenchmarks |
| `apps/ios` | The iPhone app: Swift, SwiftUI, iOS 17. `TwistgripKit` is the Swift port of `core/protocol`. See `apps/ios/README.md` |
| `shared/protocol-fixtures` | Frames and decoded values written by the Kotlin core, which the Swift tests replay so both apps read the bike the same way |
| `services/api` | Optional group-ride server: one Rust binary on Postgres |
| `apps/site` | The website: plain HTML and CSS, no build step, no JavaScript |
| `docs/` | Protocol, stack, design system and plans |
| `research/` | Capture logs and the Python tools used to work out the protocol |
| `releases/<version>/` | Release notes and checksums. The bundles themselves are git-ignored |
| `store/` | Play listing text and graphics |
| `design/mockups/` | Design boards for features, one folder per topic |

Read these before changing their area:
- `docs/RTR310-BLE-PROTOCOL.md` for anything that touches the bike.
- `docs/DESIGN-SYSTEM.md` for anything a rider sees.
- `docs/TECH-STACK.md` for architecture and what was left out on purpose.
- `services/api/README.md` for the server.

## Build and check

Android, from `apps/android` (JDK 17+, Android SDK with platform 37, `local.properties` with `sdk.dir`):

```bash
./gradlew :app:assembleDebug                                  # debug APK
./gradlew :app:lintDebug                                      # must stay clean
./gradlew :app:testDebugUnitTest                              # every flow test, on Robolectric
./gradlew :app:testDebugUnitTest --tests '*FirstRunFlowTest*' # one flow
```

Server, from `services/api`, against a throwaway Postgres:

```bash
docker run -d --name tg-pg --tmpfs /var/lib/postgresql/data -e POSTGRES_PASSWORD=test -p 127.0.0.1:55433:5432 --memory 768m postgres:16-alpine
TEST_DATABASE_URL=postgres://postgres:test@127.0.0.1:55433/postgres cargo test
```

Site preview, from the repo root: `python3 -m http.server 8767 --directory apps/site`.

iOS, from `apps/ios` on a Mac with Xcode and XcodeGen (the full list is in `apps/ios/README.md`):

```bash
(cd TwistgripKit && swift test)   # the protocol, checked against shared/protocol-fixtures
xcodegen && xcodebuild -project Twistgrip.xcodeproj -scheme Twistgrip -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

A change to `apps/android/core/protocol` that changes how a frame decodes needs the fixtures regenerated and the Swift port changed to match.

## How changes are made

- **One issue, one branch, one pull request.** Branch from `main`. Name branches by area: `app/…`, `ios/…`, `api/…`, `docs/…`, `site/…`.
- **Pull request titles** start with the area: `App: …` (Android), `iOS: …`, `API: …`, `Site: …`, `Docs: …`. The description has four sections:
  - **Issue**: what was wrong or missing, in a rider's terms.
  - **Change**: what is different now.
  - **Impact area**: what a rider or a client of the API could notice.
  - **Test area**: what was run and seen to work, and what wasn't tested.
- **Prove it by running it.** Tests here are functional flows: the whole app launched as a rider would, fed by the demo bike, with no mocks. They live in `app/src/sharedTest` and run on Robolectric and on a device. Add or extend a flow for new behaviour. Don't add unit-test suites for their own sake.
- **UI isn't done until it has been looked at** on a phone-sized screen in Night and Sunlight, with nothing cut off or overlapping.
- Keep a pull request to one concern. Don't reformat files you aren't otherwise changing.

## Hard rules

These protect riders and the project. A change that breaks one won't be merged.

1. **The bike.** Twistgrip writes only the `5B 4A` status frame and display frames (rider name, caller, music, navigation, short text). Other frames the official app can send change stored settings on the bike. Don't add writes of new frame types.
2. **Privacy.** No account needed, no ads, no usage analytics, no tracking. Rides stay on the phone; only a group ride shares its route, with that group. No wake locks. Location is read only while a ride records. Background location is an opt-in, off by default and behind a disclosure, so rides that start with the app closed still get a route. Every permission and data use must match `docs/PLAY-POLICY.md` and the privacy page in `apps/site/privacy/`. Don't add a dependency that phones home.
3. **No secrets or personal data in the repo.** Captures and fixtures use made-up values for the VIN, MAC address and Bluetooth name. Tests use placeholder places, never a real rider's home or routes. Signing keys come from a git-ignored `keystore.properties`.
4. **Android 12 and later.** minSdk is 31. Wrap any API newer than that in a `Build.VERSION.SDK_INT` check with the Android 12 path beside it, and keep lint's NewApi check clean. On iOS the floor is iOS 17; guard newer APIs with `if #available`.
5. **Old app versions keep working.** Riders don't all update. A server change must not break the request or response shape that released app versions use.
6. **Honest UI.** If the bike doesn't send a value, show that it's missing rather than estimating it as if it were real. Stale data must look stale.
7. **Not TVS.** Twistgrip is independent. Use TVS names only to say which bikes it works with, and never use their logos or app assets.
