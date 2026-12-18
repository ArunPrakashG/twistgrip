"""App Store images for the iPhone app, from iOS simulator captures.

    uv run python store/appstore.py <iphone dir> <duo dir> <out dir>

<iphone dir> holds full-screen captures from an iPhone 18 Pro simulator (1206x2622) and <duo dir>
the same screens from the iPhone Duo's outer display (1398x2034), named garage, cockpit, ride,
logbook, insights, records, fuel, health, alerts and settings. Capture them from a Debug build:

    xcrun simctl launch <udid> com.arunprakashg.twistgrip -uiPreview -previewAsReal \\
        -fuelPrice 103.10 -riderName RAJ [-openCockpit | -tab logbook -openFirstRide | ...]

with the status bar set to 9:41 (`xcrun simctl status_bar <udid> override ...`); the Duo needs
`--display=1` on `simctl io screenshot`. Writes <out>/iphone-*.png (1206x2622), <out>/duo-*.png
(2007x2853), <out>/header.png (3840x1646) and <out>/search.png (1920x1280). The look and the
helpers are shared with shots.py, which makes the Play images from Android captures.
"""
import os, sys

import shots
from shots import VOLT, T1, T2, DISPLAY, MONO, backdrop, esc, fit, nid, render, text, tile

BG = shots.BG

# (stem, captures, kicker, headline lines (second in volt), sub lines). The first three show in
# search results when there is no search results image, so they carry the most.
SHOTS = [
    ("01-live", ["garage", "cockpit"], "Twistgrip", ["Your bike,", "live."],
     ["Speed, revs, gear, fuel and battery,", "straight from the bike over Bluetooth."]),
    ("02-cockpit", ["cockpit"], "Live cockpit", ["Readable", "at a glance."],
     ["Big speed and gear, shift lights", "that build to the redline."]),
    ("03-ride", ["ride"], "Ride log", ["Every ride,", "drawn."],
     ["Each ride records its route,", "then replays second by second."]),
    ("04-logbook", ["logbook"], "Logbook", ["Your month", "in one look."],
     ["Distance, saddle time", "and top speed, day by day."]),
    ("05-fuel", ["fuel"], "Fuel", ["What every ride", "really costs."],
     ["Litres burned and money spent,", "from your own fill-ups."]),
    ("06-health", ["health"], "Bike health", ["Check it", "before you ride."],
     ["Battery, engine light and sensors,", "as the cluster reports them."]),
    ("07-insights", ["insights"], "Insights", ["See how", "you ride."],
     ["Where the revs sit and how you shift,", "from the bike's own numbers."]),
    ("08-records", ["records"], "Records", ["Your bests,", "on record."],
     ["Top speed, longest ride and streaks,", "and when you set them."]),
    ("09-alerts", ["alerts"], "Alerts", ["Told when", "it matters."],
     ["Indicator left on, low fuel, fault lights,", "with a notification on the real bike."]),
    ("10-settings", ["settings"], "Settings", ["Make it", "yours."],
     ["Your name under WELCOME on the cluster,", "Night or Sunlight colours."]),
]

def use(raw):
    """Point the shared image loader at one device's captures."""
    shots.RAW = raw
    shots._cache.clear()

def device(cap, x, y, w, ar, rot=0, island=False):
    """A phone body w wide around a capture of aspect ar (height / width), whole and uncut."""
    bez = w * 0.03
    sw = w - 2 * bez
    sh = sw * ar
    bh = sh + 2 * bez
    r = w * 0.11
    cid, fid = nid("c"), nid("f")
    cx, cy = x + w / 2, y + bh / 2
    isl = ""
    if island:
        iw, ih = sw * 0.29, sw * 0.085
        isl = f'<rect x="{x + bez + (sw - iw) / 2:.1f}" y="{y + bez + sw * 0.03:.1f}" width="{iw:.1f}" height="{ih:.1f}" rx="{ih / 2:.1f}" fill="#000"/>'
    return f'''<g transform="rotate({rot} {cx:.1f} {cy:.1f})">
<filter id="{fid}" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="{w*0.045:.1f}"/></filter>
<rect x="{x+w*0.02:.1f}" y="{y+w*0.06:.1f}" width="{w:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#000" opacity="0.75" filter="url(#{fid})"/>
<defs><clipPath id="{cid}"><rect x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" rx="{r-bez:.1f}"/></clipPath></defs>
<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#15171B" stroke="#454952" stroke-width="{max(2, w*0.005):.1f}"/>
<image href="{shots.img(cap)}" x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" clip-path="url(#{cid})" preserveAspectRatio="xMidYMin slice"/>
{isl}<rect x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" rx="{r-bez:.1f}" fill="none" stroke="#FFFFFF" stroke-opacity="0.07" stroke-width="2"/>
</g>'''

def headline(W, top, s, kicker, lines, sub, scale=1.0):
    """Kicker, two-line headline (second in volt) and sub lines, centred. Returns svg and the y below."""
    b = text(kicker.upper(), W / 2, top, 26 * s, VOLT, "middle", MONO, 600, 26 * s * 0.16)
    size = fit(lines, 104 * s * scale, W * 0.84)
    y = top + 30 * s + size
    b += text(lines[0], W / 2, y, size, T1, "middle", DISPLAY, 900, -size * 0.02, "expanded")
    y += size * 1.04
    b += text(lines[1], W / 2, y, size, VOLT, "middle", DISPLAY, 900, -size * 0.02, "expanded")
    y += 40 * s
    for line in sub:
        y += 44 * s * scale
        b += text(line, W / 2, y, 36 * s * scale, T2, "middle", DISPLAY, 500)
    return b, y

