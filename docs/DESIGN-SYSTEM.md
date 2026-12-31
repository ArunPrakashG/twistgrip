# Night Circuit: the Twistgrip design language

Twistgrip looks like an instrument panel. The screen is near black, one accent colour does the talking, amber and red only ever mean a warning, and every number sits under a small label, set in narrow digits that don't shift when they change.

The code is the source of truth. The values below come from `apps/android/core/designsystem` (`Color.kt`, `Tokens.kt`, `Type.kt`, `Theme.kt`, `component/`). If this page and the code disagree, the code wins: fix this page in the same pull request. The theme is called `PitwallTheme` in code because Pitwall is the codename; the product is Twistgrip.

## Principles

1. **Read at a glance, on the move.** A rider looks down for half a second. One big number, one label, one colour that means something.
2. **Honest about the bike.** If the bike doesn't send a value, say so instead of inventing one. A stale number must never look live: after 3 s without a frame the cockpit dims and says "LAST FRAME 4 S AGO".
3. **Colour never carries a state alone.** Status is a dot plus words. Warnings use amber or red *and* say what is wrong.
4. **Gloves and vibration.** Anything used while the engine runs is big. Anything that ends or deletes something is held, not tapped.
5. **Calm motion.** Live values glide; nothing bounces.

## Colour

### Themes

| Theme | When | `bg0` |
|---|---|---|
| **Night** | The default and the brand's home | `#07080B` |
| **Sunlight** | High-contrast daytime variant: warm paper, dark inks | `#F7F7F3` |
| **Auto** (cockpit only) | Sunlight above 8,000 lux, back to Night under 1,500 lux, after the light has stayed past the threshold for 3 s (`ui/cockpit/CockpitTheme.kt`) | |

The site and the watch are Night only.

### Surfaces and text

Depth is a ladder of greys, never a shadow. The app draws no shadows.

| Token | Night | Sunlight | Use |
|---|---|---|---|
| `bg0` | `#07080B` | `#F7F7F3` | Screen |
| `bg1` | `#0F1014` | `#FFFFFF` | Cards, cockpit panels (`SectionCard`) |
| `bg2` | `#18191D` | `#EBECE6` | Tiles and tracks (`MetricTile`, `SegmentedControl`, `HoldButton`) |
| `bg3` | `#23252A` | `#DFE0D9` | Secondary fills, unlit LEDs, disabled fills, 1 px card edges |
| `bg4` | `#33353B` | `#C9CBC3` | Selected segment, minor ticks |
| `text1` | `#F4F5F8` | `#101215` | Anything a rider reads |
| `text2` | `#BABEC6` | `#4A4D54` | Units, status words, secondary copy |
| `text3` | `#8E929B` | `#656970` | Labels over numbers |
| `text4` | `#656971` | `#8A8D93` | Disabled and decorative marks only (below 4.5:1 in both themes) |

### Accent

The rider picks one accent on Personalize (Settings, then Theme and accent). Each has a bright value for Night and a dark ink for Sunlight, because bright accents wash out on paper.

| Accent | Night | Sunlight ink |
|---|---|---|
| **Volt** (default) | `#D0FA40` | `#517700` |
| Ignition | `#FF8127` | `#A84A00` |
| Ice | `#63E5FF` | `#00708A` |
| Chrome | `#D2D8DF` | `#4A5560` |

- `accent` is for text, strokes and the gauge fill.
- `accentFill` with `onAccent` ink (`#0B0C08`) is for solid fills, such as the primary `PillButton`. It stays the bright value in both themes.
- One accent thing per view.

### Signals

These never change with the rider's accent.

| Token | Night | Sunlight | Means |
|---|---|---|---|
| `ok` | `#D0FA40` | `#517700` | All clear, connected |
| `warn` | `#FFB02B` | `#9F5700` | Connecting, low fuel, the shift band, an indicator left on |
| `danger` | `#FC4B44` | `#CC2827` | Redline, braking, REC, destructive actions |
| `coolant` | `#53B5F0` | `#0A6A9C` | Engine temperature |

The rev gauge and shift lights run from the accent, to `warn`, to `danger`.

### Sky

The ride page header is tinted by when the ride happened (`Sky.of(DayPart)`): two low-key colours that fade into `bg0`, so the route in the accent stays the brightest thing on it. The tint is decoration and never carries a meaning. `DayPart.of(hour)` puts dawn at 5 to 7, daylight at 8 to 16, dusk at 17 to 19 and night otherwise. A ride that crosses from one part into the next takes the later one.

