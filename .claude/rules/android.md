---
paths:
  - "apps/android/**"
---

# Android app

- **Tests are flows.** Add them to `app/src/sharedTest/java/com/arunprakashg/pitwall/flows/`. Start from an existing flow: rules for permissions, then `FreshApp()` (a clean install, optionally seeded), then `createAndroidComposeRule<MainActivity>()`. Drive the UI by `testTag` and visible text, the way a rider would. The demo bike feeds the real decoder, so no mocks are needed.
- Robolectric runs at sdk 35 (`app/src/test/resources/robolectric.properties`). For an Android 12 path, annotate the test `@Config(sdk = [31])` and guard it with `assumeTrue(Build.VERSION.SDK_INT < 33)`.
- Group-ride flows need the local server (see `services/api/README.md`) and skip without it.
- **API levels.** minSdk 31. For any API from 33 or later, branch on `Build.VERSION.SDK_INT` and keep a working Android 12 path. `./gradlew :app:lintDebug` must report no NewApi errors.
- **Bluetooth.** On Android 12, GATT writes and notifications use the deprecated calls (`characteristic.value = …`, the two-argument `onCharacteristicChanged`). Keep both paths when touching `ble/BikeLink.kt`.
- **Pairing** goes through the companion device picker (`ble/Pairing.kt`), never an in-app scan list. Presence (`BikePresenceService`) wakes the app when the bike is near.
- **Live data** arrives about 10 times a second. Don't let it recompose whole screens: read fast-changing values inside draw lambdas or `graphicsLayer`, as `RevGauge` does.
- **Battery.** No wake locks, no polling loops, no always-on services beyond the ride's foreground service.
- **Strings** are written inline in Compose for now. Follow the writing rules in `docs/DESIGN-SYSTEM.md`.
- **Versions.** The phone's `versionCode` and `versionName` are in `app/build.gradle.kts`. When the watch app ships with a release, its version code is 1000 plus the phone's (`wear/build.gradle.kts`), because both share one Play package.
- Don't rename `com.arunprakashg.pitwall` packages or `Pitwall*` types.
