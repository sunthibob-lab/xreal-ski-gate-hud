# Buck Hill 3D map: data sources and how the map is built

Buck Hill is the ski area in Burnsville, Minnesota. This document covers which datasets were
found, what each was checked against, and how they become the 3D map in v5. Every number below
was measured from the data in this repository or reproduced by its tests (`BuckHillTest`,
`HillMapSmokeTest`).

## 1. Datasets found

| Dataset | What it is | Licence | Used? |
|---|---|---|---|
| **USGS 3DEP standard 1 m DEM**, tile `USGS_1M_15_x47y496_MN_CentralMissRiver_B22` | Bare-earth elevation from airborne lidar flown 2022-05-04 … 2023-05-17. 1 m grid, NAD83 / UTM 15N, NAVD88 metres. 307 MB GeoTIFF on the USGS staged-products bucket (`prd-tnm.s3.amazonaws.com`) | Public domain (USGS). Acknowledgement requested; modifications must be described | **Yes: built into the app** |
| MN DNR 2011 Twin Cities Metro lidar (Dakota block), the source behind MnTOPO | 1 m DEM from 2011 lidar | MN DNR licence (metadata disagrees: one record says public domain) | No. The MnTOPO and gisdata.mn.gov servers could not be reached from the build environment, and the USGS 2022–23 lidar is newer and covers the same ground |
| AWS Terrain Tiles (Terrarium) | Global elevation tiles; in the US built from USGS 3DEP | Open (attribution list in `TerrainRepository.ATTRIBUTION`) | Kept for every other hill (as in v4), and used to cross-check the lidar (§3) |
| OpenStreetMap ski data: `piste:type=downhill`, `aerialway=*`, `landuse=winter_sports` | Run lines and areas, lift lines, names and difficulty, as mapped by volunteers | ODbL 1.0, "© OpenStreetMap contributors" | **Yes: downloaded on the device** (§4) |
| Buck Hill's official trail map | A drawn image on buckhill.com | Copyright of the ski area | **No.** It's an artwork, not georeferenced data, and the site could not be reached. No run names are copied or invented |
| Rendering libraries (MapLibre GL Native, Cesium, Mapbox) | Map engines | Various | No. The app's own OpenGL ES 3 terrain renderer from v4 already draws DEM meshes with contours and slope shading; a second engine would add tens of MB for nothing the map needs |

## 2. How the 3D map is built

1. **Download** the USGS 1 m tile that covers Buck Hill (x47y496 covers UTM 470–480 km E,
   4950–4960 km N).
2. **Resample** it with `tools/buckhill_lidar_to_terrarium.py`:
   * every pixel of Web-Mercator zoom-17 tiles is converted to UTM 15N with the standard
     transverse-Mercator series (GRS80);
   * the elevation is bilinearly interpolated from the four nearest lidar cells;
   * the result is stored in Terrarium PNG encoding (`R·256 + G + B/256 − 32768`, steps of
     1/256 m).
   * Area: 44.7180–44.7290 °N, 93.2930–93.2780 °W, about 1.2 × 1.2 km, as 36 tiles (2.1 MB)
     with ~0.85 m pixels.
   * No values were edited, smoothed or filled, and there are no holes in this area.
3. **Ship** the tiles in the APK (`assets/terrain/buckhill/17/x/y.png`). `TerrainRepository` uses
   them whenever a requested area lies inside Buck Hill, so the map works with no internet.
   Elsewhere it uses AWS Terrain Tiles as in v4.
4. **Mesh**: the existing `TerrainMesh` samples the DEM on a 300 × 300 grid (≈ 4.6 m cells over
   the map area). The GL shader shades by slope, draws contours every 5 m (bold every 25 m) and
   adds distance fog.
5. **Overlay** in the same 3D scene:
   * OSM runs, coloured by difficulty and draped on the terrain;
   * lifts as cables 8 m above the ground, with towers at the mapped nodes;
   * the course line, start and finish arches, and gates.
   * Names are drawn as labels. A north arrow turns with the view, and a scale bar is computed
     from two ground hits at the screen centre (perspective: it is exact only there).

