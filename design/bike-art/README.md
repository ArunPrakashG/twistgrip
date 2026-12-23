# The bike drawing

The Apache RTR 310, side on, as 219 flat panels in a 360 × 214 drawing. Both apps draw it: the Garage and Your bike on Android, the Garage and the first run on iPhone.

| File | What it is |
|---|---|
| `rtr310.mjs` | The source: every panel as a list of points, read off side-on photos of the bike |
| `fairing.mjs` | The RR 310's fairing, laid over the same bike. An impression by eye, not drawn over a photo |
| `build.mjs` | Writes `BikeArtData.kt`, `BikeArtData.swift` and the two SVGs |
| `rtr310.svg`, `rr310.svg` | The result, in its own colours, to look at |
| `in-the-app.png` | The Garage with the demo bike, with low fuel, and as an RR 310 |

After a change:

```bash
node design/bike-art/build.mjs
```

The apps differ from the SVGs in three ways:

- The tank is glass with the fuel level in it, so its painted faces and the stripes on them are left out.
- The details in lime (wheel stripes, spring, clutch cover, belly pan) take the rider's accent.
- The tail light is grey. Red only ever means a warning.

There are no TVS names, logos or badges on it, and no number plate. Keep it that way.
