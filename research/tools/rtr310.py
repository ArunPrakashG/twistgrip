"""Minimal TVS Apache RTR 310 BLE telemetry client (personal use).

Usage:
  uv run --with bleak python rtr310.py              # live: connect, keep-alive, print telemetry
  uv run --with bleak python rtr310.py --raw        # also print raw decoded frames
  uv run --with bleak python rtr310.py --watch      # print only bytes that change (map switches/indicators)
  python3 rtr310.py --replay probe2.out             # decode a captured log offline
  uv run --with bleak python rtr310.py --bench [--every 5]   # iOS spike bike checks: acks, gaps, pause with p/r
  uv run --with bleak python rtr310.py --adverts    # log the bike's advert when it changes or stops

On macOS run it from Terminal.app (it needs the Bluetooth permission).
The only frame written is the 5B 4A phone-status / clock frame the official app
sends every 2 s. Nothing else is written.
"""
import asyncio
import datetime
import re
import sys
import time

SVC = "5456534d-5647-5341-5342-454e544f5251"   # ASCII "TVSMVGSASBENTORQ"
RX = "00005354-0000-1000-8000-00805f9b34fb"    # notify (bike -> phone)
TX = "00005352-0000-1000-8000-00805f9b34fb"    # write with response (phone -> bike)
KEY = 0xEA
KEEPALIVE_S = 2.0   # stream stops ~9 s after the last 5B 4A [live]


def xor(frame: bytes) -> bytes:
    """Same function encodes and decodes: XOR bytes 2..len-2, keep header and 0xFF."""
    return bytes(frame[:2]) + bytes(b ^ KEY for b in frame[2:-1]) + b"\xff"


def checksum_ok(f: bytes) -> bool:
    return (sum(f[0:18]) + f[18]) % 256 == 255


def status_frame(now=None) -> bytes:
    """5B 4A: signal/battery, overspeed limit, 12h clock, missed calls, net type, date, call state."""
    n = now or datetime.datetime.now()
    p = [0x5B, 0x4A,
         0x45,              # "<signal 4><battery 5>" digit pair read as hex, as the app does
         120,               # overspeed limit the app sends when the alert is off
         0, 0,
         n.hour % 12 or 12, n.minute, n.second, 0 if n.hour < 12 else 1,
         0,                 # missed calls
         0,                 # network type
         n.day, n.month, n.year % 100,
         0,                 # call state
         0]                 # voice assist
    p += [0] * (19 - len(p))
    p.append(0xFF)
    return bytes(p)


def u(b, i, n=1):
    return int.from_bytes(b[i:i + n], "big")


state = {}


ACCEL_LEVEL = {0: -2, 1: -1, 3: 1, 4: 2, 5: 3, 6: 4}   # Utils.getAccelerationVal; anything else -> 0


def decode(f: bytes):
    if len(f) != 20:
        return
    sid = (f[0], f[1])
    if sid == (0x5A, 0x10):
        state.update(speed_kmh=f[2], odo_km=u(f, 3, 3) / 10, fuel_pct=f[6],
                     avg_speed_raw=f[7], insta_kmpl_raw=f[8],      # app only trusts [8] while moving
                     top_speed=f[9], throttle_pct=f[10], rpm=u(f, 16, 2),
                     zero60_s=None if f[12] == 255 else f[12] / 10, avg_kmpl=f[13],
                     ignition_off=bool(f[11] & 0x80))
    elif sid == (0x5A, 0x11):
        gear = 0 if f[5] in (0, 8) else f[5]
        state.update(side_stand=bool(f[3] & 0x40), brake=bool(f[3] & 0x02), kill_switch_off=bool(f[3] & 0x80),
                     state1_raw=f[3], sensor_faults_raw=f[2],
                     service_due_raw=f[4], cluster_sw=f[7], mil_blink=f[8],
                     gear=gear, battery_v=f[6], engine_temp_c=max(f[13] - 25, 0),
                     indicator={0: None, 1: "right", 2: "left", 3: "hazard"}.get(f[12], f[12]),
                     byte14_raw=f[14],                              # U400 parser says IAT; live values don't fit
                     acc_injection_s=u(f, 15, 2) / 100,             # U400 parser: accumulated fuel-injection time
                     ride_mode=f[17] & 0x0F, backlight=(f[17] >> 4) * 10, mil=f[10] == 32)
    elif sid == (0x5A, 0x12):
        dte = u(f, 3, 2)
        state.update(range_km=None if dte == 0xFFFF else dte, trip_km=u(f, 8, 2) / 10,
                     lean_raw=f[2], wheelie_offset=f[5], accel_level=ACCEL_LEVEL.get(f[6], 0), torque_raw=f[7],
                     trip_time=f"{f[10]}h{f[11]:02d}m", trip_kmpl=f[12],
                     fuel_counter=u(f, 13, 2),                      # app: "trip fuel" /10; increments at idle
                     overspeed_limit=f[15], overspeed_on=bool(f[16] & 1))
    elif sid == (0x5A, 0x5F):
        rear = bool(f[12] & 0x20)
        key = "tpms_rear" if rear else "tpms_front"
        state[key] = dict(mac=f[4:10].hex(":"), batt_v=f[10] / 10, temp_c=f[11] - 40,
                          psi=round((((f[12] & 0x0F) << 8) | f[13]) / 10))
    elif sid == (0x5A, 0x7D):
        state["vin"] = f[2:19].decode("ascii", "replace")
    elif sid == (0x5B, 0x42):
        state["cluster_mac"] = f[7:13][::-1].hex(":")             # matches the GATT System ID


