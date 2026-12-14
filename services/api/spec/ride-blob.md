# Ride sample blob, version 1

One ride's samples, as uploaded to `PUT /api/v1/rides/{uuid}/samples`. The phone writes it; the server keeps it encrypted and reads it to score rides. `vectors/ride-1.tgs` is a test vector that every implementation must read as described in its test.

```
"TGS1"           4 bytes, ASCII
raw DEFLATE      RFC 1951 stream with no zlib or gzip wrapper, holding the body below
```

Raw DEFLATE was chosen over zstd because Android and iOS both ship it, so neither app carries a native library for it.

## Body

```
n                varint, the number of samples
13 columns       each exactly n values, in the order below
```

Every value in a column is a varint (LEB128, unsigned):

- `0` means null.
- Otherwise `1 + zigzag(value - previous)`, where `previous` is the last non-null value in this column, starting from 0. `zigzag(d) = (d << 1) ^ (d >> 63)`.

| # | Column | Unit stored |
|---|---|---|
| 1 | Time | ms since the Unix epoch. Never null, strictly increasing |
| 2 | Speed | km/h |
| 3 | Revs | rpm |
| 4 | Throttle | percent |
| 5 | Gear | 0 is neutral |
| 6 | Brake | 0 or 1. Front and rear share one bit on the bike |
| 7 | Fuel | percent |
| 8 | Odometer | metres (km × 1000, rounded) |
| 9 | Latitude | degrees × 10⁷, rounded |
| 10 | Longitude | degrees × 10⁷, rounded |
| 11 | Altitude | decimetres (m × 10, rounded) |
| 12 | Battery | whole volts |
| 13 | Engine temperature | the cluster's raw byte, offset unconfirmed |

Any change to this layout needs a new magic, so old blobs stay readable.
