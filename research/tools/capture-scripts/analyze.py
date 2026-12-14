import sys, re, collections
frames=collections.defaultdict(list); times=collections.defaultdict(list)
for line in open(sys.argv[1]):
    m=re.search(r'^\s*([\d.]+) RX raw=.*dec=([0-9a-f ]+)$', line)
    if m: b=bytes.fromhex(m.group(2)); k=f"{b[0]:02x} {b[1]:02x}"; frames[k].append(b); times[k].append(float(m.group(1)))
for k,v in sorted(frames.items()):
    t=times[k]; per=(t[-1]-t[0])/(len(t)-1) if len(t)>1 else 0
    ok=sum(1 for b in v if (sum(b[0:18])+b[18])%256==255)
    print(f"== {k}: n={len(v)} period~{per:.2f}s checksum_ok={ok}/{len(v)} len={set(len(b) for b in v)}")
    for i in range(2,18):
        vals=sorted(set(b[i] for b in v))
        if len(vals)>1 or vals[0]!=0: print(f"   [{i:2}] {' '.join(f'{x:02x}' for x in vals[:12])}{' ...' if len(vals)>12 else ''}")
b=frames['5a 10']; rpm=[(x[16]<<8)|x[17] for x in b]; print("RPM range",min(rpm),max(rpm))
print("odo km", ((b[0][3]<<16)|(b[0][4]<<8)|b[0][5])/10)
