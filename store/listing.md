# Twistgrip: store listing

Everything Play Console asks for on the main store listing, the App Store listing, and the Instagram set.

| Field | Limit | Text |
|---|---|---|
| App name | 30 | Twistgrip |
| Short description | 80 | Live cockpit, ride replay, fuel cost and bike health for TVS Bluetooth bikes. |
| Package | | com.arunprakashg.twistgrip |
| Category | | Auto & Vehicles |

## Full description (4000 max)

Twistgrip is the pit wall in your pocket: a companion app for TVS bikes with a Bluetooth cluster, tested first on the Apache RTR 310, that reads what your bike already reports and turns it into something worth looking at.

LIVE COCKPIT
• Speed, revs, gear and throttle, straight off the bike
• Shift lights that build to the redline, then flash
• Turn the phone for a full-width mounted mode, with the screen kept on while you ride
• Night, Sunlight and Auto themes

EVERY RIDE, REPLAYABLE
• Rides record themselves when the engine starts
• Scrub through the route with speed, gear and revs, second by second
• A logbook with a monthly calendar, records and CSV export

FUEL THAT MAKES SENSE
• Fuel and range, with a stand-aware reading
• Litres each ride burned and what it cost, priced from your own fill-ups
• Economy by speed, so you know where your mileage goes

HEALTH BEFORE YOU RIDE
• Battery, engine temperature and fault lights decoded from the cluster
• Alerts for an indicator left on, low fuel, or walking away with the key on

ON THE BIKE'S DISPLAY
• Your name on the welcome screen, the time and incoming calls

YOUR PHONE REACTS
• Optional ride events for Tasker, MacroDroid and Samsung Routines: bike connected, ride started, ride ended with distance, litres and cost, parked, and alerts
• Home-screen shortcuts for the cockpit, Find my bike, fuel and the launch timer, and widgets

ON YOUR WRIST
• A Wear OS ride screen: speed, gear, revs and the time, with indicators that glow in from the edge
• Parked, the watch shows fuel and range and finds your bike; a tile keeps them a swipe away
• Complications for your watch face: fuel and range any time, plus revs, gear, speed and indicators while you ride
• The Twistgrip watch face, a separate download, puts a live rev arc round the clock

PRIVATE BY DESIGN
• No account needed and no ads. Rides stay on your phone
• Automation events never carry your location

Try it without a bike: the demo bike invents a ride so you can explore every screen.

Twistgrip is an independent app. It is not made, affiliated with or endorsed by TVS Motor Company. "TVS", "Apache" and "RTR" are trademarks of their owners.

## Graphics

| Asset | Size | File |
|---|---|---|
| App icon | 512 × 512, 32-bit PNG | `play/icon-512.png` |
| Feature graphic | 1024 × 500 | `play/feature-graphic.png` |
| Phone screenshots (7) | 1080 × 1920 | `play/phone-01…07-*.png` |
| App Store iPhone screenshots (10) | 1206 × 2622 | `appstore/iphone-01…10-*.png` |
| App Store iPhone Duo screenshots (10) | 2007 × 2853 | `appstore/duo-01…10-*.png` |
| App Store header | 3840 × 1646 | `appstore/header.png` |
| App Store search results image | 1920 × 1280 | `appstore/search.png` |
| Wear OS screenshots (5) | 454 × 454 | `play/wear-01…05-*.png` |
| Instagram carousel (9) | 1080 × 1350 | `instagram/carousel-01…09-*.png` |
| Instagram story | 1080 × 1920 | `instagram/story.png` |

Screens come from the emulator with demo data (the debug-only showcase seeder), with the status bar, navigation bar and demo banner cropped off. `shots.py` lays out the Play phone screenshots and the feature graphic from seven captures (`garage`, `cockpit`, `ride`, `replay`, `logbook`, `fuel`, `health`): `uv run python store/shots.py <captures dir> <out dir>`. `compose.py` makes the icon, the Wear OS and watch face images and the Instagram set. Both need the Archivo and Martian Mono fonts from `core/designsystem` visible to fontconfig. The boards are in `design/mockups/2026-12-store-listing/`.

The App Store images come from the iPhone app instead: Debug-build captures from an iPhone 18 Pro simulator and the iPhone Duo's outer display, with the demo bike, laid out by `appstore.py` in the same style (`uv run python store/appstore.py <iphone dir> <duo dir> <out dir>`; its docstring has the capture commands). The app is iPhone only, so the iPad and Apple Watch slots stay empty.

## App Store

The iOS listing in App Store Connect. The app is in a public TestFlight beta, and version 1.0 isn't submitted for review yet. It leaves out what iOS can't do: answering calls, maps directions on the cluster, now playing from apps other than Apple Music, automation events, Wear OS, widgets and shortcuts.

| Field | Limit | Text |
|---|---|---|
| Name | 30 | Twistgrip |
| Subtitle | 30 | Live cockpit for your bike |
| Promotional text | 170 | Your bike's speed, revs, gear and fuel, live on your phone. Every ride recorded and replayable, with what it cost. Free, no account, no ads. |
| Keywords | 100 | motorcycle,bike,dashboard,speedometer,rpm,tachometer,ride log,fuel,mileage,trip,gps,bluetooth,rider |
| Category | | Utilities, then Navigation |
| Age rating | | 4+ |
| Price | | Free |

