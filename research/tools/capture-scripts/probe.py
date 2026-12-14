import asyncio, time, sys
from bleak import BleakScanner, BleakClient
SVC="5456534d-5647-5341-5342-454e544f5251"
async def main():
    dev = await BleakScanner.find_device_by_filter(lambda d,a: (a.local_name or "").startswith("TVSRTR") or SVC in a.service_uuids, timeout=20)
    if not dev: print("bike not found"); return
    print("found", dev.address, dev.name, flush=True)
    t0=time.time()
    def cb(ch, data):
        print(f"{time.time()-t0:7.2f} NOTIFY {ch.uuid[4:8]} len={len(data)} {data.hex(' ')}", flush=True)
    async with BleakClient(dev, timeout=20) as c:
        print("connected mtu=", c.mtu_size, flush=True)
        for s in c.services:
            print("SVC", s.uuid, flush=True)
            for ch in s.characteristics:
                print("  CHR", ch.uuid, ch.properties, flush=True)
                for d in ch.descriptors: print("    DESC", d.uuid)
        for s in c.services:
            for ch in s.characteristics:
                if "read" in ch.properties:
                    try: v=await c.read_gatt_char(ch); print("READ", ch.uuid, v.hex(' '), repr(bytes(v)), flush=True)
                    except Exception as e: print("READ ERR", ch.uuid, e)
        for s in c.services:
            for ch in s.characteristics:
                if "notify" in ch.properties or "indicate" in ch.properties:
                    try: await c.start_notify(ch, cb); print("subscribed", ch.uuid, flush=True)
                    except Exception as e: print("SUB ERR", ch.uuid, e)
        await asyncio.sleep(40)
    print("done")
asyncio.run(main())
