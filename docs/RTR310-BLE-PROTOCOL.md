# TVS Apache RTR 310 BLE protocol

Worked out from how the official TVS Connect app (8.14.2) talks to the bike, for interoperability, and checked live against one RTR 310 on 2026-10-18. No TVS code is included here. The app calls the RTR 310 "U400" (cloud vehicle id 33, theme 0) and drives it through its generic "Apache" BLE path.

Legend: **[live]** = confirmed on the bike, **[code]** = from analysing the official app only, not yet seen on the bike, **[?]** = inferred.

## 1. GATT

| Item | Value |
|---|---|
| Advert name | `TVSRTR310…` (the app only checks that the name contains "TVS") |
| Service | `5456534D-5647-5341-5342-454E544F5251` (ASCII "TVSMVGSASBENTORQ") [live] |
| Notify (bike to phone) | `0x5354` [live] |
| Write (phone to bike) | `0x5352`, write with response [live] |
| Device Info 0x180A | TI SDK placeholder strings, PnP vendor 0x000D (TI). BLE module is likely a TI CC26xx [live] |
| MTU | 251 on macOS. App requests 512, but frames are 20 bytes [live] |
| Pairing / bonding | Not needed. The Mac connected, subscribed and wrote with no bond [live]. The app's UI insists on an OS bond, but that's the app's choice, not the bike's |
| Auth / challenge | None for Apache. The AES challenge and user-id frame only apply to U388/iQube [code] |
| Cloud | Not needed for BLE. The cloud only supplies the vehicle id/theme to the app [code] |

## 2. Frame format

Every frame is **20 bytes** [live]:

```
[0] start   0x5A (bike frames, some phone frames) / 0x5B (phone frames)
[1] dataId
[2..17] payload
[18] checksum   = 255 - (sum(plain[0..17]) % 256)      (status frames; [live] 116/116 valid)
[19] 0xFF
On the wire bytes 2..18 are XORed with 0xEA. Bytes 0, 1 and 19 are sent in clear.  [live]
```

There's no length byte and no fragmentation: one notification is one frame. All multi-byte values are big-endian.

## 3. Start-up: the bike stays silent until the phone talks [live]

1. Connect and enable notify on `0x5354`. **Nothing arrives** (20 s and 40 s tests).
2. Write one `5B 4A` status frame (section 5). Telemetry starts **within 50 ms**.
3. The app then repeats `5B 4A` every 2 s. If writes stop, the stream stops about **9 s** after the last one and the link stays up [live]. So the keep-alive must be under ~9 s; 2 s is what the app uses, 4-5 s should be safe but is untested.
4. **Ignition off does not drop the link** [live, Android, 2026-10-18]. The BLE module stays powered: the stream stops, but the GATT link stays up (a reconnect 20 s later completed in 7 ms) and the module keeps advertising. In that test the link dropped (supervision timeout, status 8) about 2 min after the first ignition off; the exact key timing was not recorded. A client must therefore detect a *silent* link and keep sending `5B 4A`, not wait for a disconnect.
5. **Android bonds on first use.** The first connection from the phone raised the system pairing dialog (Just Works, LE link key stored). macOS connected with no prompt.

## 4. Telemetry (bike to phone)

Observed rates [live]: `5A 10` and `5A 12` about every 0.3 s; `5A 11` about every 2.5 s; `5A 5F` about every 4 s; `5A 7D` and `5B 42` in a burst right after connect.

