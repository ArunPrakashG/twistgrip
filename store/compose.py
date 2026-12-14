"""Compose Play Store and Instagram images from raw emulator captures (SVG -> rsvg-convert)."""
import base64, os, subprocess, sys

D = os.path.dirname(os.path.abspath(__file__))
RAW = sys.argv[1]
OUT = sys.argv[2]
os.makedirs(OUT, exist_ok=True)

VOLT, RED, T1, T2, T3 = "#D0FA40", "#FC4B44", "#F4F5F8", "#A3A6AE", "#6B6E76"
DISPLAY = "Archivo"
MONO = "Martian Mono"

_cache = {}
def img(name):
    if name not in _cache:
        _cache[name] = "data:image/png;base64," + base64.b64encode(open(f"{RAW}/{name}.png", "rb").read()).decode()
    return _cache[name]

GAUGE = open(f"{D}/icon.svg").read()
GAUGE = GAUGE[GAUGE.index("<path"):GAUGE.rindex("</svg>")]  # ticks, arcs, needle, hub on the 108 grid

def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

uid = [0]
def nid(p):
    uid[0] += 1
    return f"{p}{uid[0]}"

def backdrop(w, h, glow_y=0.62, glow_x=0.5):
    g, l = nid("g"), nid("l")
    grid = "".join(f'<path d="M{x},0 V{h}" stroke="#FFFFFF" stroke-opacity="0.025"/>' for x in range(0, w, 60)) + \
           "".join(f'<path d="M0,{y} H{w}" stroke="#FFFFFF" stroke-opacity="0.025"/>' for y in range(0, h, 60))
    return f'''<defs>
<linearGradient id="{l}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#121419"/><stop offset="1" stop-color="#050608"/></linearGradient>
<radialGradient id="{g}" cx="{glow_x}" cy="{glow_y}" r="0.55"><stop offset="0" stop-color="{VOLT}" stop-opacity="0.16"/><stop offset="0.5" stop-color="{VOLT}" stop-opacity="0.04"/><stop offset="1" stop-color="{VOLT}" stop-opacity="0"/></radialGradient>
</defs><rect width="{w}" height="{h}" fill="url(#{l})"/>{grid}<rect width="{w}" height="{h}" fill="url(#{g})"/>'''

def phone(shot, x, y, w, rot=0, land=False, shadow=True):
    """A slim dark phone with the capture as its screen; w is the body width (height for landscape)."""
    sw, sh = (2340, 1080) if land else (1080, 2340)
    bez = w * 0.028
    if land:
        H = w; Wd = H * sw / sh + 0  # body follows the screen's aspect
        sx, sy, swd, shd = bez, bez, Wd - 2 * bez, H - 2 * bez
        swd = shd * sw / sh; Wd = swd + 2 * bez
        bw, bh = Wd, H
    else:
        bw = w; swd = w - 2 * bez; shd = swd * sh / sw; bh = shd + 2 * bez; sx = sy = bez
    r = min(bw, bh) * 0.11
    cid, fid = nid("c"), nid("f")
    cx, cy = x + bw / 2, y + bh / 2
    sh_ = f'''<filter id="{fid}" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="{w*0.05:.1f}"/></filter>
<rect x="{x+w*0.02:.1f}" y="{y+w*0.07:.1f}" width="{bw:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#000" opacity="0.65" filter="url(#{fid})"/>''' if shadow else ""
    return f'''<g transform="rotate({rot} {cx:.1f} {cy:.1f})">{sh_}
<defs><clipPath id="{cid}"><rect x="{x+sx:.1f}" y="{y+sy:.1f}" width="{swd:.1f}" height="{shd:.1f}" rx="{r-bez:.1f}"/></clipPath></defs>
<rect x="{x:.1f}" y="{y:.1f}" width="{bw:.1f}" height="{bh:.1f}" rx="{r:.1f}" fill="#16181C" stroke="#3A3D44" stroke-width="{max(1.5, w*0.004):.1f}"/>
<image href="{img(shot)}" x="{x+sx:.1f}" y="{y+sy:.1f}" width="{swd:.1f}" height="{shd:.1f}" clip-path="url(#{cid})" preserveAspectRatio="xMidYMid slice"/>
<rect x="{x+sx:.1f}" y="{y+sy:.1f}" width="{swd:.1f}" height="{shd:.1f}" rx="{r-bez:.1f}" fill="none" stroke="#FFFFFF" stroke-opacity="0.06" stroke-width="2"/>
</g>''', bw, bh

