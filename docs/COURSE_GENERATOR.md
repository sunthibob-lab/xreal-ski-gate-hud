# Ski Gate HUD 5.3: real ski hill AR course generator

The workflow:
1. Open the app and the **3D Mountain** tab (Buck Hill).
2. Pick a start and a finish.
3. Choose the number of gates.
4. Generate a slalom that follows the terrain.
5. Look at the red and blue gates in 3D in the **AR Preview** tab, on the XREAL Air 2's see-through display.

This page covers what each part does and where it is limited. It also states exactly what was
tested and what was not.

> **Safety.** Plan, preview and review only while standing still, somewhere safe and off the
> run. The AR preview disappears while GPS shows you moving. Nothing in the app guides you
> down the hill. No position in it is precise enough to find or avoid anything on the slope.
> Set up a real course only with the ski area's permission.

## 1. Tabs

| Tab | What it is for |
|---|---|
| **Home** | Status (GPS, location, course, runs). Big buttons for Quick Start Run, 3D Mountain, Course Creator and AR Preview. Tools: Gate Editor, 3D course view, camera planner, device check, see-through test, indoor demo. A red dot on Home means a run is being recorded. |
| **3D Mountain** | Explore the real hill. Tap a spot for its real coordinates, lidar elevation, slope, fall-line direction and nearest mapped run. **Use as start / Use as finish** hands that spot to the Course Creator. Layers: ski trails and lifts, and 5 m elevation contours (brighter every 25 m). |
| **Course Creator** | Start, finish, settings, generate, edit, preview, save (the v5 Hill Map, extended). |
| **AR Preview** | The saved course's gates in true size and perspective on pure black, for the see-through glasses. |
| **Run History** | Recorded runs, personal bests, **course best times**, comparisons, 3D replay. |
| **Settings** | Terrain source (USGS 2022–23 or MN DNR 2011 lidar), runs download, AR options (side-by-side, eye height), other screens, data credits, limits. |

The older Live Run screen and the Gate Editor were not removed. Live Run opens from Home
(Quick Start Run) and from Settings. The Gate Editor is under Home → Tools and Settings.

## 2. Terrain (phase 1)

Two real lidar surveys of Buck Hill are built into the app. Both cover the same 36
zoom-17 tiles, so everything works offline.

| | USGS 3DEP (default) | Minnesota DNR (new in 5.3) |
|---|---|---|
| Flown | May 2022 – May 2023 | 2011 (Twin Cities metro lidar) |
| Product used | 1 m bare-earth DEM tile `USGS_1M_15_x47y496_MN_CentralMissRiver_B22` | LAZ point tiles `4342-09-23_c`, `4342-09-24_d` (Dakota County), ground classes 2 + 8 |
| Processing | resampled to Web-Mercator Terrarium tiles | ground points averaged into a 1 m grid; 71.6 % of cells have points, 28.4 % (buildings, trees, water) filled from neighbouring ground cells; then the same resampling |
| Licence | public domain | MNDNR General Geographic Data License: free use with acknowledgement, no sale |
| Build script | `tools/buckhill_lidar_to_terrarium.py` | `tools/buckhill_dnr_lidar_to_terrarium.py` |