### 5A 10, motion (every 0.3 s)
| Off | Len | Field | Scale | Live sample |
|---|---|---|---|---|
| 2 | 1 | speed | km/h | 0 |
| 3 | 3 | odometer | /10 km | 26872.5 |
| 6 | 1 | fuel | % | 45 |
| 7 | 1 | average speed (app ignores it and computes its own) | km/h | 199 at standstill (doubtful) |
| 8 | 1 | instant mileage (app only reads it while speed > 0) | km/l | 165 at idle (meaningless when stopped) |
| 9 | 1 | top speed | km/h | 144 |
| 10 | 1 | throttle | % | 5 to 7 at idle |
| 11 | 1 | handlebar button: 0x80 = location tag / ignition off [live]; exactly 1 = answer, 2 = reject, 3 = reject with SMS, 4 = voice assist; `& 5 == 5` = voice assist too [code]. The app acts on 2 and 3 even when nothing rings, so they also end a call | | 0 |
| 12 | 1 | 0-60 time | /10 s, 255 = invalid | 4.3 |
| 13 | 1 | average mileage | km/l | 30 |
| 14 | 2 | unused by every parser | | always 0 |
| 16 | 2 | RPM | rpm | 1407 to 1763 (idling) |

### 5A 11, vehicle state (every 2.5 s)
| Off | Field | Notes | Live sample |
|---|---|---|---|
| 2 | sensor faults | bit 5 = side-stand sensor | 0 |
| 3 | state bits | 0x02 brake (front **or** rear; one shared bit, and in `guided.out` / `guided2.out` no other byte differs between the two, so they cannot be told apart) [live], 0x40 side stand down [live], 0x80 kill switch OFF [live]. 0x01 clutch / 0x10 e-start per code, but clutch never showed in neutral | 0x40 |
| 4 | service reminder | | 0 |
| 5 | gear | 8 or 0 = neutral. Twistgrip reads a number above the bike's top gear as no reading | 0 |
| 6 | battery | whole volts [live] | 14 running, 12 engine off, 10 while cranking |
| 7 | cluster SW version | | 4 |
| 8 | MIL blink | | 0 |
| 9 | vehicle model | | 0 |
| 10 | diagnostics | 32 = MIL on | 0 |
| 12 | turn signal | 0x01 right, 0x02 left, 0x03 hazard [live] | 0 |
| 13 | engine temperature | raw - 25 °C | 0x84 = 107 °C [?] (compare with your cluster) |
| 14 | unknown. The U400 parser calls it intake air temp, the generic Apache class calls it "screen matrix"; live values (2e, 30, 61, 6d, c1, fe, ff) jump with no link to any control | | not usable yet |
| 15..16 | accumulated fuel-injection time (U400 parser) | /100 | 0 at idle |
| 17 | high nibble x10 = backlight (flickered 3↔2 with the stand up), low nibble = ride mode [live: 2→3 on mode change] | | 0x32 |

### 5A 12, trip and range (every 0.3 s)
| Off | Len | Field | Scale | Live sample |
|---|---|---|---|---|
| 2 | 1 | lean angle | raw | 0 |
| 3 | 2 | range (DTE) | km, FFFF = invalid | 156 |
| 5 | 1 | wheelie offset | | 0 |
| 6 | 1 | acceleration level | 0→-2, 1→-1, 3→1, 4→2, 5→3, 6→4, else 0 | 12 → 0 |
| 7 | 1 | torque | raw | 0 |
| 8 | 2 | trip distance | /10 km | 1475.6 |
| 10 | 1 | trip hours | | 30 |
| 11 | 1 | trip minutes | | 55 |
| 12 | 1 | trip mileage | km/l | 30 |
| 13 | 2 | fuel counter (app calls it "trip fuel", /10) | unit unverified | 7489 → 7490 during a 35 s idle, so it counts live |
| 15 | 1 | overspeed limit | km/h | 110 |
| 16 | 1 | overspeed alert on | bit 0 | 1 |

