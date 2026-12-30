# Bike models

Twistgrip talks to the cluster over one GATT service, the same on every TVS petrol bike whose app
config we've read (TVS Connect 8.14.2). A **model profile** (`ModelProfile`, `Models`)
carries only what differs between bikes. Tracking issue: #15.

## What is shared

- Service `5456534D-5647-5341-5342-454E544F5251`, notify `0x5354`, write `0x5352`.
- 20-byte frames: `[0]` start (`5A` bike, `5B` cluster), `[1]` id, `[2..17]` payload, `[18]` checksum, `[19]` `FF`.
- Bytes `2..18` are XORed with a per-model key.
- The keep-alive is the `5B 4A` phone-status frame, every 2 s.

## What differs

| Profile | App codes | Key | Tank | Support | Cluster extras |
|---|---|---|---|---|---|
| RTR 310 | U400, U712 | `0xEA` | 11 L | Tested on a real bike | On |
| RR 310 | U399, U490, U713 | `0xEA` | 11 L | Not tested yet | Held back |
| RTR 160 and RTR 180 | U449, U469 | `0xEB` | 12 L | Not tested yet | Held back |
| Newer Apache models | U796, U797, U857, U858 | `0xEA` | 12 L | Not tested yet | Held back |
| Apache N597 | N597 | `0xEA` | 12 L | Not tested yet | Held back |
| Ronin | U368 | `0xEB` | 14 L | Not tested yet | Held back |
| Jupiter | U566, U279, U745 | none | bars | Not tested yet | Held back |
| Zest | U714 | none | bars | Not tested yet | Held back |
| Newer Ntorq 125 | N251, U458, U377 | none | bars | Not tested yet | Held back |

The fuel gauge reads in percent of the tank. The 12 L of the Newer Apache models and Apache N597 is what TVS's other Apaches are sold
with, as those two profiles' exact models aren't known.

Marketing names for the codes are inferred from the app, not confirmed. The model is chosen by the
rider (first run step 2, or Settings → Bike model); it can't be read from the bike's advertised name.

- **Untested** (badge: "Untested") means Twistgrip follows TVS's own app for that bike: the key, the keep-alive
  and the per-model decoder branches below. Live data should work; nobody has ridden one with Twistgrip.
  The picker says so, and the Garage offers "Teach Pitwall your bike", until every check is answered, so a rider
  can confirm each control.
- **Needs a capture** (badge: "Locked") is kept for a model whose frames can't be derived from TVS's code. The
  model is listed but can't be picked until someone records a ride. No model is locked today.
- **Cluster extras held back** means `Cluster.send` refuses everything except the keep-alive: rider
  name, clock, calls and voice, music, navigation arrows and the custom message. It isn't a setting.

## The keep-alive on each model

`5B 4A` is 20 bytes on every model: the fields, zero padding, then `FF`. It carries no checksum, and the
link XORs bytes 2..18 with the model's key. Worked out from TVS
Connect 8.14.2. While the phone is idle all of them send the same bytes; only the call state moves.

| Models | Call state | Notes |
|---|---|---|
| RTR 310, RR 310 | byte 15 | Verified on the RTR 310 |
| RTR 160 and RTR 180, Ronin | not sent (byte 15 is 0) | Key `0xEB` |
| Jupiter, Zest, newer Ntorq 125 | not sent | Byte 4 carries the outside temperature, unknown here. The Zest has its own overspeed limit |
| Newer Apache and N597 | byte 18 (byte 15 is 0) | Missed calls from the phone's call log |

Both orderings share `[2]` signal and battery digits, `[3]` overspeed limit, `[6]` 12-hour clock hour,
`[7]` minutes, `[8]` seconds, `[9]` PM flag, `[10]` missed calls, `[11]` network type, `[12..14]` day,
month and two-digit year, `[16]` voice-assist state. The app's model check reads oddly
(an inverted condition on N597 and the RTR 310 codes), so the grouping above follows the structure
of the three builders, not a literal reading of that check.

## Safety rule

Keep the client read-only plus the `5B 4A` keep-alive. Never send `5B 73`, `9A F1` or `5A F1`. Don't
test on a bike that can't be recovered.