## 3. What the data says, and how it was checked

* Summit **369.2 m** at 44.72316 N, 93.28736 W. The base area by the lifts is **≈ 301.6 m**
  (44.72490 N, 93.28403 W), giving **≈ 67.6 m** summit-to-base.
  * Published vertical drops are 262–310 ft (80–94 m), depending on which points are used. The
    lowest ground near the I-35 frontage road is ~284 m.
* **Independent georeferencing check:** the AWS Terrain Tiles z15 tile (a different product)
  agrees with the built-in lidar on Buck Hill's steep east face:
  * mean difference −0.07 m, RMS 0.30 m over 169 points (`BuckHillTest`);
  * over a wider 225-point area: mean −0.02 m, RMS 0.45 m.
  * A shift of a few metres in either dataset would show up as metres of difference on that
    slope.
* The lidar is the **bare ground at flight time**. Snow depth, grooming, terrain-park features
  and earthworks since 2023 are not in it.

## 4. OpenStreetMap runs and lifts

* **Query** (Overpass API) for the same bounding box: ways and relations with `piste:type`, ways
  with `aerialway`, and `landuse=winter_sports` outlines, with geometry (`out tags geom`).
* **Parser:** `OverpassParser`, using a small dependency-free JSON reader.
  * Runs keep `name`/`piste:name`, `piste:difficulty` and `piste:grooming` exactly as tagged. An
    unnamed run is shown as unnamed.
  * Pylons and stations are not counted as lifts.
* **Where it's fetched:** on the phone, from the "Download runs" button. It is cached in
  `filesDir/osm/buckhill.json` and replaced only by a response that parses.
* **Built in (v6.1):** an OpenStreetMap extract of 9 Dec 2026 (31 ski elements, from the OSM API
  after overpass-api.de kept resetting TLS connections) is bundled as
  `assets/osm/buckhill_osm.json` and used whenever no newer download is cached. "Download runs"
  still replaces it with a fresh copy.
