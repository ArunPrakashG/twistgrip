"""Store screenshots for Google Play, and the Play feature graphic.

    uv run python store/shots.py <raw dir> <out dir>

<raw dir> holds emulator captures with the status bar, navigation bar and demo banner cropped
off (1080 wide). Writes <out>/play/phone-*.png (1080x1920) and <out>/play/feature-graphic.png
(1024x500), and <out>/og.png (1200x630) for the website's link preview. The App Store images come from iOS captures in appstore.py, which reuses these
helpers. Text is drawn in Archivo and Martian Mono, so point fontconfig at the app's font
files when they aren't installed.
"""
import base64, os, subprocess, sys

D = os.path.dirname(os.path.abspath(__file__))
RAW = OUT = None  # set below, or by store/appstore.py when it imports these helpers

VOLT, RED, T1, T2, T3 = "#D0FA40", "#FC4B44", "#F4F5F8", "#A3A6AE", "#6B6E76"
BG = "#07080B"
DISPLAY, MONO = "Archivo", "Martian Mono"

_cache = {}
def img(name):
    if name not in _cache:
        _cache[name] = "data:image/png;base64," + base64.b64encode(open(f"{RAW}/{name}.png", "rb").read()).decode()
    return _cache[name]

uid = [0]
def nid(p):
    uid[0] += 1
    return f"{p}{uid[0]}"

def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

def backdrop(w, h, gx, gy, gr=0.6):
    l, g, g2 = nid("l"), nid("g"), nid("g")
    step = round(w / 18)
    grid = "".join(f'<path d="M{x},0 V{h}" stroke="#FFFFFF" stroke-opacity="0.03"/>' for x in range(0, w, step)) + \
           "".join(f'<path d="M0,{y} H{w}" stroke="#FFFFFF" stroke-opacity="0.03"/>' for y in range(0, h, step))
    return f'''<defs>
<linearGradient id="{l}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#14161C"/><stop offset="1" stop-color="#040507"/></linearGradient>
<radialGradient id="{g}" cx="{gx}" cy="{gy}" r="{gr}"><stop offset="0" stop-color="{VOLT}" stop-opacity="0.30"/><stop offset="0.45" stop-color="{VOLT}" stop-opacity="0.07"/><stop offset="1" stop-color="{VOLT}" stop-opacity="0"/></radialGradient>
<radialGradient id="{g2}" cx="0.5" cy="0" r="0.7"><stop offset="0" stop-color="#FFFFFF" stop-opacity="0.06"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></radialGradient>
</defs><rect width="{w}" height="{h}" fill="url(#{l})"/>{grid}<rect width="{w}" height="{h}" fill="url(#{g})"/><rect width="{w}" height="{h}" fill="url(#{g2})"/>'''

def phone(shot, x, y, w, rot=0, h=None):
    """A slim dark phone, w wide, with the capture top-aligned on its screen. h defaults to a
    tall body; anything past the canvas edge is simply cut off."""
    bez = w * 0.032
    sw = w - 2 * bez
    bh = h if h else sw * 2.17 + 2 * bez
    sh = bh - 2 * bez
    r = w * 0.12
    cid, fid = nid("c"), nid("f")
    cx, cy = x + w / 2, y + bh / 2
    return f'''<g transform="rotate({rot} {cx:.1f} {cy:.1f})">
<filter id="{fid}" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="{w*0.045:.1f}"/></filter>
<rect x="{x+w*0.02:.1f}" y="{y+w*0.06:.1f}" width="{w:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#000" opacity="0.75" filter="url(#{fid})"/>
<defs><clipPath id="{cid}"><rect x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" rx="{r-bez:.1f}"/></clipPath></defs>
<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#15171B" stroke="#454952" stroke-width="{max(2, w*0.005):.1f}"/>
<rect x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" fill="{BG}" clip-path="url(#{cid})"/>
<image href="{img(shot)}" x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" clip-path="url(#{cid})" preserveAspectRatio="xMidYMin meet"/>
<rect x="{x+bez:.1f}" y="{y+bez:.1f}" width="{sw:.1f}" height="{sh:.1f}" rx="{r-bez:.1f}" fill="none" stroke="#FFFFFF" stroke-opacity="0.07" stroke-width="2"/>
</g>'''

def text(s, x, y, size, color=T2, anchor="middle", family=DISPLAY, weight=400, spacing=0, stretch="normal"):
    return (f'<text xml:space="preserve" x="{x:.1f}" y="{y:.1f}" font-family="{family}" font-weight="{weight}" font-stretch="{stretch}" '
            f'font-size="{size:.1f}" fill="{color}" letter-spacing="{spacing:.1f}" text-anchor="{anchor}">{esc(s)}</text>')

def fit(lines, size, width, per_char=0.6):
    """Shrink the headline until its longest line fits the width."""
    longest = max(len(l) for l in lines)
    return min(size, width / (longest * per_char))

