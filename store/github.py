"""Pictures for the GitHub page: the README banner, its screens, and the repository's link preview.

    uv run python store/github.py <raw dir> <out dir>

<raw dir> holds the same emulator captures as shots.py, plus `insights` (cropped the same way) and
`watch` (a 454x454 Wear OS capture). Writes <out>/github/banner.png, social.png and screen-*.png.
social.png is the one to upload in the repository's settings, under Social preview.
"""
import subprocess, sys

import shots
from shots import DISPLAY, MONO, T1, T2, VOLT, backdrop, img, nid, phone, render, store_shot, text, tile

SCREENS = [
    ("cockpit", "Live cockpit", ["Readable", "at a glance."], ["Big speed and gear, shift lights", "that build to the redline."]),
    ("replay", "Ride replay", ["Relive it,", "second by second."], ["Speed, gear and revs", "at every point of the route."]),
    ("insights", "Insights", ["See how", "you ride."], ["A score for how smoothly you ride,", "and one thing to work on."]),
    ("fuel", "Fuel", ["What every ride", "really costs."], ["Litres burned and money spent,", "from your own fill-ups."]),
]

def watch(x, y, d):
    c, r = nid("w"), d / 2
    return f'''<circle cx="{x+r}" cy="{y+r}" r="{r}" fill="#15171B" stroke="#454952" stroke-width="2"/>
<clipPath id="{c}"><circle cx="{x+r}" cy="{y+r}" r="{r*0.93:.1f}"/></clipPath>
<image href="{img('watch')}" x="{x+r*0.07:.1f}" y="{y+r*0.07:.1f}" width="{d*0.93:.1f}" height="{d*0.93:.1f}" clip-path="url(#{c})"/>'''

def hero(path, W, H, scale=1):
    """The name on the left, the app on the right, drawn on a 1280-wide canvas."""
    top = H / 2 - 180
    b = backdrop(W, H, 0.74, 0.55, 0.55)
    b += tile(72, top, 92)
    b += (f'<text x="70" y="{top+178}" font-family="{DISPLAY}" font-weight="900" font-stretch="expanded" font-size="76" letter-spacing="-1.5">'
          f'<tspan fill="{T1}">TWIST</tspan><tspan fill="{VOLT}">GRIP</tspan></text>')
    b += text("Your bike, live on your phone.", 73, top + 240, 36, T1, "start", DISPLAY, 600)
    b += text("Cockpit · ride replay · fuel cost · insights", 73, top + 286, 24, T2, "start", DISPLAY, 500)
    b += text("ANDROID · IPHONE · WEAR OS", 73, top + 346, 17, VOLT, "start", MONO, 600, 2.4)
    b += phone("insights", 1010, H * 0.17, 228, rot=8)
    b += phone("cockpit", 770, H * 0.09, 248, rot=-4)
    b += watch(690, H - 236, 190)
    render(path, int(W * scale), int(H * scale), f'<g transform="scale({scale})">{b}</g>')

if __name__ == "__main__":
    shots.RAW, out = sys.argv[1], sys.argv[2] + "/github"
    hero(f"{out}/banner.png", 1280, 540, 1.5)
    hero(f"{out}/social.png", 1280, 640)
    for stem, kicker, lines, sub in SCREENS:
        path = f"{out}/screen-{stem}.png"
        store_shot(path, 1080, 1920, stem, [stem], kicker, lines, sub)
        subprocess.run(["magick", path, "-resize", "720x", path], check=True)
