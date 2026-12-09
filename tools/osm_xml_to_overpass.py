#!/usr/bin/env python3
"""Convert an OSM API 0.6 `map?bbox=` XML download into the Overpass JSON (`out tags geom`) that
the app's OverpassParser reads, keeping only ski features: `piste:type` ways and relations,
`aerialway` ways and `landuse=winter_sports` outlines. Tags and coordinates are copied unchanged.

Usage: osm_xml_to_overpass.py map.xml out.json "2026-12-09T00:00:00Z"
Data © OpenStreetMap contributors, ODbL 1.0.
"""
import json, sys
import xml.etree.ElementTree as ET

src, dst, downloaded = sys.argv[1], sys.argv[2], sys.argv[3]
root = ET.parse(src).getroot()
nodes = {n.get("id"): (float(n.get("lat")), float(n.get("lon"))) for n in root.iter("node")}
ways = {w.get("id"): w for w in root.iter("way")}

def tags(e):
    return {t.get("k"): t.get("v") for t in e.findall("tag")}

def geom(w):
    return [{"lat": nodes[nd.get("ref")][0], "lon": nodes[nd.get("ref")][1]} for nd in w.findall("nd") if nd.get("ref") in nodes]

def wanted(t):
    return "piste:type" in t or "aerialway" in t or t.get("landuse") == "winter_sports"

elements = []
for w in root.iter("way"):
    t = tags(w)
    if wanted(t):
        elements.append({"type": "way", "id": int(w.get("id")), "version": int(w.get("version")),
                         "timestamp": w.get("timestamp"), "tags": t, "geometry": geom(w)})
for r in root.iter("relation"):
    t = tags(r)
    if wanted(t):
        members = []
        for m in r.findall("member"):
            if m.get("type") == "way" and m.get("ref") in ways:
                members.append({"type": "way", "ref": int(m.get("ref")), "role": m.get("role"), "geometry": geom(ways[m.get("ref")])})
        elements.append({"type": "relation", "id": int(r.get("id")), "version": int(r.get("version")),
                         "timestamp": r.get("timestamp"), "tags": t, "members": members})
elements.sort(key=lambda e: (e["type"], e["id"]))
out = {"version": 0.6, "generator": "tools/osm_xml_to_overpass.py from api.openstreetmap.org/api/0.6/map",
       "copyright": "The data included in this document is from www.openstreetmap.org. The data is made available under ODbL.",
       "osm3s": {"timestamp_osm_base": downloaded}, "elements": elements}
json.dump(out, open(dst, "w"), indent=1, ensure_ascii=False)
print(f"{len(elements)} elements -> {dst}")
