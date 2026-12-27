"""从 Natural Earth 1:10m Populated Places 提取总览用的城市地名。"""
import json
import math
import sys
from pathlib import Path

import shapefile

root = Path(__file__).resolve().parents[1]
archive = Path(sys.argv[1]) if len(sys.argv) > 1 else root.parent / "yingjian-core/target/natural-earth/10m_populated_places.zip"
labels = []
with shapefile.Reader(str(archive)) as places:
    for row in places.iterRecords(fields=["NAME_ZH", "LATITUDE", "LONGITUDE", "MIN_ZOOM"]):
        if not row["NAME_ZH"] or row["MIN_ZOOM"] > 5.5:
            continue
        y = math.asinh(math.tan(math.radians(row["LATITUDE"]))) / math.pi
        labels.append(dict(name=row["NAME_ZH"], x=round((row["LONGITUDE"] + 180) / 360 * 65536),
                           y=round((1 - y) * 32768), zoom=row["MIN_ZOOM"]))
labels.sort(key=lambda item: item["zoom"])
path = root / "app/src/main/assets/maps/labels.json"
path.parent.mkdir(parents=True, exist_ok=True)
path.write_text(json.dumps(labels, ensure_ascii=False, separators=(",", ":")) + "\n")
