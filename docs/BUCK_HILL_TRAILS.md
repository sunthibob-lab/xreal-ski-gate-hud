# Buck Hill trail map data (v6.1)

What the trail map in **3D Mountain** and the **Course Creator** shows, where every name, rating
and line comes from, and where the sources disagree. Checked on 9 Dec 2026.

The rule is: **a run is drawn only where OpenStreetMap has its line**. Names and ratings come
from the resort's official 2025–26 trail map. No line is drawn at a guessed position, and no
name is guessed for an unnamed line. The trail data may still be incomplete.

## 1. Sources

| Source | What it gives | How it is used |
|---|---|---|
| OpenStreetMap: API extract, bbox −93.296,44.715 → −93.275,44.732, downloaded 9 Dec 2026 | Run and lift **lines**, OSM names and `piste:difficulty` | Bundled as `app/src/main/assets/osm/buckhill_osm.json` (31 ski elements, ODbL, “© OpenStreetMap contributors”). Used when no newer download is cached. |
| Buck Hill official 2025–26 winter trail map (web page with a status table, plus the map image) | Official **names, numbers and ratings** of 15 trails, 6 parks and 10 lifts | Used to check names and ratings only. The image is the resort's copyright and is **not** bundled. |
| Buck Hill official 2022 trail map image | Older names and ratings | Used to explain differences (renames, rating changes, Deer Run). Not bundled. |
| Buck Hill “Your Responsibility Code” page | Trail list grouped by colour | Cross-check of the 2025–26 ratings: it agrees. |
| Buck Hill opening posts (Dec 2023, Nov 2025, early season 2025) | Spellings in use (“Coyote Cut Off”, “Schoolyard”), the new Center chairlift (Dec 2023), “North Chair Lift” | Recorded as notes only. |
| Built-in Buck Hill lidar (USGS 3DEP 1 m, or MN DNR 2011) | Ground elevation | Vertical drop along each run line (snow not included). |
| Jollyturns (Olympic Dreams) | 0.14 mi, 171 ft vertical | Independent sanity check only (seen as a search-result snippet, the page itself was not read). |

OpenSkiMap draws the same OpenStreetMap data, so it is not an independent source. It could not be
reached from the build machine and was not used.

## 2. Trails

“Measured” = length along the OSM line on the map and drop from the built-in lidar ground along
that line (`BuckHillTrailsTest`). Both are approximate: the OSM line is hand-traced and the lidar
has no snow.

| No. (2025–26) | Official name | Rating shown | OSM way(s) | OSM name / difficulty | Length | Drop | Notes |
|---|---|---|---|---|---|---|---|
| 1 | The Knob | ■ blue | 749919234 | The Knob / intermediate | 117 m | 22 m | Also the name of a terrain park. |
| 2 | Rail Yard | ● green | 749919233 | Rail Yard / easy | 363 m | 67 m | |
| 3 | Warner's Way | ■ blue | 749919235 | Warner's Way / intermediate | 323 m | 68 m | |
| 4 | Sailer's Chute | ■ blue | 1030840325 | Sailer's Chute / — | 91 m | 23 m | No difficulty in OSM; blue on both official maps. |
| 5 | Olympic Dreams | ■ blue | 749919236 | Olympic Dreams / intermediate | 220 m | 59 m | Jollyturns: ≈225 m, 52 m. |
| 6 | Mouse Pass | ● green | 749919237 | Mouse Pass / easy | 240 m | 22 m | |
| 7 | Dash's Drop | ■ blue | — | — | — | — | **Not drawn**: new on the 2025–26 map, not in OSM. |
| 8 | Crossroads | ◆ black | 749919238 | Crossroads / advanced | 308 m | 68 m | |
| 9 | Milk Run | ◆ black | 749919239 | Milk Run / advanced | 325 m | 73 m | |
| 10 | Redtail Ridge | ■ blue | 749919240 + 749919241 | Redtail Ridge / intermediate + freeride | 283 m | 55 m | OSM splits it: the lower part is the Redtail Ridge park. |
| 11 | Teacher's Pet | ■ blue | 749919243 | Teacher's Pet / easy | 284 m | 41 m | **Rating disagrees**: green on the 2022 map and in OSM, blue on 2025–26 (shown). |
| 12 | Little Jibber | ● green | 749919244 | Little Jibber / freeride | 170 m | 24 m | Also Little Jibber Park. The status table spells it “LIttle Jibber”. |
| 13 | Woodchuck Way | ● green | 749919245 | Woodchuck Way / novice | 167 m | 12 m | |
| 14 | Coyote Cutoff | ● green | — | — | — | — | **Not drawn**: no named OSM line. 2022 map no. 13; a 2023 post writes “Coyote Cut Off”. |
| 15 | School Yard | ● green | 749919247 | School Yard / easy | 133 m | 13 m | A 2025 post writes “Schoolyard”. |
| — | Deer Run | ■ blue | 749919246 | Deer Run / intermediate | 119 m | 17 m | On the 2022 map (no. 14), **not on the 2025–26 map**. Drawn with that warning; renamed or closed is not known. |
| — | Halfpipe | ▰ park | 749919232 | Halfpipe / freeride | 90 m | 17 m | Park no. 1 on both maps. |
| — | (unnamed) | ○ not rated | 1204269238 | — / — | 88 m | 6 m | Added to OSM in 2023 without a name. It lies near Woodchuck Way and Coyote Cutoff; it is **not** assumed to be either. |

