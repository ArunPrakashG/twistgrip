# Design gaps

The app compared with the "RTR 310 App Redesign" canvas, screen by screen, on 20 Oct 2026. Boards were rendered with headless Chrome at 390 px wide. The app was captured on the API 34 emulator with the demo bike running.

Each item is marked:
- **[done]**: built to match the board in this pass.
- **[later]**: not built yet; the reason is given.
- **[no data]**: the bike doesn't send what the board shows, so the app shows the nearest real value and says why.
- **[ok]**: already matches.

First run (Welcome, First contact, Pairing, Permissions, Personalize) and Settings were built in a separate session (f335bf1) and checked against their boards after the merge.

## Shell
- [done] Nav bar icons: the board uses a garage outline, a document, a bar chart and sliders, and the centre button is a record mark, not a play triangle.

## Garage (home)

Since #54 the Garage is one screen, built to the "less is more" board: the bike in line art with a see-through tank, "210 km to empty", three chips (battery, engine, odometer), the cockpit button, four tools (Launch, Trips, Records, Find bike) and the last ride. The items below describe the earlier Garage. What moved: the greeting and status line became the dot in the top row; the callouts and the Fuel and Health cards became the tank and the chips, which open Fuel and Health; Last 7 days lives in the Logbook's weeks, and the 7-day economy figure is gone (Insights keeps the month's); the Last parked card is the Find bike tool, with the time under it; recent rides went from three to one; the demo switch only starts the demo now, below the last ride, and the banner stops it.

- [done] Header: an alerts bell with an unread dot and the rider's initial, in place of the settings gear.
- [done] Greeting: uses the rider name from the Cluster screen. It also says "Good evening" at 01:46, so the time-of-day bands need checking.
- [done] Status line when parked: "Parked for 41 min · synced at 18:24".
- [done] Line-art bike under the 310 spotlight, with dots that tie each callout to the part it describes.
- [done] Callouts: battery "at key-off", odometer "+31.6 TODAY", engine "Normal · no faults".
- [done] Start ride card subtitle: "Records when the engine starts".
- [done] A row of three tiles (Launch timer, best time; Cluster link, the name shown; Live data, raw frames) replaces the list rows at the bottom.
- [done] Fuel and health cards get chevrons. Health shows "Service in 1,128 km".
- [done] Last 7 days: the date range, "5 rides · 4 h 15 min · 31.0 km/l", and tapping a bar shows that day.
- [done] A Last parked card with a map thumbnail and "140 m away" replaces the Find my bike row.
- [done] Recent rides: three rides, each with its route thumbnail.
- [ok] The demo-bike switch stays: the board has no demo, and the app needs one.

## Logbook
- [done] Header: the date and an export button. Subtitle: "Rides log themselves when the engine starts."
- [done] Month so far: big distance, change against last month, then rides, saddle time and economy.
- [done] Calendar heat map: kilometres per day, with a drop marking each fill-up.
- [done] Today's ride card and a Records row (top speed, best 0–60, longest ride).
- [done] Rides grouped by week with weekly totals, and a divider at each month.

## Ride replay and share
- [done] Header "RIDE REPLAY" with export. Stats: distance, time, average speed, economy.
- [done] Map with the route coloured by speed, a live readout and a timeline with moment dots. Playback has skip buttons and ×30/×60/×120 speeds.
- [done] Stacked charts: speed, rpm with the shift-light line, and gear.
- [no data] Lean angle: the bike sends none and Pitwall doesn't record the phone's sensors.
- [done] Moments list: alerts on the ride, top speed, spots marked from the notification.
- [done] Time in gear bars.
- [done] Share screen: card styles (Night, Heat, Volt, Paper), "Hide start and finish", "Show top speed", then save or share the image.

## Insights