**Cross-check.** Inside the 520 m map circle, DNR minus USGS gives:
* mean −0.02 m;
* RMS 0.39 m (0.41 m on the test's coarser grid);
* 97.6 % of points within 1 m.

The largest differences (up to 6 m) are earthworks and vegetation changes between 2011 and 2022.
The unit test `dnrLidarCoversTheSameTilesAndAgreesWithUsgs` checks this on every build.

**OpenStreetMap runs and lifts** are downloaded on the phone once and then cached. The servers
are tried in this order: overpass-api.de, overpass.kumi.systems, overpass.private.coffee. They
can't be bundled from this build environment. overpass-api.de reset the connection. The two
mirrors answered with a database error page, which the app treats as a failure, never as data.
Without run data the app says so: "Ski-terrain check: not done". It never says "passed".

## 3. Start, finish and generation (phases 2–3)

* **Start and finish:** set them in the Course Creator by tapping the hill, or bring them from
  the 3D Mountain tab. An uphill direction is flagged, and **Swap direction** fixes it.
* **Course line:** `SlopeRouter` follows the terrain (and mapped runs, when available) from
  start to finish.
* **Settings:**

  | Setting | Options |
  |---|---|
  | Difficulty preset | **Easy** 16 m / 5 m · **Medium** 13 m / 7 m · **Slalom** 10 m / 8 m · **GS** 24 m / 12 m (spacing / course width), or **Custom** |
  | Gates | count, or spacing along the line |
  | Course width | the sideways swing |
  | Gate width | 2–8 m between the outer poles |
  | Course length | the full line, or the first N metres (20 m steps, minimum 60 m) |
  | Colours | gate 1 red or blue (then alternating) |
  | Side | gate 1 left or right |

  The presets are this app's planning defaults, not a federation rule book. The preset's
  steepness figure only triggers a warning, for example "Steepest part is about 24°, steep for
  the Easy preset". It is computed from the lidar, which does not include snow. The app never
  judges whether a slope is safe for anyone.
* **Terrain-following:** gates are evenly spaced along the course line and offset sideways from
  its local direction. Each gate's elevation comes from the lidar at its position.
* **Mapped ski terrain:** when OSM runs are loaded, each gate is checked for being on a mapped
  run: inside a run area, or within 15 m of a run line.
  * A gate off the runs is pulled towards the course line in steps until it is on one.
  * Gates that cannot be pulled onto a run are reported by number and kept, not hidden.
  * After hand edits the check is redone live.

## 4. Editing, preview and saving (phase 4)

* **Editing:** drag a gate to move it. **Add gate** inserts a gate in course order, and
  **Delete gate** removes the selected one. Gate width applies to all gates.
* **Preview & save** opens the course preview before anything is saved:
  * all gates with numbers, colours, latitude and longitude, elevation, distance from the
    previous gate and height change;
  * start and finish with their coordinates and elevations;
  * course length, average, minimum and maximum spacing, vertical drop and steepest section;
  * the ski-terrain check;
  * meanwhile the 3D view frames the course and rotates slowly (tap to stop).
* **Saving:** **Save course** writes the GPX (gates, start, finish, course line, provenance).
  Saved courses reopen from **Saved courses**.

## 5. AR preview on the glasses (phase 5)

### What it is

* The saved course's red and blue gates, built from their real coordinates and lidar elevations.
  They are drawn as 3D giant-slalom gates (27 mm poles, 1.8 m tall, two 0.75 × 0.5 m panels per
  gate) with OpenGL ES.
* The view is from a viewpoint on the terrain: Start, any gate, the Finish (looking back up),
  or *My GPS position* (labelled with its ± metres).
* The eyes are 1.7 m above the snow (adjustable). By default the view looks down the course,
  towards the middle of the next four gates.
* The field of view is the Air 2's published 46° diagonal (23.5° vertical at 16:9). At the
  right distance the gates therefore have their real angular size.
* Gates hidden behind the slope (line of sight through the lidar) are left out and listed as
  "behind the slope".
* **Background:** pure black (0,0,0) and nothing else: no terrain, grid or sky. On the Air 2's
  additive optics, black is transparent, so the real mountain is what you see.
* **Display:** on a separate presentation display when Android offers the glasses as one.
  Otherwise **Full screen (mirror mode)**.
* **Stereo:** optional side-by-side mode (63 mm eye distance) for glasses switched to their 3D
  (SBS) display mode.
* **HUD:** one line, "viewpoint · facing bearing · HEAD-RELATIVE".

### What it is not: tracking

* The screen says **HEAD-RELATIVE · NOT WORLD-LOCKED** at all times.
* This Android path receives **no head tracking** from the Air 2. That is only available through
  the XREAL SDK, in the Unity build. So the gates are fixed to the display and turn with your
  head.
* The gates line up with the real slope only roughly. You need to stand at the viewpoint and
  face the stated bearing.
* The optional **phone-compass** aiming turns the view with the Beam Pro's compass (±10° or
  worse). That is still not head tracking, and it is labelled so.

### Checked