def tile(x, y, size):
    """The launcher icon as a rounded tile."""
    cid, pref = nid("t"), nid("i")
    icon = open(f"{D}/icon.svg").read()
    defs = icon[icon.index("<defs>"):icon.index("</defs>") + 7]
    body = icon[icon.index("</defs>") + 7:icon.rindex("</svg>")]
    defs = defs.replace('id="glow"', f'id="{pref}glow"').replace('id="bg"', f'id="{pref}bg"')
    body = body.replace("url(#glow)", f"url(#{pref}glow)").replace("url(#bg)", f"url(#{pref}bg)")
    return f'''<defs><clipPath id="{cid}"><rect x="{x}" y="{y}" width="{size}" height="{size}" rx="{size*0.23:.1f}"/></clipPath></defs>
<g clip-path="url(#{cid})"><g transform="translate({x},{y}) scale({size/108:.4f})">{defs}{body}</g></g>
<rect x="{x}" y="{y}" width="{size}" height="{size}" rx="{size*0.23:.1f}" fill="none" stroke="#FFFFFF" stroke-opacity="0.1" stroke-width="2"/>'''

def render(path, w, h, body):
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{body}</svg>'
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path + ".svg", "w").write(svg)
    subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h), "-o", path, path + ".svg"], check=True)
    # Both stores want opaque images: flatten onto the dark ground.
    subprocess.run(["magick", path, "-background", BG, "-alpha", "remove", "-alpha", "off", path], check=True)
    os.remove(path + ".svg")
    print(path)

# (stem, captures, kicker, headline lines (second in volt), sub lines)
SHOTS = [
    ("01-live", ["garage", "cockpit"], "Twistgrip", ["Your bike,", "live."],
     ["Speed, revs, gear, fuel and battery,", "straight from the bike over Bluetooth."]),
    ("02-cockpit", ["cockpit"], "Live cockpit", ["Readable", "at a glance."],
     ["Big speed and gear, shift lights", "that build to the redline."]),
    ("03-rides", ["ride"], "Ride log", ["Every ride,", "drawn."],
     ["Rides record themselves", "when the engine starts."]),
    ("04-replay", ["replay"], "Ride replay", ["Relive it,", "second by second."],
     ["Speed, gear and revs", "at every point of the route."]),
    ("05-logbook", ["logbook"], "Logbook", ["Your month", "in one look."],
     ["Distance day by day,", "fill-ups and your records."]),
    ("06-fuel", ["fuel"], "Fuel", ["What every ride", "really costs."],
     ["Litres burned and money spent,", "from your own fill-ups."]),
    ("07-health", ["health"], "Bike health", ["Check it", "before you ride."],
     ["Battery, engine light and service,", "as the cluster reports them."]),
]

def store_shot(path, W, H, stem, caps, kicker, lines, sub):
    s = W / 1080
    top = H * 0.07
    b = backdrop(W, H, 0.5, 0.72)
    b += text(kicker.upper(), W / 2, top, 26 * s, VOLT, "middle", MONO, 600, 26 * s * 0.16)
    size = fit(lines, 104 * s, W * 0.82)
    y = top + 30 * s + size
    b += text(lines[0], W / 2, y, size, T1, "middle", DISPLAY, 900, -size * 0.02, "expanded")
    y += size * 1.04
    b += text(lines[1], W / 2, y, size, VOLT, "middle", DISPLAY, 900, -size * 0.02, "expanded")
    y += 40 * s
    for line in sub:
        y += 44 * s
        b += text(line, W / 2, y, 36 * s, T2, "middle", DISPLAY, 500)
    py = y + 70 * s
    if len(caps) == 2:
        bw = W * 0.6
        b += phone(caps[1], W * 0.39, py + 50 * s, bw, rot=7, h=H)
        b += phone(caps[0], W * 0.06, py, bw * 1.02, rot=-5, h=H)
    else:
        bw = W * 0.8
        b += phone(caps[0], (W - bw) / 2, py, bw)
    render(path, W, H, b)

def feature_graphic(path):
    W, H = 1024, 500
    render(path, W, H, feature(W, H))

def og_image(path):
    """The feature graphic at the 1200x630 the website's link preview uses."""
    W, H = 1024, 538
    render(path, 1200, 630, f'<g transform="scale({1200 / W})">{feature(W, H, 18)}</g>')

def feature(W, H, dy=0):
    b = backdrop(W, H, 0.74, 0.55, 0.55) + f'<g transform="translate(0 {dy})">'
    b += tile(64, 92, 92)
    b += f'<text x="64" y="262" font-family="{DISPLAY}" font-weight="900" font-stretch="expanded" font-size="64" letter-spacing="-1"><tspan fill="{T1}">TWIST</tspan><tspan fill="{VOLT}">GRIP</tspan></text>'
    b += text("Your bike, live on your phone.", 66, 330, 32, T1, "start", DISPLAY, 600)
    b += text("Cockpit · ride replay · fuel cost · bike health", 66, 374, 22, T2, "start")
    b += phone("ride", 835, 80, 200, rot=9)
    b += phone("cockpit", 660, 46, 215, rot=-4)
    return b + "</g>"

if __name__ == "__main__":
    RAW, OUT = sys.argv[1], sys.argv[2]
    for stem, caps, k, lines, sub in SHOTS:
        store_shot(f"{OUT}/play/phone-{stem}.png", 1080, 1920, stem, caps, k, lines, sub)
    feature_graphic(f"{OUT}/play/feature-graphic.png")
    og_image(f"{OUT}/og.png")