Since #311 Insights follows the board in `design/mockups/2026-12-insights`: one score dial, a row for the bike's upkeep, and tiles that each open a page. The items below describe the earlier page. What moved: economy, shift points and braking each became a page; where the revs go is on the shifting page; the 24-hour dial is on the page behind "When you ride".

- [done] Header: the date and an info button.
- [done] Economy: km/l for the month, a scatter of rides by average speed, and stepping through rides.
- [done] Shift points: a chart of upshifts against speed with a line per gear, a gear picker with km/h per 1,000 rpm, and the shift-light setting.
- [done] Braking: share of engine braking, presses per 10 km, roll-off before braking, hard stops.
- [done] Where the revs go: one stacked bar and a list.
- [done] When you ride: a 24-hour dial, before-10-am share, earliest start, and one line of insight.

## Bike health
- [done] Report button that exports a summary for a mechanic.
- [done] Overview dial: five systems, "5 of 5 normal / All clear".
- [done] Battery: voltage over the last ride, with charging and key-off marked. This needs battery voltage stored with each sample.
- [no data] Crank dip: the dip comes before the ride starts recording, so it is shown only when frames from key-on are seen.
- [done] Engine temperature: a scale with a marker, "Warmed up in N min", and the raw value with both possible offsets.
- [done] "Help confirm it": a cold-start check. After the bike has stood for hours the engine is at air temperature, so the rider sets the air temperature and Pitwall keeps whichever offset (+25 or +40) lands within 6 °C. The confirmed offset is stored on the phone and used on every screen.
- [done] Sensors & lamps: a check or dash per row, and brake presses.
- [done] Service: "1,128 km to go", a progress bar, last and next service. Built in this pass.
- [done] Card titles are bold sentence case on this screen and on Fuel, Alerts and Find my bike, not mono labels.

## Fuel & range
- [done] Tank drawing with the level, and an Upright / On side stand switch.
- [done] "Why the stand reads high" card from the last stop.
- [done] Economy: a line chart of the last 10 rides against the average.
- [done] Log a fill-up inline: litres stepper, cost and price per litre. The litres start from what the upright reading says is missing.
- [done] "Pitwall spots the fuel jump": a parked reading 15% or more above the last one taken the same way (upright or on the stand) counts as a fill-up. The litres start from the jump, and "Not a fill-up" waves it off.
- [done] Fill-ups list for the month, with distance since the last fill and km/l.
- [done] Running costs (`design/mockups/2026-12-running-costs`): cost per km from the first full tank logged, with fuel and everything else apart, and the expenses the rider adds. Petrol still in the tank is not counted, insurance counts by the day, and the figure waits for 500 km.
- [done] History report (`design/mockups/2026-12-history-report`): a PDF of the odometer, services and economy for a buyer or a workshop, each line marked as read from the bike or typed in by the owner. Amounts and the rider's name start off.
- [done] Planned route (`design/mockups/2026-12-planned-route`): follow a GPX file from another app, with the next turn on the bike's display. Under Experimental and off by default: it hasn't been tried on a bike yet.
- [done] Long trips (`design/mockups/2026-12-long-trip`): several days' rides read as one, with its days, distance, riding time and fuel cost. Deleting a trip keeps its rides.
- [done] Rain check (`design/mockups/2026-12-rain`): off until the rider agrees to send a rough area. A heads-up in Garage and a quiet notification at switch-on when rain is 50% likely or more in the next six hours. The board's one-line "Forecast from" has a link to the weather service under it, which its licence asks for.

## Find my bike
- [done] Full-height map, with the sheet on top.
- [done] "LAST SEEN 18:24" chip, distance and walking time, "Saved at 18:24 at key-off · ±8 m". Built in this pass: the fix is taken at key-off.
- [no data] The Bluetooth range ring: the app can't measure the distance to the bike over Bluetooth.
- [done] Spots marked during the ride, listed as tags.