### Other bike frames
- **5A 16 lap timer** [code]: [2..4] lap m:s:ms, [5] lap number, [6..8] best lap, [9] best lap number, [10] 1 = new lap, 2 = reset.
- **5A 18 engine data** [code]: [2] load, [3..4] fuel-injection time, [5] MAP, [6] baro, [7] IAT, [8] engine temp, [9..10] injection time, [11] battery, [13..14] run time, [15..16] distance. Not seen live, no request frame exists anywhere in the app, and the RTR 310's own legacy parser has an **empty** 5A 18 handler. The RTR 310 probably never sends it.
- **5A 5F TPMS** [live, no sensors fitted]: [4..9] sensor MAC, [10] battery x0.1 V, [11] temp - 40 °C, [12] flags (0x20 = rear) plus a 12-bit pressure in the low nibble of [12] and all of [13]; for id 33 the value is round(raw/10) psi. A pressure counts even when the sensor MAC is all zero; a wheel with neither has no sensor.
- **5A 7D VIN** [live]: [2..18] 17 ASCII characters, the bike's VIN. No checksum. The captures in `research/captures` carry a made-up VIN in its place.
- **5B 42 cluster MAC** [live]: sent once after connect. Bytes [7..12], reversed, are the cluster's BLE MAC, which matches the GATT System ID. The captures carry a made-up MAC in its place. The Apache parser ignores it; older TVS parsers copy these bytes as a MAC.
- **5A 6B music button** [code]: [2] 0 play, 1 pause, 2 play or pause, 3 next, 4 previous, 5 volume up, 6 volume down. **Byte 2 is not scrambled**: the app undoes the XOR twice on this frame, and its older U400 parser, which undoes it once, looks for 232, 233 and 238 (2, 3 and 4 XOR 0xEA). The N597 path undoes it once, so there it is scrambled. The app checks neither length nor checksum. It answers with a media key (previous goes twice, since once only restarts the track) or one step of the media volume. Whether the cluster sends it before it has been told that music is playing (`5B 60`) is unknown.
  On the bike these are **double** presses, says TVS's owner's manual for the RTR 310 and RR 310: ENT next, Return previous, Down pause and play. Calls are single presses: ENT answers, Return rejects. The cluster shows calls only with My vehicle > Connectivity > Mobile phone > Display call on, and turns telephony off in Track mode.
- **5A 29 WiFi password** [code]: 16 ASCII bytes. Cluster WiFi and map mirroring are gated to other models (ids 42/50/51), so they're probably unused on the RTR 310.

## 5. Commands (phone to bike)

| Frame | Purpose | Risk | Status |
|---|---|---|---|
| `5B 4A` | Phone status: [2] the phone's signal bars 0 to 4 (high digit) and battery 0 to 5 (low digit: under 10% 0, 20% 1, 40% 2, 60% 3, 80% 4, else 5) [code], overspeed limit, 12h clock, AM/PM, missed calls, network type, date, call state, voice assist. **This is the keep-alive.** | Low. It sets the cluster clock. Sending 120 did not change the stored overspeed limit (stayed 110) | [live] |
| `5B 52` | Rider name, up to 17 chars `[A-Za-z0-9 ]` | Low | [code] |
| `5B 43` | Incoming caller name/number (the app repeats it every 500 ms during a call). The cluster keeps the first one of a call and ignores a different one after it | Low | [live] |
| `5B 4C` | Custom text line (`5B 4C 00 <feedbackId> <text>`) | Low | [code] |
| `5B 62/63/61` | Music title / artist / album: [2..17] up to 16 characters, checksum at [18]. A title sent once shows for 1 to 1.5 s [live]. Repeated every 500 ms it stays up, and seems to go a few seconds after the last one [live, by eye]; repeating only `5B 60` doesn't keep it up [live]. The line under the title is the album's `5B 61`; the artist's `5B 63` doesn't show [live]. The app fills them from the player's notification: title, text and sub-text, which is often the playlist. The rider name, caller and custom text have no checksum and use [18] for text | Low | [code] |
| `5B 60` | Music state: [3] 0 play / 1 pause / 254 stop, [5..6] current m:s, [7] volume 0 to 100, [12..13] total m:s; checksum at [18]. The app sends it right after linking and with every track change | Low | [code] |
| `5A 4E` | Turn-by-turn navigation: [2..3] distance to turn (m), [4..5] remaining time (min), [6..8] remaining distance (m), [9] pictogram, [11] FF while navigating and 0 once within 20 m of the destination, [13] alert, [14] prefix; checksum at [18]. The app repeats it every 400 ms and has no stop frame: it stops repeating | Low | [code] |
| `5B 7E` | Rider birth date (`02 day month 00 00 01`) | Low | [code] |

