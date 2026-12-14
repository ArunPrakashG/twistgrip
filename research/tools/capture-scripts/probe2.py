# Phase A: passive listen 20 s. Phase B (only with --write): send 5B 4A mobile-data frame every 2 s for 30 s, log notifications.
import asyncio, time, sys, datetime
from bleak import BleakScanner, BleakClient
SVC="5456534d-5647-5341-5342-454e544f5251"; RX="00005354-0000-1000-8000-00805f9b34fb"; TX="00005352-0000-1000-8000-00805f9b34fb"
K=0xEA
def xor(f): return bytes(f[:2]) + bytes(b^K for b in f[2:-1]) + b"\xff"
def mobile_frame():
    n=datetime.datetime.now(); h=n.hour%12 or 12
    p=[0x5B,0x4A,0x45,120,0,0,h,n.minute,n.second,0 if n.hour<12 else 1,0,0,n.day,n.month,n.year%100,0,0]
    p+= [0]*(19-len(p)); p.append(0xFF); return bytes(p)
async def main():
    write="--write" in sys.argv
    dev=await BleakScanner.find_device_by_filter(lambda d,a:(a.local_name or "").startswith("TVSRTR") or SVC in a.service_uuids, timeout=20)
    if not dev: print("bike not found"); return
    t0=time.time()
    def cb(ch,data):
        d=xor(data) if len(data)>=3 else data
        print(f"{time.time()-t0:7.2f} RX raw={data.hex(' ')}  dec={d.hex(' ')}", flush=True)
    async with BleakClient(dev, timeout=20) as c:
        print("connected", dev.name, "mtu", c.mtu_size, flush=True)
        await c.start_notify(RX, cb); print("subscribed; passive 20 s", flush=True)
        await asyncio.sleep(20)
        if write:
            for i in range(15):
                f=mobile_frame(); e=xor(f)
                print(f"{time.time()-t0:7.2f} TX plain={f.hex(' ')} wire={e.hex(' ')}", flush=True)
                await c.write_gatt_char(TX, e, response=True)
                await asyncio.sleep(2)
            await asyncio.sleep(5)
    print("done")
asyncio.run(main())
