"""Builds app/src/main/assets/places/places.tsv, the offline town list rides are named from.

Source: GeoNames (https://www.geonames.org), CC BY 4.0. Every place of 1,000 people or more in India,
and every place of 15,000 or more elsewhere. Each line: ASCII name, latitude and longitude in
hundred-thousandths of a degree, tab-separated.

    uv run python -I tools/build-places.py <folder with cities1000.txt and cities15000.txt> app/src/main/assets/places/places.tsv

Get the two files from https://download.geonames.org/export/dump/ (cities1000.zip, cities15000.zip).
"""

import sys
from pathlib import Path

INDIA = "IN"


def rows(path: Path):
    with path.open(encoding="utf8") as f:
        for line in f:
            c = line.rstrip("\n").split("\t")
            # 0 id, 1 name, 2 asciiname, 4 lat, 5 lon, 8 country
            yield c[0], c[2] or c[1], float(c[4]), float(c[5]), c[8]


def main(src: str, out: str) -> None:
    src_dir = Path(src)
    seen = set()
    lines = []
    for gid, name, lat, lon, cc in rows(src_dir / "cities1000.txt"):
        if cc == INDIA:
            seen.add(gid)
            lines.append((name, lat, lon))
    for gid, name, lat, lon, cc in rows(src_dir / "cities15000.txt"):
        if cc != INDIA and gid not in seen:
            lines.append((name, lat, lon))
    lines.sort(key=lambda r: (r[1], r[2]))
    with open(out, "w", encoding="utf8", newline="\n") as f:
        for name, lat, lon in lines:
            name = name.replace("\t", " ").strip()
            if name:
                f.write(f"{name}\t{round(lat * 1e5)}\t{round(lon * 1e5)}\n")
    print(f"{len(lines)} places")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