Parks on the 2025–26 map without a separate OSM line (listed, not drawn): The Knob Park,
Slopestyle Park, Redtail Ridge Park, Little Jibber Park, Never-Ever Park.

## 3. Lifts

| No. | 2025–26 name | OSM name (= 2022 name) | Type in OSM | Drawn as |
|---|---|---|---|---|
| 1 | Freeway Rope Tow | Freeway Rope Tow | rope tow | dashed red |
| 2 | Lakeview Quad | Quad Chair - South | chair lift | solid red with towers |
| 3 | Kildow's Climb Rope Tow | Kildow's Climb Rope Tow | rope tow | dashed red |
| 4 | Lookout Quad | Quad Chair - Center | chair lift | solid red with towers |
| 5 | Redtail Rope Tow | Red Tail Rope Tow | rope tow | dashed red |
| 6 | Snow Days Triple | Triple Chair | chair lift | solid red with towers |
| 7 | Wonder Carpet | Wonder Carpet | magic carpet | dotted purple |
| 8 | Magic Carpet | Magic Carpet (3 pieces) | magic carpet | dotted purple |
| 9 | Little Jibber Rope Tow | Little Jibber Tow Rope | rope tow | dashed red |
| 10 | Snow Tubing Carpet | Snow Tubing Lift | magic carpet | dotted purple |

**Why the renamed lifts are matched:** the OSM names are exactly the 2022 official names, and
sorted by their bottom station from south to north the ten lifts come in the official order 1–10
on both maps (checked in `BuckHillTrailsTest`). Spellings differ in places (“Lake View”,
“Redtail Ridge Rope Tow”) and are kept as notes.

**Lookout Quad:** a new Center chairlift opened in December 2023 (resort post), but its OSM line
was last edited in February 2022, so the line may be the old lift's.

## 4. What the map shows

* Runs: continuous lines in the usual North American colours (● green, ■ blue, ◆ black,
  orange for parks, grey for unrated) with a white casing, 4.5–7 dp wide depending on zoom. The
  selected run is wider with a glow along its whole line; the others are dimmed (v6.2).
* Labels (v6.2): every named run that is visible on screen gets a label. A label goes along its own line where the
  line is straight enough; otherwise it sits beside the line or is a callout with a leader line to the run.
  Labels never overlap each other, the buttons, the legend or the cards, and are laid out again on every
  zoom, rotation and tilt. Runs hidden behind terrain are not labelled. A label never moves to a
  different run: tests check that each label is on (or leads to) its own projected line.
* Lifts: chairlifts solid with tower dots, rope tows dashed, carpets dotted, each label with a
  small icon. The compact legend sits top-left and gives way when a run name needs the space.
* Selected run card: rating, name, length along the line, drop (only with the built-in lidar;
  otherwise “not measured”), the official-map status, and a details dialog with every note above.
* Every line is an approximate map position. It is **not** precise enough to navigate or avoid
  obstacles, and GPS (± metres) is never matched to it as if it were.

## 5. Licences

* OpenStreetMap data © OpenStreetMap contributors, ODbL 1.0 (credited on the map and in Sources).
* Buck Hill trail map images: © Buck Hill. Used only for checking; not copied into the app.
* Lidar: USGS 3DEP (public domain) / MN DNR (public).
