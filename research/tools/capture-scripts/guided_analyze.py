# For each guided step, list bytes whose value set during the step differs from the baseline value set.
import re, sys, collections
NOISY = {(0x5A, 0x10): {16, 17, 18}, (0x5A, 0x11): {18}, (0x5A, 0x12): {18}, (0x5A, 0x5F): {11, 12, 17, 18}}
frames, marks = [], []
for line in open(sys.argv[1]):
    m = re.match(r"\s*([\d.]+) RX dec=([0-9a-f ]+)$", line)
    if m:
        f = bytes.fromhex(m.group(2))
        if len(f) == 20:
            frames.append((float(m.group(1)), f))
        continue
    m = re.match(r"\s*([\d.]+) MARK (\S+) (start|end)", line)
    if m:
        marks.append((float(m.group(1)), m.group(2), m.group(3)))
win = {}
for t, lab, se in marks:
    win.setdefault(lab, [None, None])[0 if se == "start" else 1] = t

def vals(a, b):
    d = collections.defaultdict(lambda: collections.defaultdict(collections.Counter))
    for t, f in frames:
        if a <= t <= b:
            for i in range(2, 19):
                d[(f[0], f[1])][i][f[i]] += 1
    return d

ba, bb = win["baseline"]
base = vals(ba, bb)
print("baseline frame ids:", {f"{k[0]:02X}{k[1]:02X}": sum(base[k][2].values()) for k in base})
for lab, (a, b) in win.items():
    if lab in ("baseline", "no_keepalive"):
        continue
    d = vals(a + 1.0, b + 1.5)   # allow ~1 s reaction lag
    out = []
    for sid, cols in d.items():
        for i, c in cols.items():
            if i in NOISY.get(sid, ()):
                continue
            bset = set(base.get(sid, {}).get(i, {}))
            new = {v: n for v, n in c.items() if v not in bset}
            if new:
                out.append(f"{sid[0]:02X}{sid[1]:02X}[{i}] base={'/'.join('%02x' % v for v in sorted(bset)) or '-'} now={' '.join('%02x×%d' % (v, n) for v, n in sorted(new.items()))}")
    print(f"{lab:14s}", "; ".join(out) if out else "(no change)")
if "no_keepalive" in win:
    a, b = win["no_keepalive"]
    ts = [t for t, _ in frames]
    print("frames per 5 s after keep-alive stopped:", [sum(1 for t in ts if a + k * 5 <= t < a + (k + 1) * 5) for k in range(int((b - a) // 5) + 1)])
    print("last frame at +%.1f s after stop" % (max(ts) - a))