The official app can also send frames that change stored settings on the bike: vehicle settings, trip reset, calibration and, on other TVS models, lock and unlock. They are left out of this document on purpose. Twistgrip never sends them, and you shouldn't experiment with them on a bike you rely on.

Pacing in the app: one GATT write in flight at a time, write-with-response, no app-level ack (0x25/0x27 are U388 lock-response markers).

## 6. Why the official app drains battery [code]
- Foreground service typed `connectedDevice|location`, plus an always-on LocationService.
- A partial wake lock with a 30 min timeout, re-acquired on every connect (the drop flag is hard-coded false).
- A 200 ms ignition-poll timer, plus `5B 4A` writes with response every 2 s.
- Scanning is LOW_LATENCY with no hardware filter, restarted every 3 min.
- `autoConnect=false` for Apache, which is why every connection is manual.

## 7. Design notes for a personal client
- Use OS-level background reconnects (Android `autoConnect=true` / iOS state restoration / Companion Device presence) instead of scanning loops. Filter on the service UUID in hardware.
- No location, no wake lock. Only write `5B 4A` while a consumer needs data. Test whether a slower keep-alive (5-10 s) is enough.
- The stream is about 7 frames/s; drop what you don't display.
- 5A 11 is sent **only when something in it changes** (engine temp ticks, switches, voltage), not on a timer [live]. Clutch, high beam, pass, horn and engine start produce no frame, so they're not in the protocol.
- Fuel % and range drop when the bike is lifted off the side stand (44→36 %, 156→122 km): the fuel sender reads the tank level at a lean [live].
- Open questions: what is `5A 11[14]`? Is the engine temp offset 25 or 40 (check against the cluster)? What unit is the `5A 12[13..14]` fuel counter? Is a 4-5 s keep-alive enough?

## 8. Hidden data points (sent by the bike, not shown by the official app)

| Data point | Where | Status | Use |
|---|---|---|---|
| Live fuel-used counter | 5A 12 [13..14] | [live] increments at idle; unit unknown | Fuel-flow / L-per-hour estimate, refuel detection |
| Raw RPM at 0.3 s | 5A 10 [16..17] | [live] | Shift light, idle-stability graph (the app only shows a gauge) |
| Throttle % at 0.3 s | 5A 10 [10] | [live] | Throttle trace for ride logs |
| Brake / side stand / kill switch | 5A 11 [3] | [live] all three | Brake-light check, brake count per ride, "stand down" alert, engine-stop reason |
| Battery voltage | 5A 11 [6] | [live] 1 V steps | Charging check (14 V running), weak battery alert at crank |
| Accumulated injection time | 5A 11 [15..16] | [code], 0 at idle | Fuel-use cross-check |
| Indicator left / right / hazard | 5A 11 [12] | [live] | "Indicator left on" reminder (the app only plays a tick sound) |
| MIL / ABS MIL / sensor faults / service due | 5A 11 [10], [8], [2], [4] | [code], all 0 now | Fault logger with timestamps |
| Cluster firmware version | 5A 11 [7] | [live] = 4 | Detect firmware changes after a service |
| Cluster BLE MAC | 5B 42 [7..12] | [live] | Reconnect by address without a scan |
| VIN | 5A 7D | [live] | Multi-bike support |
| Lean angle / wheelie / torque / accel level | 5A 12 [2], [5], [7], [6] | [code], 0 at standstill | Probably only populated on IMU/ride-mode trims; check on a ride |
| TPMS (if sensors are fitted) | 5A 5F | [live] frame arrives, no sensors | Tyre pressure / temperature / battery |
| Stored overspeed limit / alert flag | 5A 12 [15..16] | [live] 110, on | Read-back of the cluster setting |