* Unit tests check the AR frame:
  * the background is black;
  * only gate colours, white trim and dark hinges are drawn;
  * gates behind a ridge are removed;
  * the side-by-side eye distance is applied.
* A software render of the same frame data from the start of a course generated on the
  Buck Hill lidar shows 13 gates in view and 97.4 % pure-black pixels:

![AR preview frame from the start (software render of the scene data)](img/ar_preview_start_render.png)

Side-by-side variant:

![Side-by-side variant](img/ar_preview_start_sbs_render.png)

These are software renders of the scene data (flat shading, painter's order), not screenshots of
the GPU path or of the glasses. **No emulator was available for this release:** the build
container has no hardware virtualisation. The OpenGL path is the same renderer the 3D map and
replay already use. The new side-by-side viewport split and the screens themselves were checked
only by Robolectric tests (views, not GL output).

## 6. Recording and analysis (phases 6–7)

These features are unchanged from earlier versions and still covered by their tests:
* GPS track recording;
* duration, speed (marked estimated), distance and vertical descent (estimated);
* GPS accuracy labels;
* 3D replay;
* run-vs-course comparison;
* personal bests (top speed, best average, distance, descent).

**New: course best times.** Run History lists the five best **gate 1 → last gate** times on the
selected course.
* Each time is estimated from GPS: the moments of closest approach to the first and last gate.
* It is ± one GPS fix interval (shown with every time).
* A run counts only if its track came within 40 m of **every** gate, **in course order**, using
  fixes of ±20 m or better.
* Run detail shows the same time when you compare a run with a course.
* Demo (simulated) runs are excluded. No time is ever made up.

## 7. Hardware: what works, what doesn't, what would be needed

**Not tested on hardware.** Nothing in this release was run on a Beam Pro or on XREAL Air 2
glasses. The see-through look, real brightness, the presentation-display behaviour, the SBS mode
and the real angular size are unverified. Run the checklist in `docs/SEE_THROUGH_TEST.md`
first.

| Goal | Air 2 + Beam Pro (what you have) | What it would take |
|---|---|---|
| Red/blue 3D gates on a see-through background | Yes, by design (black = transparent). Unverified on the glasses. | n/a |
| Gates turn correctly as you turn your head (3DoF) | Not in the Android app (no head tracking without the XREAL SDK). The Unity build (`unity/XrealSkiGates`, GPX course viewer) has 3DoF head rotation through the XREAL SDK. | Already possible in Unity; not merged into the Android app. |
| Gates stay put when you walk (6DoF, world-locked) | **No.** The Air 2 has no cameras and only 3DoF. | Air 2 Ultra, or XREAL One / One Pro with the XREAL Eye camera, plus the XREAL SDK's 6DoF tracking. |
| Gates on the real snow spot (registration) | **No.** Phone GPS is ±3–10 m, the compass ±10° or worse. The Beam Pro's camera gives no spatial anchors. | 6DoF glasses **and** surveyed reference points, or an RTK GNSS receiver (±2 cm). See `docs/REAL_GATE_ALIGNMENT.md`. |
| Snow surface | No (lidar is bare ground, no snow). | A snow-season survey or surface scan. |

## 8. Files

| Area | Files |
|---|---|
| Core | `CourseGenerator` (presets, target length, `TerrainCheck`), `CoursePreview`, `Contours`, `ArPreview`, `CourseTimes` (in `CourseTrackComparison.kt`), `BuckHill.Lidar`, `SceneFrame.stereoIpdM` |
| App | `map/MountainActivity`, `map/HillMapActivity` (explore mode, preview, new settings), `glasses/ArPreviewActivity`, `SettingsActivity`, `AppPrefs`, `GateRenderer` (side-by-side) |
| Assets | `assets/terrain/buckhill_dnr/17/…` (36 tiles, 2.2 MB) |
| Tests | `CourseCreatorTest`, `ArPreviewTest`, `ArPreviewRenderTest`, `BuckHillTest.dnrLidarCoversTheSameTilesAndAgreesWithUsgs`, `RealGateTest.courseTimeOnlyWhenEveryGateIsReachedInOrder`, `CourseGeneratorWorkflowTest` (app) |
