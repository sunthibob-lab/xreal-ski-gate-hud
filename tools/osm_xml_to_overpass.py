#!/usr/bin/env python3
"""Convert an OSM API 0.6 `map?bbox=` XML download into the Overpass JSON (`out tags geom`) that
the app's OverpassParser reads, keeping only ski features: `piste:type` ways and relations,
`aerialway` ways and `landuse=winter_sports` outlines, plus the base-area features that lie inside
(or, for parking, within 60 m of) a winter_sports outline: buildings, parking, woods, and the
nodes for lift pylons/stations, restaurants and the resort itself. Tags and coordinates are copied
unchanged; the same inside-the-ski-area rule is applied again by the app (OverpassParser).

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

import math

def wanted(t):
    return "piste:type" in t or "aerialway" in t or t.get("landuse") == "winter_sports"

def base_feature(t):
    return "building" in t or t.get("amenity") == "parking" or t.get("natural") == "wood" or t.get("landuse") == "forest"

def base_node(t):
    return t.get("aerialway") in ("pylon", "station") or t.get("amenity") in ("restaurant", "cafe", "fast_food") or \
        t.get("leisure") == "sports_centre" or t.get("tourism") == "information"

areas = []
for w in root.iter("way"):
    if tags(w).get("landuse") == "winter_sports":
        areas.append([(nodes[nd.get("ref")]) for nd in w.findall("nd") if nd.get("ref") in nodes])

def inside(p):
    for poly in areas:
        c = False
        for i in range(len(poly)):
            a, b = poly[i], poly[i - 1]
            if (a[0] > p[0]) != (b[0] > p[0]) and p[1] < (b[1] - a[1]) * (p[0] - a[0]) / (b[0] - a[0]) + a[1]:
                c = not c
        if c:
            return True
    return False

def dist_to_area_m(p):
    best = 1e18
    k = math.cos(math.radians(p[0]))
    for poly in areas:
        for a, b in zip(poly, poly[1:]):
            ax, ay = (a[1] - p[1]) * 111320 * k, (a[0] - p[0]) * 110540
            bx, by = (b[1] - p[1]) * 111320 * k, (b[0] - p[0]) * 110540
            dx, dy = bx - ax, by - ay
            l2 = dx * dx + dy * dy
            t = 0 if l2 == 0 else max(0, min(1, -(ax * dx + ay * dy) / l2))
            best = min(best, math.hypot(ax + t * dx, ay + t * dy))
    return best

def centroid(g):
    return (sum(q["lat"] for q in g) / len(g), sum(q["lon"] for q in g) / len(g))

elements = []
for w in root.iter("way"):
    t = tags(w)
    g = geom(w)
    keep = wanted(t)
    if not keep and base_feature(t) and g:
        c = centroid(g)
        keep = inside(c) or (t.get("amenity") == "parking" and dist_to_area_m(c) <= 60)
    if keep:
        elements.append({"type": "way", "id": int(w.get("id")), "version": int(w.get("version")),
                         "timestamp": w.get("timestamp"), "tags": t, "geometry": g})
for n in root.iter("node"):
    t = tags(n)
    if t and base_node(t):
        p = (float(n.get("lat")), float(n.get("lon")))
        if inside(p) or dist_to_area_m(p) <= 30:
            elements.append({"type": "node", "id": int(n.get("id")), "version": int(n.get("version")),
                             "timestamp": n.get("timestamp"), "lat": p[0], "lon": p[1], "tags": t})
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