## Alerts
- [done] "Mark all read" and "N new since your last look".
- [done] A 30-day strip with a dot per alert.
- [done] NEW and EARLIER sections. Cards expand to show what happened and a "See it on the replay" link.
- [done] Rule rows with icons and threshold chips. Tapping a chip steps the threshold: indicator 15, 20, 25 or 30 s (25 by default), low fuel 10, 15, 20 or 25% (10 by default). The low-fuel row says roughly how much range that leaves ("≈ 66 km of range"), from the cluster's own range. The cockpit's indicator pill follows the same setting.
- [done] New rule: "Side stand down", from the Main board's "indicator · overspeed · stand". It fires once when the stand reads down at 5 km/h or more, and again only after the stand has gone up.
- [done] New rule: "Service due", 1,500 km before, once per logged service.
- [done] New rule: "Walked away, ignition on". With the bike stopped, the app reads the link's signal every 2 s (`readRemoteRssi`). It alerts when the signal stays 18 dB below its level beside the bike and under -82 dBm for 4 s, or when the link dies while fading. Not while the engine runs, unless the link drops. When the signal recovers, the alert says how long the rider was away. The levels haven't been tuned on a real walk yet: the log shows "parked signal" lines for that.
- [done] New rule: "Key reminder", off by default. After key-off, the same fading signal brings "Got your key?" on the phone and the watch, once per stop. The bike can't sense the key, so it's a nudge and isn't logged with the alerts. It waits up to 3 min; the bike's Bluetooth stays up for about 2 min after key-off.
- [done] New rule: "Break reminder", off by default. After 60, 90 or 120 min (90 by default) without a stop of 10 min, "Time for a break?" on the phone and the watch, once per stretch. It waits out slow traffic: the bike has to be moving at 30 km/h or more. It is about the rider, so it isn't logged with the alerts.
- [done] Spoken alerts, off by default: low fuel, the speed alert, an indicator left on, the side stand and faults, read out in the phone's own offline voice. Music gets quieter while it speaks. Only with a headset unless the rider says otherwise, faults before speed before the rest, and never over a call. How a helmet headset lowers the music hasn't been tried yet.

## Launch timer
- [done] Best time beside the run type, a ready chip, speed and gear with a 0–60 bar.
- [done] Speed against time chart, this run and best. The best run's trace is now kept with its time.
- [done] 0–20, 0–40 and 0–60 splits.

## Cockpit
- [ok] Night, Focus and Sunlight layouts match.
- [done] REC with the clock and the frame rate, counted from every frame received.
- [no data] Lean: the tile shows top speed instead.
- [done] Landscape: the right panel leads with REC (or DEMO) and the session clock, then ride, range and fuel; fuel takes the board's lean slot. The rev bar has a tick where the needle is, and the speed sits on a soft accent glow at night.
- [ok] "Hold to leave" stays: holding leaves the cockpit, and a ride ends by itself when the engine stops, so the board's "Hold to end" would promise something the button doesn't do.

## Motion
- [ok] Duration tokens (90, 160, 240, 400, 300 ms stream) and the four easings match. Digits roll in 170 ms; the needle glides 300 ms between frames.
- [done] Cluster sweep: when a bike or the demo connects, the rev gauge sweeps to the limiter in 820 ms and back in 640 ms, with "SELF-TEST" in place of the scale label.
- [done] Stale fade: 3 s without a frame from the source and the cockpit dims to 45% in 400 ms, with "LAST FRAME N S AGO" on top. Any frame counts, changed or not, so a bike parked with the key on doesn't go stale.
- [done] Route draw-on: the ride replay's route draws itself on over 1.6 s when the ride opens.
- [done] Reduce Motion: with the system's "Remove animations" on, the sweep and route draw-on jump to their end, digits cross-fade in place and the shift lights hold instead of flashing. The needle still glides.
- [ok] Alert drop-in: the cockpit's indicator pill slides in over 400 ms with no overshoot.

