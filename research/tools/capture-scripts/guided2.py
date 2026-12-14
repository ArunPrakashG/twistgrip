# Guided capture: keep-alive 5B 4A every 2 s (same frame as approved earlier), speak/print a control to toggle,
# log every decoded frame with MARK lines. Ends with a 40 s no-write phase to see if the stream stops.
import asyncio, time, sys, datetime, subprocess
from bleak import BleakScanner, BleakClient
SVC = "5456534d-5647-5341-5342-454e544f5251"; RX = "00005354-0000-1000-8000-00805f9b34fb"; TX = "00005352-0000-1000-8000-00805f9b34fb"
K = 0xEA
LOG = open(sys.argv[1], "w", buffering=1)

def xor(f): return bytes(f[:2]) + bytes(b ^ K for b in f[2:-1]) + b"\xff"

def mobile_frame():
    n = datetime.datetime.now(); h = n.hour % 12 or 12
    p = [0x5B, 0x4A, 0x45, 120, 0, 0, h, n.minute, n.second, 0 if n.hour < 12 else 1, 0, 0, n.day, n.month, n.year % 100, 0, 0]
    p += [0] * (19 - len(p)); p.append(0xFF); return bytes(p)

# (label, spoken instruction, hold seconds, spoken release)
STEPS = [
    ("baseline", "Baseline. Don't touch anything.", 10, None),
    ("left_ind", "Left indicator ON now. Keep it on.", 15, "Left indicator off."),
    ("right_ind", "Right indicator ON now. Keep it on.", 15, "Right indicator off."),
    ("hazard", "Hazard lights ON now.", 15, "Hazard off."),
    ("front_brake", "Squeeze and hold the front brake.", 12, "Release front brake."),
    ("side_stand_up", "Neutral. Raise the side stand fully and hold it up.", 15, "Side stand back down."),
    ("clutch", "Pull and hold the clutch.", 12, "Release clutch."),
]
RELEASE_S = 5

def say(t):
    print("\n>>> " + t.upper() + "\n", flush=True)
    subprocess.Popen(["say", t])

async def main():
    dev = await BleakScanner.find_device_by_filter(lambda d, a: SVC in a.service_uuids or (a.local_name or "").startswith("TVSRTR"), timeout=25)
    if not dev:
        LOG.write("bike not found\n"); say("Bike not found."); return
    t0 = time.time()
    def mark(s): LOG.write(f"{time.time()-t0:7.2f} MARK {s}\n")
    def cb(_, data):
        LOG.write(f"{time.time()-t0:7.2f} RX dec={xor(bytes(data)).hex(' ')}\n")
    writing = [True]
    async with BleakClient(dev, timeout=20) as c:
        LOG.write(f"connected {dev.name}\n")
        await c.start_notify(RX, cb)
        async def keepalive():
            while c.is_connected:
                if writing[0]:
                    await c.write_gatt_char(TX, xor(mobile_frame()), response=True)
                await asyncio.sleep(2)
        ka = asyncio.create_task(keepalive())
        say("Connected. Starting in five seconds.")
        await asyncio.sleep(5)
        for label, instr, hold, release in STEPS:
            say("Get ready. " + instr.split(".")[0] + ". In five seconds.")
            await asyncio.sleep(5)
            say("Now."); mark(f"{label} start")
            await asyncio.sleep(hold)
            mark(f"{label} end")
            if release:
                say(release)
            await asyncio.sleep(RELEASE_S)
        say("Capture finished. Thank you.")
        ka.cancel()
    LOG.write("done\n")

asyncio.run(main())