## Teach Pitwall your bike

Settings → Teach Pitwall your bike (and the Garage, for models that aren't verified, until it is done) walks the rider
through 13 checks while the app only listens (`Learn` in `LearnPlan.kt`):

- **Controls (9)**: front brake, rear brake, side stand, kill switch, left and right indicator,
  hazard, ride mode and the voice button. Each watches one byte for a press and the release
  (ride mode has no release; it steps through values).
- **Compare with the cluster (3)**: odometer, fuel level, engine temperature. Pitwall shows what it
  decoded; the rider says whether the cluster agrees.
- **Might not signal (1)**: clutch, high beam, pass, horn. On the RTR 310 none of them sends a frame.

A control that is already active when its step opens has to be let go once first. No frame in
eight seconds offers "Nothing happens on my bike". Answers are kept per model
(`Settings.learn(modelId)`). The result page lists what was seen, what didn't signal and what
differs, and can export a text report: frames and answers only, no name, VIN or location.

The decoders don't change yet. A "different" answer is recorded and reported; acting on it (a band
instead of a number for engine temperature, say) is the next step, as is moving the cluster extras
out of "held back" for a model once someone has verified them on a real bike.

## Frame fields used by the checks (RTR 310)

| Control | Frame | Byte | Value |
|---|---|---|---|
| Brake, front or rear (one shared bit) | `5A 11` | 3 | `0x02` |
| Side stand down | `5A 11` | 3 | `0x40` |
| Kill switch off | `5A 11` | 3 | `0x80` |
| Right, left, hazard | `5A 11` | 12 | `0x01`, `0x02`, `0x03` |
| Ride mode | `5A 11` | 17 low nibble | steps |
| Voice button | `5A 10` | 11 | `& 0x05 == 0x05` |

## Field offsets in the official app (all Apache models)

Worked out from TVS Connect 8.14.2. The app
parses every Apache with the **same** field layout. Offsets below are 0-based on the decoded frame,
after the XOR step. Multi-byte fields are big-endian.

| Frame | Field (byte) |
|---|---|
| `5A 10` | speed `2`, odometer `3..5` (÷10), fuel level `6`, average speed `7`, mileage `8`, top speed `9`, throttle `10`, switch and voice bits `11`, 0–60 time `12`, average mileage `13`, trip F `14..15`, RPM `16..17` |
| `5A 11` | diagnostics 2 `2`, state 1 (brake, stand, kill) `3`, service reminder `4`, gear `5`, battery voltage `6`, cluster software `7`, MIL blink code `8`, vehicle model `9`, diagnostics 1 `10`, indicators `12`, tell-tales and engine temperature `13`, screen `14`, state 3 `15`, ABS MIL blink code `16`, ride mode (low nibble) and backlight `17` |
| `5A 12` | lean angle `2`, range `3..4`, wheel offset `5`, acceleration `6`, torque `7`, trip distance `8..9`, trip time h `10`, min `11`, trip mileage `12`, trip fuel `13..14`, overspeed threshold `15`, overspeed setting `16` |
| `5A 16` | lap time min `2`, s `3`, ms `4`, lap number `5`, best lap min `6`, s `7`, ms `8`, best lap number `9`, lap trigger `10` |
| `5A 18` | engine load `2`, total injection time `3..4`, manifold pressure `5`, barometric pressure `6`, intake air temperature `7`, engine temperature `8`, injection time `9..10`, battery voltage `11`, run time `12..13`, distance `14..15`, injection volume `16..17` |
| `5A 29` | Wi-Fi password, 16 opaque bytes |
| `5A 6B` | music button `2`, sent unscrambled except on N597 |

### Where the app branches by model

The app checks the numeric **vehicle id**, not the model code. U400 and U712 share id 33, and
U399, U490 and U713 share id 23, so the RTR 310 and RR 310 profiles take identical paths in every
branch below. That is the main reason RR 310 is listed as untested rather than locked.