def headline(parts, x, y, size, anchor="middle", weight=800):
    """parts: list of (text, colour); one line."""
    spans = "".join(f'<tspan fill="{c}">{esc(t)}</tspan>' for t, c in parts)
    return f'<text xml:space="preserve" x="{x}" y="{y}" font-family="{DISPLAY}" font-weight="{weight}" font-size="{size}" letter-spacing="{-size*0.02:.1f}" text-anchor="{anchor}">{spans}</text>'

def text(s, x, y, size, color=T2, anchor="middle", family=DISPLAY, weight=400, spacing=0):
    return f'<text x="{x}" y="{y}" font-family="{family}" font-weight="{weight}" font-size="{size}" fill="{color}" letter-spacing="{spacing}" text-anchor="{anchor}">{esc(s)}</text>'

def kicker(s, x, y, size=26, anchor="middle"):
    return text(s.upper(), x, y, size, VOLT, anchor, MONO, 500, size * 0.12)

def gauge(x, y, size):
    s = size / 108
    return f'<g transform="translate({x},{y}) scale({s:.4f})">{GAUGE}</g>'

def tile(x, y, size):
    """The launcher icon as a rounded tile."""
    cid = nid("t")
    s = size / 108
    icon = open(f"{D}/icon.svg").read()
    defs = icon[icon.index("<defs>"):icon.index("</defs>") + 7]
    body = icon[icon.index("</defs>") + 7:icon.rindex("</svg>")]
    pref = nid("i")
    defs = defs.replace('id="glow"', f'id="{pref}glow"').replace('id="bg"', f'id="{pref}bg"')
    body = body.replace("url(#glow)", f"url(#{pref}glow)").replace("url(#bg)", f"url(#{pref}bg)")
    return f'''<defs><clipPath id="{cid}"><rect x="{x}" y="{y}" width="{size}" height="{size}" rx="{size*0.23:.1f}"/></clipPath></defs>
<g clip-path="url(#{cid})"><g transform="translate({x},{y}) scale({s:.4f})">{defs}{body}</g></g>
<rect x="{x}" y="{y}" width="{size}" height="{size}" rx="{size*0.23:.1f}" fill="none" stroke="#FFFFFF" stroke-opacity="0.08" stroke-width="2"/>'''

def watch(shot, cx, cy, d, rot=0):
    """A round watch on a strap stub, the capture showing through a circle of diameter d."""
    r = d / 2; case = r * 1.13; cid, fid = nid("c"), nid("f")
    strap = f'<rect x="{cx-r*0.62:.1f}" y="{cy-case*1.75:.1f}" width="{r*1.24:.1f}" height="{case*3.5:.1f}" rx="{r*0.2:.1f}" fill="#101215" stroke="#24272C" stroke-width="2"/>'
    return f'''<g transform="rotate({rot} {cx:.1f} {cy:.1f})">
<filter id="{fid}" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="{d*0.05:.1f}"/></filter>
<circle cx="{cx+d*0.02:.1f}" cy="{cy+d*0.07:.1f}" r="{case:.1f}" fill="#000" opacity="0.7" filter="url(#{fid})"/>
{strap}
<circle cx="{cx:.1f}" cy="{cy:.1f}" r="{case:.1f}" fill="#1B1D21" stroke="#4A4E56" stroke-width="{max(1.5, d*0.008):.1f}"/>
<circle cx="{cx:.1f}" cy="{cy:.1f}" r="{r*1.03:.1f}" fill="#000"/>
<rect x="{cx+case*0.96:.1f}" y="{cy-r*0.12:.1f}" width="{r*0.1:.1f}" height="{r*0.24:.1f}" rx="{r*0.03:.1f}" fill="#2A2D33"/>
<defs><clipPath id="{cid}"><circle cx="{cx:.1f}" cy="{cy:.1f}" r="{r:.1f}"/></clipPath></defs>
<image href="{img(shot)}" x="{cx-r:.1f}" y="{cy-r:.1f}" width="{d:.1f}" height="{d:.1f}" clip-path="url(#{cid})"/>
</g>'''