WATCH_SKIP = {(0x5A, 0x10): {10, 16, 17, 18}, (0x5A, 0x11): {18}, (0x5A, 0x12): {18}}
last_frames = {}


def watch(f: bytes):
    """Print only the bytes that changed since the last frame of the same id (for mapping switches)."""
    sid = (f[0], f[1])
    if sid not in WATCH_SKIP:
        return
    prev = last_frames.get(sid)
    last_frames[sid] = f
    if prev is None:
        print(time.strftime("%H:%M:%S"), f"{f[0]:02X} {f[1]:02X} first", f.hex(" "), flush=True)
        return
    diffs = [f"[{i}] {prev[i]:02x}->{f[i]:02x}" for i in range(2, 19)
             if i not in WATCH_SKIP[sid] and prev[i] != f[i]]
    if diffs:
        print(time.strftime("%H:%M:%S"), f"{f[0]:02X} {f[1]:02X}", "  ".join(diffs), flush=True)


def show():
    keys = ["speed_kmh", "rpm", "gear", "throttle_pct", "fuel_pct", "range_km", "odo_km",
            "engine_temp_c", "battery_v", "ride_mode", "side_stand"]
    print("  ".join(f"{k}={state.get(k)}" for k in keys), flush=True)


def replay(path):
    for line in open(path):
        m = re.search(r"dec=([0-9a-f ]+)$", line)
        if m:
            f = bytes.fromhex(m.group(1))
            decode(f)
    show()
    print({k: v for k, v in state.items() if k != "vin"})


async def live(raw=False, watching=False):
    from bleak import BleakClient, BleakScanner
    dev = await BleakScanner.find_device_by_filter(
        lambda d, a: (a.local_name or "").startswith("TVS") and SVC in a.service_uuids, timeout=20)
    if not dev:
        print("bike not found (ignition on? official app disconnected?)")
        return
    last = [0.0]

    def on_notify(_, data):
        f = xor(bytes(data))
        if raw:
            print("RX", f.hex(" "), "" if f[1] in (0x7D, 0x42) or checksum_ok(f) else "BAD-CHK", flush=True)
        decode(f)
        if watching:
            watch(f)
            return
        if time.time() - last[0] > 1:
            last[0] = time.time()
            show()

    async with BleakClient(dev, timeout=20) as c:
        print("connected", dev.name, flush=True)
        await c.start_notify(RX, on_notify)
        while c.is_connected:
            await c.write_gatt_char(TX, xor(status_frame()), response=True)
            await asyncio.sleep(KEEPALIVE_S)


def log(msg):
    now = datetime.datetime.now()
    print(now.strftime("%H:%M:%S.") + f"{now.microsecond // 1000:03d}", msg, flush=True)


