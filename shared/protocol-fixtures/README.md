# Protocol fixtures

Written by the Android app's Kotlin core (`apps/android/core/protocol`) and replayed by the iOS app's Swift port (`apps/ios/TwistgripKit`, `swift test`). They are the contract between the two: if the Swift decoder reads a frame differently, these tests fail.

| File | What it holds |
|---|---|
| `demo-ride-1min.txt` | The demo bike's first minute, frame by frame: offset in ms and the 20 plain bytes |
| `demo-ride-1min.decoded.txt` | The decoded telemetry after every 100th frame of that ride |
| `guided.decoded.txt` | The same for `research/captures/guided.out`, a ride captured from a real bike |
| `handlebar.txt` | The handlebar byte in 5A 10 on each model, raw and decoded |
| `gear.txt` | The gear byte in 5A 11 on each model, sent and decoded |
| `ronin.txt` | Invented Ronin frames and every field after each one |
| `scooter.txt` | Invented scooter frames on each scooter model, whether each one counts, and every field after it |
| `keep-alive.txt` | 5B 4A keep-alive frames for a few clock times and each call-state layout |
| `turns.txt` | 5A 4E frames for every turn a route file can hold, far off, near and at the end |

Every identifier in them is invented, like the demo bike's VIN and cluster address.

To regenerate after changing the Kotlin decoder, run `gen/regenerate.sh`. It copies `gen/FixtureDump.kt` into `core/protocol` for one build, writes these files and removes the copy again, so the app never ships it. Then run `swift test` in `apps/ios/TwistgripKit` and port the change until it passes.