def iphone_shot(path, caps, kicker, lines, sub):
    """1206x2622: headline on top, the phone running off the bottom edge as in the Play set."""
    W, H, ar = 1206, 2622, 2622 / 1206
    s = W / 1080
    b = backdrop(W, H, 0.5, 0.72)
    hb, y = headline(W, H * 0.07, s, kicker, lines, sub)
    b += hb
    py = y + 70 * s
    if len(caps) == 2:
        bw = W * 0.6
        b += device(caps[1], W * 0.39, py + 50 * s, bw, ar, rot=7, island=True)
        b += device(caps[0], W * 0.06, py, bw * 1.02, ar, rot=-5, island=True)
    else:
        bw = W * 0.8
        b += device(caps[0], (W - bw) / 2, py, bw, ar, island=True)
    render(path, W, H, b)

def duo_shot(path, caps, kicker, lines, sub):
    """2007x2853 for iPhone Duo: the outer display's captures, whole phone in view."""
    W, H, ar = 2007, 2853, 2034 / 1398
    s = W / 1080
    b = backdrop(W, H, 0.5, 0.7)
    hb, y = headline(W, H * 0.065, s, kicker, lines, sub, scale=0.85)
    b += hb
    py = y + 60 * s
    room = H - py - 40 * s
    if len(caps) == 2:
        bw = min(W * 0.5, room / (ar * 1.08))
        b += device(caps[1], W * 0.5 - bw * 0.08, py + 40 * s, bw, ar, rot=6)
        b += device(caps[0], W * 0.5 - bw * 0.92, py, bw, ar, rot=-5)
    else:
        bw = min(W * 0.76, room / ar)
        b += device(caps[0], (W - bw) / 2, py, bw, ar)
    render(path, W, H, b)

def wordmark(x, y, size, anchor="start"):
    return (f'<text x="{x:.1f}" y="{y:.1f}" font-family="{DISPLAY}" font-weight="900" font-stretch="expanded" '
            f'font-size="{size:.1f}" letter-spacing="{-size/64:.1f}" text-anchor="{anchor}">'
            f'<tspan fill="{T1}">TWIST</tspan><tspan fill="{VOLT}">GRIP</tspan></text>')

def header(path):
    """3840x1646 product page header. Everything that matters sits in the middle third, so a
    portrait crop keeps the wordmark, the line and the cockpit."""
    W, H, ar = 3840, 1646, 2622 / 1206
    b = backdrop(W, H, 0.5, 0.95, 0.5)
    b += tile(W / 2 - 650, 150, 150)
    b += wordmark(W / 2 - 470, 262, 150)
    b += text("Your bike, live on your phone.", W / 2, 400, 84, T1, "middle", DISPLAY, 700)
    b += text("Cockpit · ride replay · fuel cost · bike health", W / 2, 490, 54, T2, "middle", DISPLAY, 500)
    pw = 520
    row = [("records", -1340, 180, -8), ("ride", -760, 110, -5), ("cockpit", 0, 0, 0),
           ("garage", 760, 110, 5), ("fuel", 1340, 180, 8)]
    for cap, dx, dy, rot in sorted(row, key=lambda r: -abs(r[1])):
        w = pw * (1.0 if dx == 0 else 0.9)
        b += device(cap, W / 2 + dx - w / 2, 600 + dy, w, ar, rot=rot, island=True)
    render(path, W, H, b)

def search(path):
    """1920x1280 search results image: the line on the left, two phones on the right."""
    W, H, ar = 1920, 1280, 2622 / 1206
    b = backdrop(W, H, 0.72, 0.6, 0.6)
    b += tile(120, 300, 132)
    b += wordmark(120, 540, 84)
    b += text("Your bike,", 120, 720, 96, T1, "start", DISPLAY, 900, -2, "expanded")
    b += text("live.", 120, 820, 96, VOLT, "start", DISPLAY, 900, -2, "expanded")
    b += text("Speed, revs, gear and fuel from the", 122, 920, 40, T2, "start", DISPLAY, 500)
    b += text("bike's own cluster over Bluetooth.", 122, 972, 40, T2, "start", DISPLAY, 500)
    b += device("ride", 1440, 170, 420, ar, rot=7, island=True)
    b += device("cockpit", 1070, 110, 440, ar, rot=-4, island=True)
    render(path, W, H, b)

if __name__ == "__main__":
    pro, duo, out = sys.argv[1], sys.argv[2], sys.argv[3]
    use(pro)
    for stem, caps, k, lines, sub in SHOTS:
        iphone_shot(f"{out}/iphone-{stem}.png", caps, k, lines, sub)
    header(f"{out}/header.png")
    search(f"{out}/search.png")
    use(duo)
    for stem, caps, k, lines, sub in SHOTS:
        duo_shot(f"{out}/duo-{stem}.png", caps, k, lines, sub)