| Branch | RTR 310 / RR 310 (ids 33, 23) | RTR 160/180 (31, 32) | Newer Apache (35, 36, 42, 50, 51) |
|---|---|---|---|
| XOR key | `0xEA` | `0xEB` | `0xEA` |
| TPMS pressure | `round(raw / 10)` | `round(raw × 0.145038)` | `round(raw × 0.145038)` |
| Voice button, `5A 10` byte 11 | `& 0x05 == 0x05` | `& 0x04 == 0x04` | `& 0x04 == 0x04` |
| Ride mode, `5A 11` byte 17 low nibble | premium map: 0–4 as is, 10 → 4, else 0 | standard map: 0–3 as is, 9–12 → 3, else 0 | standard map |
| Engine temperature from `5A 18` byte 8 | yes, `max(raw − 25, 0)` | no | no |
| Gear count | 6 | 6 | 6 for N597, 5 for the rest |

Notes:

- The `5A 18` path is used only for ids 33 and 23, but the RTR 310 has not been seen sending
  `5A 18`. Pitwall reads engine temperature from `5A 11` byte 13 instead.
- The 0.145038 factor converts kPa to psi, so the other bikes probably report TPMS in kPa, and
  ids 33 and 23 report it in tenths of a psi.
- The app also carries a second, older set of frame layouts, but only a mock sample uses them;
  the live path parses every Apache with the layout above.
- The decoders now follow three of these branches per profile (`ModelProfile`): TPMS pressure (`tpmsKpa`),
  the ride-mode map (`premiumRideModes`) and the gear count (`gears`). They are checked with synthetic frames
  only; the locked profiles still need a capture before the layouts above are trusted on those bikes.
  The voice-button mask and the `5A 18` engine temperature are not wired in.

## Ronin

The Ronin sends the Apache envelope with key `0xEB` and the same checksum. Nobody has ridden one with
Twistgrip. What it keeps elsewhere:

| Value | Where | Notes |
|---|---|---|
| Throttle | `5A 10` byte 10 | half percents |
| Indicators | `5A 11` byte 13 | `0x02` left, `0x04` right, both for hazard |
| Gear | `5A 11` byte 5 | low half; the high half is a shift hint. Five gears |
| Warning light | `5A 11` byte 10 | `0x20` |
| Ride mode | `5A 11` byte 17 | low half, 0 to 3; anything else keeps the last one |
| Battery | `5A 18` byte 11 | ÷10 V |
| Engine temperature | `5A 18` byte 8 | °C + 40 |

Left as unknown until someone tries one: the kill switch (`5A 11` byte 6, but not which way round), the sensor
faults (`5A 11` byte 2, in a different bit order) and the overspeed setting. No tyre pressure frame is known.

To check on a real bike: whether it needs pairing in the phone's Bluetooth settings first, and whether it sends
`5A 12` (range and trip) at all.

## Scooters

The Jupiter, the Zest and the newer Ntorq 125 use the same service and envelope, but nothing is XORed and byte 18
isn't checked as a checksum. Nobody has ridden one with Twistgrip. The app listens and sends the keep-alive, nothing else.
Shared frame checks: `shared/protocol-fixtures/scooter.txt`.

| Field | Frame | Reading |
|---|---|---|
| Speed, odometer | `5A 10` bytes 2 and 3 to 5 | as on the Apaches |
| Fuel | `5A 10` byte 6 | low half, bars out of six. There is no percentage and no range |
| Ride mode | `5A 10` byte 8 | low half, 1 is Power |
| Throttle | `5A 10` byte 10 | half percents |
| 0 to 60 time | `5A 10` byte 13 | |
| Engine speed | `5A 10` bytes 17 and 18 | |
| Battery | `5A 18` byte 11, or `5A 11` byte 6 on the Ntorq | ÷10 V, taken only between 8 and 17 V |
| Cluster software | `5A 11` byte 7 | |

Bars are too coarse to work fuel out from, so a scooter gets no range, no fuel used per ride and no efficiency score, and
its mileage comes only from fill-ups. There is no gear. Left unknown until someone records one: the brakes, the side
stand, the turn signals, the handlebar buttons, service and engine temperature. The first Ntorqs and Jupiters use another
Bluetooth service and aren't covered.