def wordmark(x, y, size, anchor="start"):
    return headline([("TWIST", T1), ("GRIP", VOLT)], x, y, size, anchor, 900)

def render(name, w, h, body):
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{body}</svg>'
    p = f"{OUT}/{name}.svg"
    open(p, "w").write(svg)
    out = f"{OUT}/{name}.png"
    subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h), "-o", out, p], check=True)
    # Play wants no alpha on screenshots and the feature graphic; flatten everything onto the dark ground.
    subprocess.run(["magick", out, "-background", "#07080B", "-alpha", "remove", "-alpha", "off", out], check=True)
    os.remove(p)
    print(out)

# Screens: (file stem, capture, kicker, headline parts, sub)
FEATURES = [
    ("01-cockpit", "cockpit3", "Live cockpit", [("Your bike, ", T1), ("live.", VOLT)], "Speed, revs, gear and shift lights, straight off the bike."),
    ("02-replay", "ride", "Ride replay", [("Every ride, ", T1), ("replayable.", VOLT)], "Route, speed, gear and revs, second by second."),
    ("03-landscape", "land3", "Mounted mode", [("Built for ", T1), ("the bars.", VOLT)], "Turn the phone and the cockpit goes full width."),
    ("04-logbook", "logbook", "Logbook", [("Rides log ", T1), ("themselves.", VOLT)], "Start the engine. The ride is recorded."),
    ("05-insights", "insights", "Insights", [("Know how ", T1), ("you ride.", VOLT)], "Economy by speed, shift points, your best rides."),
    ("06-cluster", "cluster", "Cluster link", [("Your name on ", T1), ("the dash.", VOLT)], "Callers, clock and a welcome on the bike's display."),
    ("07-health", "health", "Bike health", [("Check it ", T1), ("before you ride.", VOLT)], "Battery, faults and engine temperature at a glance."),
    ("08-automations", "automations", "Automations", [("Your phone ", T1), ("reacts.", VOLT)], "Tasker, MacroDroid and Routines get every ride."),
]
EXTRA = {
    "fuel": ("Fuel", [("What every ride ", T1), ("costs.", VOLT)], "Litres burned and rupees spent, from your fill-ups."),
    "findbike": ("Find my bike", [("Parked. ", T1), ("Remembered.", VOLT)], "The spot is saved the moment the key turns off."),
    "alerts": ("Alerts", [("It watches ", T1), ("so you don't.", VOLT)], "Indicator left on, low fuel, key left in."),
}

def play_shot(stem, shot, k, parts, sub):
    W, H = 1080, 1920
    b = backdrop(W, H, 0.7)
    b += kicker(k, W / 2, 150)
    b += headline(parts, W / 2, 250, 84)
    b += text(sub, W / 2, 322, 34, T2)
    if shot.startswith("land"):
        p, bw, bh = phone(shot, 0, 0, 470, land=True)
        x = (W - bw) / 2
        p, bw, bh = phone(shot, x, 480, 470, land=True)
        b += p
        for i, (k2, v) in enumerate([("Shift lights", "Build to the redline, then flash"), ("Gear and speed", "Big enough to read at a glance"), ("Screen stays on", "For as long as you ride")]):
            yy = 1190 + i * 190
            b += f'<rect x="140" y="{yy-70}" width="800" height="130" rx="28" fill="#FFFFFF" fill-opacity="0.04" stroke="#FFFFFF" stroke-opacity="0.07"/>'
            b += f'<circle cx="200" cy="{yy-5}" r="10" fill="{VOLT}"/>'
            b += text(k2.upper(), 240, yy - 18, 26, VOLT, "start", MONO, 500, 3)
            b += text(v, 240, yy + 28, 36, T1, "start", DISPLAY, 600)
    else:
        pw = 700
        p, bw, bh = phone(shot, (W - pw) / 2, 420, pw)
        b += p
    render(f"play/phone-{stem}", W, H, b)