async def bench(every=KEEPALIVE_S):
    """Bike-side checks for the iOS spike (docs/IOS-SPIKE-PLAN.md, P3/P4/T11 and the deadlock premise).

    Logs every keep-alive write and its ack time, gaps in the stream, the ignition-off event and disconnects.
    Type p + Enter to pause the keep-alives, r + Enter to resume, q + Enter to quit.
    Never prints raw frames (5A 7D is the VIN).
    """
    from bleak import BleakClient, BleakScanner
    dev = await BleakScanner.find_device_by_filter(
        lambda d, a: (a.local_name or "").startswith("TVS") and SVC in a.service_uuids, timeout=20)
    if not dev:
        log("bike not found (official app disconnected? bike out of range?)")
        return
    t = dict(last_frame=None, silent=False, paused=False, quit=False, key_off=False, counts={}, sent=0, acked=0)
    gone = asyncio.Event()

    def on_disconnect(_):
        log("DISCONNECTED")
        gone.set()

    def on_notify(_, data):
        f = xor(bytes(data))
        now = time.monotonic()
        if t["last_frame"] is None:
            log("first frame")
        elif t["silent"]:
            log(f"stream RESUMED after {now - t['last_frame']:.1f} s")
        t["silent"] = False
        t["last_frame"] = now
        t["counts"][f[1]] = t["counts"].get(f[1], 0) + 1
        if f[:2] == b"\x5a\x10":
            off = bool(f[11] & 0x80)
            if off and not t["key_off"]:
                log("ignition-off event (5A 10[11] = 0x80)")
            if not off and t["key_off"] and u(f, 16, 2) > 0:
                log("engine running")
            t["key_off"] = off or (t["key_off"] and u(f, 16, 2) == 0)

    def on_stdin():
        cmd = sys.stdin.readline().strip().lower()
        if cmd == "p":
            t["paused"] = True
            log("keep-alives PAUSED")
        elif cmd == "r":
            t["paused"] = False
            log("keep-alives RESUMED")
        elif cmd == "q":
            t["quit"] = True
            gone.set()

    async def watch_silence():
        while not gone.is_set():
            await asyncio.sleep(0.5)
            if t["last_frame"] and not t["silent"] and time.monotonic() - t["last_frame"] > 3:
                t["silent"] = True
                log("stream SILENT (no frame for 3 s)")

    async def summary():
        while not gone.is_set():
            await asyncio.sleep(10)
            c = " ".join(f"{k:02X}:{v}" for k, v in sorted(t["counts"].items())) or "none"
            log(f"10 s: frames {c}, keep-alives {t['sent']} sent / {t['acked']} acked")
            t["counts"].clear()

    async with BleakClient(dev, timeout=20, disconnected_callback=on_disconnect) as c:
        log(f"connected, keep-alive every {every:g} s. p = pause, r = resume, q = quit")
        asyncio.get_running_loop().add_reader(sys.stdin, on_stdin)
        await c.start_notify(RX, on_notify)
        tasks = [asyncio.create_task(watch_silence()), asyncio.create_task(summary())]
        while c.is_connected and not gone.is_set():
            if not t["paused"]:
                sent = time.monotonic()
                t["sent"] += 1
                try:
                    await asyncio.wait_for(c.write_gatt_char(TX, xor(status_frame()), response=True), timeout=5)
                    t["acked"] += 1
                    ms = (time.monotonic() - sent) * 1000
                    # Every ack while the stream is quiet: that is check P4.
                    if t["silent"] or t["last_frame"] is None:
                        log(f"ka ACKED in {ms:.0f} ms (stream quiet)")
                except asyncio.TimeoutError:
                    log("ka NO ACK within 5 s")
                except Exception as e:  # bleak raises its own types per platform
                    log(f"ka write FAILED: {e}")
            try:
                await asyncio.wait_for(gone.wait(), timeout=every)
            except asyncio.TimeoutError:
                pass
        for task in tasks:
            task.cancel()


async def adverts():
    """Log the bike's advert whenever it changes, and when it stops (check P3: does it change with the ignition?)."""
    from bleak import BleakScanner
    seen = dict(sig=None, at=None, count=0, rssi=None, missing=False)

    def on_advert(d, a):
        if not (a.local_name or d.name or "").startswith("TVS"):
            return
        sig = (a.local_name, tuple(sorted(a.service_uuids)), tuple(sorted((k, v.hex()) for k, v in a.manufacturer_data.items())),
               tuple(sorted((k, v.hex()) for k, v in a.service_data.items())), a.tx_power)
        if seen["missing"]:
            log(f"advert BACK after {time.monotonic() - seen['at']:.0f} s")
            seen["missing"] = False
        if sig != seen["sig"]:
            log(f"advert CHANGED: name={sig[0]} uuids={list(sig[1])} mfr={dict(sig[2])} svc={dict(sig[3])} tx={sig[4]}")
            seen["sig"] = sig
        seen.update(at=time.monotonic(), count=seen["count"] + 1, rssi=a.rssi)

    async with BleakScanner(on_advert):
        log("watching adverts from TVS devices. Ctrl+C to stop")
        while True:
            await asyncio.sleep(10)
            if seen["at"] and not seen["missing"] and time.monotonic() - seen["at"] > 10:
                seen["missing"] = True
                log("advert MISSING for 10 s")
            elif not seen["missing"]:
                log(f"10 s: {seen['count']} adverts, rssi {seen['rssi']}")
            seen["count"] = 0


if __name__ == "__main__":
    if "--replay" in sys.argv:
        replay(sys.argv[sys.argv.index("--replay") + 1])
    elif "--bench" in sys.argv:
        every = float(sys.argv[sys.argv.index("--every") + 1]) if "--every" in sys.argv else KEEPALIVE_S
        asyncio.run(bench(every))
    elif "--adverts" in sys.argv:
        try:
            asyncio.run(adverts())
        except KeyboardInterrupt:
            pass
    else:
        asyncio.run(live(raw="--raw" in sys.argv, watching="--watch" in sys.argv))