* Names and ratings are checked against the official 2025–26 trail map, with every disagreement
  written down: see [BUCK_HILL_TRAILS.md](BUCK_HILL_TRAILS.md). Runs without an OSM line
  (Dash's Drop, Coyote Cutoff) are listed but not drawn.

## 5. Course generation on the terrain

* `SlopeRouter` finds the course line from start to finish as a least-cost path on a grid over
  the DEM:
  * cells are 2–6 m, depending on the distance;
  * moves go in 16 directions;
  * the cost per metre rises steeply for climbing (×30 per unit gradient), for traversing across
    the slope (×4 per unit cross-gradient), and for ground steeper than 38°;
  * with OSM runs loaded, cells off the mapped runs cost 1.8× more.
* The path is resampled and smoothed. `CourseGenerator.alongRoute` then spaces the gates evenly
  **along the line** and puts them alternately left and right of its local direction, so the
  course bends with the hill.
* On the real data, summit → base gives a 343 m line (327 m straight), 67.6 m drop, **0.0 m of
  climbing**, steepest pitch 23°.
* Elevations of the start, finish and every gate come from the lidar, never from GPS.

## 6. What GPS can and cannot do here

* The map shows your GPS position with its accuracy circle, plus:
  * heading: GPS course when moving at 5 km/h or more, otherwise the compass, labelled ±10° or
    worse;
  * the terrain elevation at your GPS position, and the GPS altitude when available.
* Any fix worse than ±5 m is flagged as too inaccurate to survey a gate well. A good fix is still
  labelled ± metres.
* From v5.2, GPS places a gate only through an explicit **on-site survey**:
  * the user stands at the physical pole and 20 fixes are averaged;
  * the result is stored with its uncertainty (see [REAL_GATE_ALIGNMENT.md](REAL_GATE_ALIGNMENT.md)).
* GPS is never used to find a gate while moving.

## 7. Second lidar source: Minnesota DNR 2011 (added in v5.3)

The Minnesota DNR publishes the 2011 Twin Cities metro lidar by county at
`resources.gisdata.mn.gov/pub/data/elevation/lidar/county/dakota/`. The files there:
* `laz/`: point tiles;
* `lasinfo/`: per-tile headers;
* the MNDNR General Geographic Data License Agreement (free use; MNDNR must be acknowledged;
  no sale without permission).

**Finding the tiles.** The 1018 tile headers were read for their extents (NAD83 / UTM 15N,
NAVD88 m). Buck Hill lies in tiles `4342-09-23_c` (x 476 470–477 713, y 4 951 742–4 953 482)
and `4342-09-24_d` (x 477 708–478 951).

**Building the grid.** `tools/buckhill_dnr_lidar_to_terrarium.py` builds the alternative tiles:
* ground points, ASPRS class 2 and class 8 (model key points), are averaged per 1 m cell;
* empty cells (28.4 %) are filled from neighbouring ground cells;
* the result is resampled to the same 36 zoom-17 Terrarium tiles as the USGS data.

**Comparison** with the USGS 2022–23 tiles inside the map circle:
* mean difference −0.02 m;
* RMS 0.39 m;
* 94.4 % of points within 0.5 m, 97.6 % within 1 m;
* maximum 6.1 m (earthworks or vegetation changes between the two flights).

The USGS data stays the default because it is newer. Switch sources in Settings.


## 8. v7: the 2D trail map, the base area and what is derived

**Sources used by the 2D map** (all built in, all work offline):

| Layer | Source | Measured or derived |
|---|---|---|
| Relief shading, contours (5 m, bold 25 m) | USGS 3DEP 1 m lidar (2022–23), built-in tiles | Measured ground (no snow, no buildings) |
| Runs, lifts, pylons | OpenStreetMap (built-in extract, Dec 2026) | Mapped by OSM contributors; positions approximate |
| Run names and ratings | Official Buck Hill 2025–26 trail map (buckhill.com) | Checked by hand; OSM tags are not trusted for ratings |
| Woods, buildings, parking, tubing hill, ski-area boundary | OpenStreetMap | Mapped by OSM contributors |
| Base area marker | OSM building named "Main Chalet" | Its centre |
| Lift loading points | Lower end of each OSM lift line, on the lidar | **Derived.** OSM has no station objects here. A lift whose ends differ by less than 1 m gets no marker, because the data can't tell which end loads. |
| Run card: side of the hill | Centre of the run's line relative to the centre of all runs | Derived, in words |
| Run card: top/bottom elevation, drop | Lidar along the OSM line | Measured ground, no snow |
| Run card: nearest lift loading | Distance from the run's lowest point to the nearest derived loading point | Derived, rounded |

**Gaps and disagreements (not filled in):**
* **Dash's Drop and Coyote Cutoff** are on the official 2025–26 map, but OpenStreetMap has no line for them. The app lists them but never draws them at a guessed position.
* **Run outlines:** OSM has no piste areas (widths) for Buck Hill. Runs are drawn as lines; no boundaries are invented.
* **Lookout Quad:** the OSM line may still be the old lift's alignment. Not verified on site.
* **SEO text vs map:** buckhill.com's page description still uses the 2022 run numbering. The app follows the 2025–26 map image (15 trails, 6 parks, 10 lifts).
* **Terrain parks** change during the season. The site lists "Redtail Ridge park: new park set on 12/5/2026". Features inside a park are not mapped; the park lines are OSM's.
* This list may not be complete.

**Offline status.** The Layers card reports what is on the device. It cannot know whether OpenStreetMap
has newer edits without going online. **Check for updates** downloads the data, compares runs, lifts and
the boundary with the copy in use, and says "same" or "newer data downloaded". If the download fails, it
says so and keeps the existing copy.