def ig_slide(stem, shot, k, parts, sub, idx, total):
    W, H = 1080, 1350
    b = backdrop(W, H, 0.75)
    b += kicker(k, 80, 130, 24, "start")
    b += headline(parts, 80, 218, 76, "start")
    b += text(sub, 80, 278, 32, T2, "start")
    b += text(f"{idx:02d} / {total:02d}", W - 80, 130, 22, T3, "end", MONO, 500, 2)
    if shot.startswith("land"):
        p, bw, bh = phone(shot, 0, 0, 430, land=True)
        p, bw, bh = phone(shot, (W - bw) / 2, 470, 430, land=True)
        b += p
    else:
        p, bw, bh = phone(shot, 230, 340, 620)
        b += p
    b += f'<rect x="0" y="{H-90}" width="{W}" height="90" fill="#050608"/>'
    b += wordmark(80, H - 32, 34)
    b += text("Independent app · not affiliated with TVS Motor", W - 80, H - 36, 20, T3, "end")
    render(f"instagram/carousel-{idx:02d}-{stem.split('-')[-1]}", W, H, b)

def ig_cover(total):
    W, H = 1080, 1350
    b = backdrop(W, H, 0.55)
    b += tile(80, 90, 120)
    b += wordmark(230, 180, 92)
    b += text("The pit wall in your pocket", 80, 290, 44, T1, "start", DISPLAY, 600)
    b += text("Works with the TVS Apache RTR 310", 80, 345, 30, T2, "start")
    p, _, _ = phone("ride", 600, 470, 400, rot=8)
    b += p
    p, _, _ = phone("cockpit3", 150, 430, 470, rot=-4)
    b += p
    b += f'<rect x="0" y="{H-90}" width="{W}" height="90" fill="#050608"/>'
    b += text("SWIPE FOR THE TOUR  →", 80, H - 36, 24, VOLT, "start", MONO, 500, 3)
    b += text(f"01 / {total:02d}", W - 80, H - 36, 22, T3, "end", MONO, 500, 2)
    render("instagram/carousel-01-cover", W, H, b)

def ig_story():
    W, H = 1080, 1920
    b = backdrop(W, H, 0.55)
    b += tile(W / 2 - 80, 170, 160)
    b += wordmark(W / 2, 470, 120, "middle")
    b += text("The pit wall in your pocket", W / 2, 550, 46, T1, "middle", DISPLAY, 600)
    p, _, _ = phone("ride", 590, 720, 420, rot=9)
    b += p
    p, _, _ = phone("logbook", 70, 740, 420, rot=-9)
    b += p
    p, _, _ = phone("cockpit3", 290, 640, 500)
    b += p
    b += text("Live cockpit · Ride replay · Fuel cost · Automations", W / 2, H - 110, 30, T2, "middle")
    b += text("Independent app · not affiliated with TVS Motor", W / 2, H - 60, 22, T3, "middle")
    render("instagram/story", W, H, b)

def feature_graphic():
    W, H = 1024, 500
    b = backdrop(W, H, 0.5, 0.72)
    b += tile(64, 120, 96)
    b += wordmark(64, 296, 86)
    b += text("The pit wall in your pocket", 66, 356, 34, T1, "start", DISPLAY, 600)
    b += text("Live cockpit · ride replay · fuel cost", 66, 400, 24, T2, "start")
    p, _, _ = phone("ride", 800, 95, 230, rot=10)
    b += p
    p, _, _ = phone("cockpit3", 610, 60, 260, rot=-3)
    b += p
    render("play/feature-graphic", W, H, b)