### Description (4000 max)

Twistgrip is the pit wall in your pocket. It connects to TVS bikes with a Bluetooth cluster, reads what your bike already reports and turns it into a live cockpit, a ride log and fuel costs that make sense.

LIVE COCKPIT
• Speed, revs, gear and throttle, straight off the bike
• Shift lights that build to the redline, then flash
• Turn the phone for a full-width mounted mode
• Night and Sunlight themes

EVERY RIDE, REPLAYABLE
• Rides record themselves when the engine starts
• Scrub through the route with speed, gear and revs, second by second
• A logbook with trips, records and GPX and CSV export

FUEL THAT MAKES SENSE
• Fuel left and range, with the tank drawn on your bike
• What each ride burned and what it cost, priced from your own fill-ups
• Economy by speed, so you know where your mileage goes

HEALTH BEFORE YOU RIDE
• Battery, engine temperature and fault lights from the cluster
• Alerts for an indicator left on, low fuel, or the key left on

RIDE TOGETHER
• Groups with friends, joined by a link
• Live group rides: who is moving, how far away, and who is low on fuel

MORE THAN ONE BIKE
• Each bike keeps its own rides, fuel log and figures

PRIVATE BY DESIGN
• No sign-in and no ads. Rides stay on your phone
• Groups need only a name you choose

Try it without a bike: the demo bike invents a ride so you can explore every screen.

Built and tested first on the Apache RTR 310. Other TVS bikes with the same Bluetooth cluster should work too.

Twistgrip is an independent app. It is not made, affiliated with or endorsed by TVS Motor Company. "TVS", "Apache" and "RTR" are trademarks of their owners.

### Review notes

Twistgrip connects over Bluetooth LE to the instrument cluster of the rider's own TVS motorcycle. To review it without a bike, open the app and tap "Explore with a demo bike" on the first screen. The demo bike plays an invented ride, so every screen (cockpit, garage, logbook, ride replay, fuel, insights) has data. Tap Stop in the banner to end the demo. No sign-in is needed. Location is used only while a ride records, to save its route, and to remember where the bike was parked.

## Wear OS

The watch app ships in the same listing: it has the phone app's package, so Play shows it to watch owners from this page. Add `play/wear-*.png` under the Wear OS screenshots, which Play wants square, at least 384 px, and showing only the screen, with no frame or caption. Play masks them to a circle itself.

1. The ride screen, with the left indicator's glow sweeping in
2. The ride screen: speed, gear, revs, the time, fuel and trip
3. Parked: range left and Find bike
4. The tile
5. The watch face mid-ride

## Watch face listing

The watch face is its own app, `com.arunprakashg.twistgrip.watchface` (Watch Face Format, no code), so it needs its own listing. Its rev arc, gear, speed and indicators come from the Twistgrip watch app, so without it the face is a clock with the watch battery.

| Field | Limit | Text |
|---|---|---|
| App name | 30 | Twistgrip Watch Face |
| Short description | 80 | A bike-dash watch face: revs, gear and speed round the clock. |
| Package | | com.arunprakashg.twistgrip.watchface |
| Category | | Personalization (Watch faces) |

### Full description

Your bike's dash, on your wrist. The time sits in the middle of a rev counter that sweeps with the engine, with the speed and gear beneath it.

• A rev arc that runs to the redline as you ride
• Speed and the gear you're in, straight off the bike
• Indicators glow in from the edge of the dial, left, right or both
• Parked, it shows P with fuel and range; the bottom slot takes any complication you like
• A quiet always-on mode that keeps the time, fuel and range

The live parts need the Twistgrip app on your phone and watch, linked to your bike. Without it you still get the time, the date and your watch battery.

Twistgrip is an independent app. It is not made, affiliated with or endorsed by TVS Motor Company.

### Graphics

| Asset | Size | File |
|---|---|---|
| App icon | 512 × 512, 32-bit PNG | `watchface/icon-512.png` |
| Feature graphic | 1024 × 500 | `watchface/feature-graphic.png` |
| Wear OS screenshots (4) | 454 × 454 | `watchface/wear-01…04-*.png`: riding, indicator glow, parked, always-on |

The Wear OS images come from the `wear_os6` emulator (454 px round) with the debug-only phone feed standing in for the phone, and the real clock. `python3 compose.py <watch captures> . wear` writes both sets, taking the captures `app-glow`, `app-ride`, `app-parked`, `tile`, `face-ride`, `face-glow`, `face-parked` and `face-aod`.

## Before publishing

- The name keeps clear of TVS's marks ("TVS", "Apache", "RTR"), which appear only in the description to say which bike the app works with, along with the disclaimer. Keep them out of the title, icon and screenshots' headlines.
- Search India's trademark registry (ipindia.gov.in, class 9) for "Twistgrip", and check the Play Store, the domain and the Instagram handle are still free. On 20 Oct 2026 Play showed no app by that name; the closest use was Manfrotto's TwistGrip phone camera rig.
- The app talks to the TVS cluster, so TVS could object to that whatever the name. Their blessing is worth getting before a public launch.