| Part | Night | Sunlight |
|---|---|---|
| Dawn | `#1C2333` → `#3A2A2E` | `#E6E3F0` → `#F3E6DF` |
| Daylight | `#16222B` → `#121A20` | `#DCEAF0` → `#E9F0F2` |
| Dusk | `#2A1A2E` → `#3B2418` | `#EFE0EA` → `#F4E3D6` |
| Night | `#0B1020` → `#090C16` | `#D9DEEC` → `#E3E6EF` |

In code, read colours through `Pitwall.colors`, never from `Palette` directly, so Sunlight and the rider's accent apply. Use `Tone` (`Normal`, `Accent`, `Warn`, `Danger`, `Coolant`) when a component takes a meaning, not a colour.

## Type

One variable font, **Archivo** (OFL, `res/font/archivo.ttf`), carries every role in the app through its width and weight axes. **Martian Mono** is bundled for the store screenshots and the website only; the app doesn't draw with it.

| Role | Width | Weight | Size / line | Use |
|---|---|---|---|---|
| `titleL` | 125% | 800 | 32 / 36 | Big display titles |
| `titleM` | 125% | 800 | 22 / 28 | Card titles |
| `heading` | 112% | 700 | 31 / 35, −0.015 em | A screen's own title |
| `body` | 100% | 400 | 16 / 24 | Prose |
| `bodyStrong` | 100% | 600 | 16 / 24 | Row titles, emphasis |
| `callout` | 100% | 400 | 14 / 20 | Secondary lines, units |
| `label` | 87% | 600 | 11 / 14, +0.1 em | The label above a number, set in uppercase |
| `numL` | 66% | 700 | 56 / 56, tabular | The hero number |
| `numM` | 66% | 700 | 28 / 28, tabular | Tile numbers |

Numbers always use `numL` or `numM`: tabular digits, so a changing value never shifts sideways.

## Space, shape and touch

From `Tokens.kt`:

- **Space:** `xxs` 4, `xs` 8, `s` 12, `m` 16, `l` 20, `xl` 24, `xxl` 32, `x3` 40, `x4` 56 (dp). Tiles pad `m`.
- **Shapes:** `chip` 10 dp, `card` 16 dp, `sheet` 24 dp top corners, `pill` fully round. Every pressable thing is a pill.
- **Touch:** anything a rider can hit with a glove while the engine runs is at least `Touch.cockpit` (56 dp); everything else at least `Touch.standard` (44 dp).
- **Hold to confirm:** ending or deleting something takes a 1.2 s hold (`Touch.HOLD_TO_CONFIRM_MS`, `HoldButton`). A red fill sweeps across while held and falls back if released early. Accessibility services get a plain click.

## Motion

From `Tokens.kt`:

| Token | ms | Use |
|---|---|---|
| `FAST` | 90 | Small state flips, Reduce Motion cross-fades |
| `SHORT` | 160 | State changes |
| `MEDIUM` | 240 | State changes with more travel |
| `LONG` | 400 | Arrivals, the stale fade, alert drop-in |
| `STREAM` | 300 | Live values glide between samples, linear |
| `DIGIT_ROLL` | 170 | Changed digits roll, up when rising, down when falling |

Easings: `Standard` (0.2, 0, 0, 1), `Out` (0.16, 1, 0.3, 1), `Roll` (0.2, 0.8, 0.2, 1), `Stream` (linear). No overshoot or bounce anywhere.

Set pieces: the cluster self-test sweep when a bike connects (820 ms up, 640 ms back), the route drawing itself on when a ride opens (1.6 s), the stale fade to 45% after 3 s with no frame.

**Reduce Motion** follows the system's "Remove animations" (`ReduceMotion.on()`). Sweeps jump to their end, digits cross-fade in place, shift lights hold steady instead of flashing. The needle still glides, because one that teleports is harder to read.

Live values at 10 Hz must not recompose the screen: read them inside draw lambdas or `graphicsLayer`, as `RevGauge` does.

## The bike in 3D

The Garage shows the RTR 310 as a 3D model in the rider's own colours (`bike3d/`, board: `design/mockups/2026-12-bike-look/`). Models without one, and phones that can't draw it, keep the drawing in `BikeArt.kt`.