def play_icon():
    # 512 px, 32-bit with alpha as Play asks; Play rounds the corners itself.
    subprocess.run(["rsvg-convert", "-w", "512", "-h", "512", "-o", f"{OUT}/play/icon-512.png", f"{D}/icon.svg"], check=True)
    subprocess.run(["magick", f"{OUT}/play/icon-512.png", "-alpha", "set", f"PNG32:{OUT}/play/icon-512.png"], check=True)
    print(f"{OUT}/play/icon-512.png")

# Wear OS: Play wants the bare square screen, 1:1 and at least 384 px, with no frame or text.
WEAR = [("wear-01-glow", "app-glow"), ("wear-02-ride", "app-ride"), ("wear-03-parked", "app-parked"), ("wear-04-tile", "tile"), ("wear-05-face", "face-ride")]
FACE = [("wear-01-ride", "face-ride"), ("wear-02-glow", "face-glow"), ("wear-03-parked", "face-parked"), ("wear-04-always-on", "face-aod")]

def wear_shot(name, shot):
    out = f"{OUT}/{name}.png"
    subprocess.run(["magick", f"{RAW}/{shot}.png", "-background", "#000000", "-alpha", "remove", "-alpha", "off", out], check=True)
    print(out)

def face_icon():
    W = 512; b = f'<rect width="{W}" height="{W}" fill="#07080B"/>'
    cid = nid("c")
    b += f'<defs><clipPath id="{cid}"><circle cx="256" cy="256" r="220"/></clipPath></defs>'
    b += f'<image href="{img("face-ride")}" x="36" y="36" width="440" height="440" clip-path="url(#{cid})"/>'
    b += f'<circle cx="256" cy="256" r="221" fill="none" stroke="#3A3D44" stroke-width="3"/>'
    render("watchface/icon-512", W, W, b)
    subprocess.run(["magick", f"{OUT}/watchface/icon-512.png", "-alpha", "set", f"PNG32:{OUT}/watchface/icon-512.png"], check=True)

def face_feature_graphic():
    W, H = 1024, 500
    b = backdrop(W, H, 0.5, 0.72)
    b += wordmark(64, 210, 80)
    b += text("WATCH FACE", 68, 258, 26, VOLT, "start", MONO, 700, 4)
    b += text("Revs, gear and speed round the clock", 66, 330, 27, T1, "start", DISPLAY, 600)
    b += text("Indicators glow at the edge of the dial", 66, 372, 24, T2, "start")
    b += watch("face-parked", 935, 305, 165, rot=8)
    b += watch("face-glow", 760, 250, 250)
    render("watchface/feature-graphic", W, H, b)

if __name__ == "__main__":
    os.makedirs(f"{OUT}/play", exist_ok=True)
    os.makedirs(f"{OUT}/instagram", exist_ok=True)
    only = sys.argv[3] if len(sys.argv) > 3 else ""
    if only in ("", "play"):
        play_icon()
        feature_graphic()
        for f in FEATURES:
            play_shot(*f)
    if only == "wear":
        os.makedirs(f"{OUT}/watchface", exist_ok=True)
        for n, c in WEAR:
            wear_shot(f"play/{n}", c)
        for n, c in FACE:
            wear_shot(f"watchface/{n}", c)
        face_icon()
        face_feature_graphic()
    if only in ("", "ig"):
        slides = [(s, c, k, p, sub) for s, c, k, p, sub in FEATURES[:3]] + \
                 [("fuel", "fuel", *EXTRA["fuel"])] + \
                 [(s, c, k, p, sub) for s, c, k, p, sub in (FEATURES[3], FEATURES[5], FEATURES[7])] + \
                 [("alerts", "alerts", *EXTRA["alerts"])]
        total = len(slides) + 1
        ig_cover(total)
        for i, s in enumerate(slides, start=2):
            ig_slide(*s, i, total)
        ig_story()
