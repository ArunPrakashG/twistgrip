// Writes the bike drawing for both apps, and two SVGs to look at, from rtr310.mjs and fairing.mjs. Run it after changing the drawing:
//   node design/bike-art/build.mjs
import { writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { fairing } from "./fairing.mjs";
import { axle, parts } from "./rtr310.mjs";

const here = (p) => fileURLToPath(new URL(p, import.meta.url));
const n = (v) => +v.toFixed(1);

/** The source draws the bike left of centre and a touch high. Everything below is in the moved, 360 x 214 drawing. */
const MOVE = [19.5, 0.7];

/** Moves a path into place and turns its arcs into curves, so both apps need only absolute M, L, C and Z. */
function curves(d) {
  const t = d.match(/[A-Za-z]|-?\d*\.?\d+/g), out = [];
  let i = 0, cmd = "", at = [0, 0], start = [0, 0];
  const num = () => +t[i++];
  while (i < t.length) {
    if (/[A-Za-z]/.test(t[i])) cmd = t[i++];
    if (cmd === "Z") { out.push("Z"); at = start; continue; }
    if (cmd === "M" || cmd === "L") { at = [num(), num()]; if (cmd === "M") start = at; out.push(cmd + at.map(n).join(" ")); if (cmd === "M") cmd = "L"; continue; }
    if (cmd === "C") { const p = Array.from({ length: 6 }, num); at = p.slice(4); out.push("C" + p.map(n).join(" ")); continue; }
    if (cmd !== "A" && cmd !== "a") throw new Error(`No ${cmd} in this drawing's paths`);
    const [r, , , large, sweep, x, y] = Array.from({ length: 7 }, num), to = cmd === "a" ? [at[0] + x, at[1] + y] : [x, y];
    const dx = to[0] - at[0], dy = to[1] - at[1], l = Math.hypot(dx, dy), h = Math.sqrt(Math.max(0, r * r - l * l / 4)) * (large === sweep ? -1 : 1);
    const c = [(at[0] + to[0]) / 2 - dy / l * h, (at[1] + to[1]) / 2 + dx / l * h];
    const a0 = Math.atan2(at[1] - c[1], at[0] - c[0]);
    let da = Math.atan2(to[1] - c[1], to[0] - c[0]) - a0;
    if (sweep && da <= 0) da += 2 * Math.PI; else if (!sweep && da >= 0) da -= 2 * Math.PI;
    const N = Math.ceil(Math.abs(da) / (Math.PI / 2) - 1e-6), R = l / 2 > r ? l / 2 : r, k = 4 / 3 * Math.tan(da / N / 4) * R;
    for (let j = 0; j < N; j++) {
      const a = a0 + da * j / N, b = a0 + da * (j + 1) / N, p = [c[0] + R * Math.cos(a), c[1] + R * Math.sin(a)], q = [c[0] + R * Math.cos(b), c[1] + R * Math.sin(b)];
      out.push("C" + [p[0] - k * Math.sin(a), p[1] + k * Math.cos(a), q[0] + k * Math.sin(b), q[1] - k * Math.cos(b), ...q].map(n).join(" "));
    }
    at = to;
  }
  return out.join("").replace(/(-?[\d.]+) (-?[\d.]+)/g, (_, x, y) => `${n(+x + MOVE[0])} ${n(+y + MOVE[1])}`);
}
const placed = parts.map(([group, tone, d]) => [group, tone, curves(d)]);
const floor = n(axle.ground + MOVE[1]);

// Colours for the SVGs only. The apps have their own (BikeArt.kt, BikeArt.swift).
const FILL = { 0: "#0a0a0c", 1: "#17181b", 2: "#26272c", 3: "#3b3d44", 4: "#73767f", 5: "#d4d6db", k: "#1b1c20", k0: "#0b0b0b", r: "#dcff3d", t: "#ff4b3a", b: "#f2f4ff", T1: "#e6ff6b", T2: "#cdf02f", T3: "#b4d61c" };
const EDGE = { 0: "#3a3b41", 1: "#6a6d76", 2: "#85888f", 3: "#9a9da6", 4: "#c9ccd3", 5: "#fff", k: "#7e818a", l: "#8b8e98", s: "#dcff3d", r: "#dcff3d", t: "#ff8a7a", b: "#fff", T1: "#7f9412", T2: "#7f9412", T3: "#7f9412" };
const svg = (file, list) => writeFileSync(here(file), `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 360 214" stroke-width=".4" stroke-linejoin="round" fill-rule="evenodd">
<path fill="#0a0b0d" d="M0 0H360V214H0Z"/>
${list.map(([t, d]) => `<path fill="${FILL[t] ?? "none"}" stroke="${EDGE[t] ?? "none"}"${t === "s" ? ' stroke-width="1.3"' : ""} d="${d}"/>`).join("\n")}
</svg>
`);
svg("rtr310.svg", placed.map(([, t, d]) => [t, d]));
svg("rr310.svg", [...placed.map(([, t, d]) => [t, d]), ...fairing]);

// The apps draw the tank as glass with the fuel in it, so its three painted faces become one outline and the decal goes.
// The outline is the union of T1, T2 and T3. Work it out again if they change.
const TANK = "M207.2 69.8L188.5 54.6L186.8 52.2L184.2 52.3L182.7 52.7L174.2 56.5L168.8 59.2L166.3 62L164 63.2L161.1 65.8L159.2 68.8L157.6 73L155 81.5L154.4 84.3L152.4 87.2L149.2 90.8L164.5 91L167.3 90.5L167.5 93.5L176.2 89.9L179.6 88.7L184.6 87.1L188.7 86.2L191.4 86.1L193.1 86.3L197.5 88.2L206.1 90.8L230.5 85.3L203.6 73.3Z";
const TONES = ["0", "1", "2", "3", "4", "5", "k", "l", "s", "r", "t", "b"];
const painted = (t) => /^T\d$/.test(t);
const art = [];
let tank = -1;
for (const [group, tone, d] of placed) {
  if (painted(tone)) { if (tank < 0) { tank = art.length; art.push({ tone: TONES.indexOf("k"), d: TANK, group }); } continue; }
  if (group === "tank" && (tone === "k0" || tone === "r")) continue;
  const i = TONES.indexOf(String(tone));
  if (i < 0) throw new Error(`No tone ${tone}`);
  art.push({ tone: i, d, group });
}
const box = (...ds) => { const p = ds.flatMap((d) => [...d.matchAll(/(-?[\d.]+) (-?[\d.]+)/g)].map((m) => [+m[1], +m[2]])), x = p.map((q) => q[0]), y = p.map((q) => q[1]); return [Math.min(...x), Math.min(...y), Math.max(...x), Math.max(...y)]; };
const faces = box(...placed.filter(([, t]) => painted(t)).map(([, , d]) => d));
if (box(TANK).some((v, i) => Math.abs(v - faces[i]) > 1.5)) throw new Error(`The tank's outline ${box(TANK)} is not where its faces are, ${faces}`);
const NOTE = "Generated by design/bike-art/build.mjs from the bike drawn in rtr310.mjs. Change those rather than this file.";
const TONE_NOTE = "0 to 5 dark to light, 6 the tank's covers, 7 a line, 8 an accent line, 9 an accent part, 10 the tail light, 11 the headlight.";
// An empty tank's level is the lowest point the parts in front leave in view, and the callout starts on the tank's top edge.
const K = { left: 149.2, top: 52.2, right: 230.5, bottom: 90.5, fuelX: 176, fuelY: 55.7 };

writeFileSync(here("../../apps/android/app/src/main/java/com/arunprakashg/pitwall/ui/garage/BikeArtData.kt"), `// ${NOTE}
package com.arunprakashg.pitwall.ui.garage

internal object BikeArtData {
    /** The line both tyres stand on. */
    const val FLOOR = ${floor}f

    /** Where the tank sits in [PARTS]: the Garage draws its glass and fuel between the parts behind it and in front. */
    const val TANK_INDEX = ${tank}

    /** Per part in [PARTS]: ${TONE_NOTE} */
    val TONES = intArrayOf(${art.map((p) => p.tone).join(", ")})

    /** Every part, far to near, in the drawing's 360 x 214 units. */
    val PARTS = arrayOf(
${art.map((p) => `        "${p.d}", // ${p.group}`).join("\n")}
    )

    /** The RR 310's fairing, drawn over the bike: a tone from the same list, then the part. */
    val FAIRING_TONES = intArrayOf(${fairing.map(([t]) => TONES.indexOf(t)).join(", ")})
    val FAIRING = arrayOf(
${fairing.map(([, d]) => `        "${d}",`).join("\n")}
    )

    const val TANK_LEFT = ${K.left}f
    const val TANK_TOP = ${K.top}f
    const val TANK_RIGHT = ${K.right}f
    /** The lowest point of the tank the parts in front of it leave in view: an empty tank's level. */
    const val TANK_BOTTOM = ${K.bottom}f
    /** On the top of the tank, where the fuel callout starts. */
    const val FUEL_X = ${K.fuelX}f
    const val FUEL_Y = ${K.fuelY}f
}
`);
writeFileSync(here("../../apps/ios/Twistgrip/UI/Garage/BikeArtData.swift"), `import CoreGraphics

// ${NOTE}

enum BikeArtData {
    /// The line both tyres stand on.
    static let floor: CGFloat = ${floor}
    /// Where the tank sits in \`parts\`: its glass and fuel are drawn between the parts behind it and in front.
    static let tankIndex = ${tank}
    /// Per part in \`parts\`: ${TONE_NOTE}
    static let tones: [Int] = [${art.map((p) => p.tone).join(", ")}]
    /// Every part, far to near, in the drawing's 360 x 214 units.
    static let parts: [String] = [
${art.map((p) => `        "${p.d}", // ${p.group}`).join("\n")}
    ]
    static let tankLeft: CGFloat = ${K.left}
    static let tankTop: CGFloat = ${K.top}
    static let tankRight: CGFloat = ${K.right}
    static let tankBottom: CGFloat = ${K.bottom}
}
`);
console.log(`${art.length} parts, the tank is number ${tank}, floor ${floor}`);