- `BikeStage` holds where the bike is turned to and what it wears; `BikeStageView` puts it on a page, see-through, over the page's own background. Anything placed over it asks `stage.camera` where a point of the bike is.
- It draws one shot for each change and none in between. Never feed it a value that changes with every frame of live data.
- The paints in `BikeLook.kt` are the rider's colours for their bike. They aren't tokens: don't use them for the app itself, and don't add a factory paint scheme, name or logo.
- Fuel shows in the tank only while the tank is see-through. The label above it always does, amber when low.

## Components

In `core/designsystem/.../component/`. Use these before writing a new one.

| Component | What it is |
|---|---|
| `MetricTile` | A label, a big tabular number and its unit |
| `DataLabel` | The uppercase label above every number |
| `PillButton` | `Primary` (accent fill), `Secondary`, `Danger`; optional leading icon. A full-screen question's two answers are 72 dp tall with 18 sp text |
| `SegmentedControl` | A choice between a few options; selected segment is `bg4` |
| `LinkStatus` | Dot plus words for the bike link: Connected, Connecting, Looking for bike, Not connected |
| `SectionCard` | A `bg1` card |
| `HoldButton` | Press and hold to confirm. `rememberHold` with `Modifier.holdToConfirm` puts the same hold on a control of another shape |
| `RevGauge` | The arc rev gauge, drawn on a canvas |
| `FuelBars` (in the app, `ui/common/`) | A scooter's fuel as the bars it sends: filled in the accent, amber when low, empty outlines when unknown. Never turned into a percentage |
| `RollingDigits` | A number whose changed digits roll, clipped to the numerals' own height so a rolling digit never shows above or below the number |

States: selected is `bg4` fill with a `text1` label; disabled is `bg3` fill with a `text4` label.

## Icons

Material Icons, outlined style (`Icons.Outlined.*`), plus the app's own vector drawables: the launcher-shortcut glyphs, the watch's glyphs, and the status-bar icon, which is the launcher gauge in one colour. Keep new icons outlined, on a 24 dp grid, in the text colour of what they sit next to.

**The mark** is the rev gauge itself: a thick volt arc sweeping round to a short red redline, on a dark gradient. Don't redraw it or recolour it with another accent. The wordmark is type: TWISTGRIP in Archivo, with TWIST in `text1` and GRIP in the accent.

## Writing

**Voice.** Plain, short and concrete, written to a rider. Say what the screen does and the one fact that matters. The app speaks to "you" and "your bike".

**Controls say what happens.** Button labels are verbs for the result: "Share this ride", "Walk there", "Not now". Never promise more than the button does. A held action says so: "Hold to leave cockpit", then "Keep holding".

**Status is a dot plus words:** "Connected", "Looking for bike", "REC", "LIVE", "DEMO", "Left indicator on · 25 s".

**Casing.** Sentence case for prose, titles and buttons. Data labels are written in sentence case and set in uppercase by the `label` style: "THIS RIDE", "RANGE", "KM/H". Automation event names are SCREAMING_SNAKE: `BIKE_CONNECTED`, `RIDE_ENDED`.

**Numbers and units.** Metric throughout: km/h, km, %, V, °C, km/l or L/100 km (the rider picks), litres and ₹. Thousands take a comma ("12,000 rpm"). A missing value is "--". Times of day are 12-hour ("synced at 6:24 PM") unless the rider turns on 24-hour time; build them with `Clock`, never a fixed `HH:mm`. Durations, CSV exports and logs keep their own formats.

**Errors** say what happened and what to do next, in one line: "No bike found. Turn the key to ON, keep the phone close and try again."

**No emoji**, anywhere: app, site, store listing, notifications.

**Privacy and independence** are stated flatly: "Your rides stay on this phone. No account, no ads, no tracking." Public pages carry the line that Twistgrip is not made by or affiliated with TVS Motor Company.

## Building a new screen

1. Wrap previews in `PitwallTheme`, and read colours and type through `Pitwall.colors` and `Pitwall.type`.
2. Start on `bg0` with `text1`. Check it in both Night and Sunlight.
3. Put a `label` over every number; set numbers in `numM` or `numL`.
4. One accent thing per view. Warnings use `warn` or `danger` with a word.
5. Every control at least 44 dp; anything used on the move, 56 dp.
6. Say what the bike doesn't send.
7. Look at it on a phone-sized screen before calling it done: nothing cut off, nothing overlapping, at the largest system font size too.

Larger changes start as a mockup. Put the boards in `design/mockups/<yyyy-mm-topic>/` and link them from the issue before building.