## Widgets, Live Update and watch
- [done] 4 × 2 on a ride: the ride time (a system chronometer) with the ride's name beside it, "RIDE TIME · SINCE 17:36", then TRIP, FUEL and RANGE with their labels above. The live pill is volt text on a dark pill, as on the board.
- [done] Fuel 2 × 2: a ring with the percentage and FUEL in the middle, the range left under it, and a tick at the low-fuel alert's threshold.
- [done] Find my bike 2 × 2: a sketch of streets with the bike's dot behind the text. Parked, it shows the distance and "Saved 18:24 · 2 min walk" from the phone's last known location, or the time saved when there's no fix.
- [done] Live Update: the status-bar chip is now the ride-time chronometer (it was the distance). The card has a fuel bar under "20.2 km so far · fuel 37%, 125 km left", and keeps Mark spot and Mute alerts.
- [done] Watch ride screen: a rev arc with a redline tick, "GEAR 4", the speed, KM/H, and "INDICATOR ON" in amber while an indicator blinks; the arc turns amber with it. The phone now sends rpm and the indicator with each update. Built and compiled; not yet seen on a watch emulator.
- [ok] Haptics: two short taps for the indicator, one long for low fuel.

## Components and System
- [ok] Colour tokens (night surfaces, text, signals, Sunlight paper and inks, the four accents) and the type families match the System board.
- [done] Screen titles: the boards set them in Archivo at 112% width, weight 700, 31 px, tracked −0.015 em. They were in the 125% / 800 display cut, so "Three permissions, each with a job" ran to three lines. A `heading` style now covers first run, Garage, the detail screens and Find my bike.
- [ok] Hold to confirm is 1.2 s; the nav bar shows only on the four tabs, so it's gone in the cockpit.
- [no data] The board's overspeed slider says "MIRRORED TO CLUSTER". Pitwall can read the cluster's limit but not write it, so the speed alert stays Pitwall's own.

## First run
- [ok] Welcome matches: the dial, the three promises, Pair and the demo link.
- [ok] Permissions matches, now with the title on two lines (see Components and System).
- [ok] Pairing: the board shows the bike already found, with its signal. The app uses Android's companion-device chooser, which lists bikes itself, so the step shows the search and hands over to the chooser.
- [done] Personalize: Theme offers Night, Sunlight and Auto, as Settings does.
- [done] Personalize: a km/h or mph switch. Every speed and distance in the app is km from the bike; Miles and mph in Settings covers the cockpit, Live data, logbook, ride detail, share card and ride notification; the launch timer, braking figures and the watch stay metric.
- [ok] Personalize: the board's "Name on the cluster" switch is the rider name row; a name, when set, is what Pitwall sends to the cluster.
- First contact was not recaptured in this pass: it needs a paired bike's first frames.

## Settings
- [ok] Profile card, Bike, Riding, Display and Your data sections match the board.
- [done] Speed alert: a − / + stepper, off or 60 to 150 km/h in fives (100 by default). At that speed the phone chimes (real bike only, like the notifications) and the cockpit's edge flashes red; it fires again only after the speed drops 5 km/h below. The note under it gives the cluster's own limit, kept from the bike's trip frame, and says only the bike can change it.
- [done] Economy unit: a km/l or L/100 km switch with this month's figure under it. Every economy readout (Garage, Logbook, Ride replay, Insights, Fuel, Live data, First contact) goes through one formatter, `EconomyText`. Charts still plot km/l, so higher is better in either unit.
- [done] Auto cockpit theme: a third tile beside Night and Sunlight. While the cockpit is open, the light sensor picks Sunlight at 8,000 lux and goes back to Night at 1,500 lux, after 3 s past the threshold. Without a light sensor Auto stays on Night. The cockpit's own button picks Night or Sunlight outright.
- [no data] Lean angle calibration: Pitwall doesn't record lean, so there's nothing to calibrate.

## Cluster and Diagnostics
- [ok] Built from the boards in f18f0cb.
