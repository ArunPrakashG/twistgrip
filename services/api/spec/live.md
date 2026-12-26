# Live group ride frames

`GET /api/v1/live/{session}` upgrades to a WebSocket, with the usual `Authorization: Bearer` header. The caller must be riding in the session (`POST /sessions/{id}/join`). All frames are binary and big-endian. The first byte is the kind. A frame the server can't read closes the socket.

Coordinates go up and never come back down: other riders get a gap in metres, not a position.

## Phone to server

**State `0x02`**, about every 2 s. Newest wins, never resent.

| Bytes | Field |
|---|---|
| 1 | speed, km/h. The server rounds it to 5 before anyone else sees it. |
| 1 | status: 0 moving, 1 stopped, 2 engine off |
| 1 | flags: bit 0 fuel low, bit 7 a fix follows |
| 8 | if bit 7: lat, lon as i32 degrees × 10⁷ |

Send a fix only once the trail queue is empty, because the line assumes positions arrive in order.

**Trail `0x03`**, a point every 100 m. Queued on the phone and resent until acknowledged.

| Bytes | Field |
|---|---|
| 1 | count, 1 to 64. More closes the socket. |
| 12 × count | seq u32 (from 1, increasing), lat i32, lon i32 |

Anything at or below the rider's acknowledged sequence is ignored, so resending is always safe. Send one trail frame at a time and wait for its Ack: another trail frame while the server is holding one back closes the socket.

**Signal `0x04`**, when the rider tells the group something: `kind u8`, `id u32`, `age u16`. Only to a server that has sent a Signals frame on this connection: an older one closes the socket on it.

| Kind | Meaning |
|---|---|
| 0 | take back the signal with this id |
| 1 | needs fuel |
| 2 | wants a break |
| 3 | wait, dropped back |
| 4 | needs help |

The phone picks the id, a new random one for each signal. `age` is how many seconds ago the rider sent it, for one that waited for the connection. A rider has one signal at a time, and a new one replaces it. Kinds 1 to 3 stand for five minutes, kind 4 until it's taken back, the rider leaves or the ride ends. Resend a standing signal after every Welcome: the same id changes nothing, and after a server restart it's what brings the signal back.

**Got `0x05`**: `upto u32`, the number from the last Signals frame. Send it when that number is higher than the last one sent on this connection. It says the phone has the signals, not that the rider has looked.

More than 10 frames in a 2 s tick closes the socket.

## Server to phone

**Welcome `0x10`**, first on every connection: `acked u32`, `you u8`. `acked` is the highest trail point this room has from this rider. Resend everything after it. After a server restart, or once an idle room has been forgotten, it's 0 and the phone resends the whole session's trail, which is what rebuilds the room. The plan's "server epoch" isn't needed: this number says the same thing.

**Ack `0x11`**: `seq u32`, after each trail frame. Once a rider has sent 64 trail points in a tick, the Ack waits for the next tick. That paces a phone catching up after a reconnect.

**Roster `0x12`**, after Welcome and when anyone joins, leaves or changes role: `count u8`, then per rider `short u8`, `role u8` (bit 0 lead, bit 1 sweep), `user 16 bytes`, `name length u8`, `name UTF-8`. Riders the viewer has blocked are left out.

**Room `0x13`**, every 2 s: `count u8`, then 10 bytes per rider:

| Bytes | Field |
|---|---|
| 1 | short id |
| 1 | speed, km/h, rounded to 5 |
| 1 | status: 0 moving, 1 stopped, 2 engine off, 3 no signal (nothing heard for 40 s, or never) |
| 1 | flags: bit 0 fuel low, bit 1 on another road |
| 2 | age of the data, seconds; 65535 means never |
| 4 | gap, metres, i32. Along the ride line and signed from the viewer: positive is ahead. With "on another road" set it's a rough straight-line distance in whole kilometres, at least 1 km, not a measurement along a road. 2147483647 means unknown. |

The plan had one shared frame with phones doing the subtraction. The server works out each viewer's gap instead, because it also has to drop blocked riders per viewer, and it means less about other riders ever reaches a phone.

**Signals `0x15`**, after the first Roster on every connection, even when there are none, and then whenever something in it changes: `upto u32`, `count u8`, then 10 bytes per signal:

| Bytes | Field |
|---|---|
| 1 | short id of the rider who sent it; the viewer's own is included |
| 1 | kind, 1 to 4 |
| 4 | id |
| 2 | age, seconds |
| 1 | how many other phones have it |
| 1 | how many other riders there are |

The last two are 0 for anyone but the sender. Riders the viewer has blocked are left out of the list and of both counts. App versions from before signals ignore this frame and never send Got, so they count as not having it. Signals live in memory with the room and are never written to the database.

**Ended `0x14`**: the ride is over; the server then closes the socket. Reconnecting gets HTTP 409.

## Keeping it alive

The server pings every 25 s, because Cloudflare drops idle sockets at about 100 s. It closes a socket that's sent nothing for 90 s. A second connection from the same rider replaces the first. Reconnect with backoff and jitter, and straight away when the network comes back.
