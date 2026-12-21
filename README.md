# XREAL Ski HUD — Version 7.0 (Buck Hill 2D trail map + 3D mountain · Alpine Factory indoor training · full-screen mountain map · Buck Hill trail map · redesigned interface · AR hardware validation tools · real ski hill AR course generator · Buck Hill 3D on real lidar)

> ⚠️ **Safety.** Record runs with the device **in a pocket, screen off**, and don't look at a
> display while skiing.
> * Courses can be mapped from **real gates**, but every position is **± metres** (GPS). The app
>   never guides you down the hill and must not be used for navigation or obstacle avoidance.
> * Use the 3D course view, the camera preview and the glasses **only while standing still or
>   after the run**. The course views hide themselves when GPS shows you moving.
> * Survey or set a course only with the ski area's permission.

## Version 7.0: Buck Hill trail map, 2D and 3D

The Mountain screen now has a real **2D trail map** next to the 3D mountain. Use the **2D / 3D** chip to switch.

![2D trail map of Buck Hill](docs/images/v7_2d_full.png)
![Milk Run selected](docs/images/v7_2d_milk_run.png)
![3D mountain](docs/images/v7_3d_full.png)
![Milk Run selected in 3D](docs/images/v7_3d_milk_run.png)
![Offline map data](docs/images/v7_2d_offline_status.png)
![Course on Crossroads in 2D](docs/images/v7_2d_course_on_crossroads.png)

*The 2D images are Robolectric renders at Beam Pro size (914×411 dp). The 2D map is drawn on the CPU, so
these are the app's own output. The 3D image uses the CPU approximation of the GL terrain shader, as in v6.2.
None of these are phone captures.*

**2D trail map** (top-down, drawn on the device, no internet):
* Shaded relief and 5 m contours (bold every 25 m) from the built-in USGS lidar. The relief covers the whole built-in lidar square; beyond it the map is left blank, not guessed.
* From OpenStreetMap: woods, buildings (named when zoomed in), parking, the tubing hill and the ski-area boundary.
* Runs in their official colours, with large names that never overlap. Lifts are drawn with their pylons.
* Each lift's **loading point** is marked. This is *derived*: the lower end of the OSM lift line on the lidar. OSM has no station objects for Buck Hill.
* A **BASE AREA · Main Chalet** marker on the OSM chalet building, a legend, and a scale bar.
* The map faces west, so the base sits at the bottom and the long east–west runs fill a landscape screen. Twist or use the rotate buttons to turn it.
* Drag, pinch and twist work as before. The zoom, rotate, reset and 2D/3D buttons and picking a run from the list now glide (about 0.45 s); touching the map stops a glide.

**Selecting a run (2D or 3D):** the run turns bright and the others dim. The card shows:
* the official name and rating, length and drop (lidar, no snow);
* a small locator map of the whole hill with the run highlighted;
* where it is ("East side of the ski area");
* top and bottom elevation;
* the nearest lift loading point.

**Zoom** and **Full map** buttons sit on the card, and search and the scrollable run list work in both modes.

**Offline map data:** the **Layers** card now lists what is on the device:
* built-in terrain;
* built-in or downloaded runs and lifts, with the OpenStreetMap data date;
* the 2D map;
* saved courses.

**Check for updates** downloads the current OpenStreetMap data and says whether anything changed. Offline, it reports the failure and keeps the copy on the device. The app does not claim that an update exists unless it has checked.

**Course planning on a run:** **Build course** on a run's card still opens the Course Creator with the start at the top and the finish at the bottom of that run. The run stays highlighted under the gates; in v7 its card closes so the course has the map, and run names keep clear of the gates. Designing a course is separate from skiing it: nothing on the map guides a skier.

**Data limits:**
* Run lines are OpenStreetMap's, checked against the official 2025–26 trail map.
* Dash's Drop and Coyote Cutoff are on the official map but have no mapped line, so they are listed and never drawn.
* OSM has no run outlines (widths) or lift-station objects here.
* The Lookout Quad line may still show the old lift.

Details: [docs/BUCK_HILL_DATA.md](docs/BUCK_HILL_DATA.md) §8.

APKs: `dist/SkiGateHud-v7.0.0-release.apk` (and `-debug`), versionCode 17. Automated results: core 148/148, app 65/65 unit tests pass, lint 0 errors.

**Tested vs not tested (v7):**
* **Tested (automated, Robolectric at the Beam Pro size):**
  * the 2D map appears and disappears with the switch;
  * every mapped run selected in 2D, the unnamed one included: card, locator text, and more than 95 % of the run on screen after the glide;
  * search and list taps in 2D;
  * zoom, rotate and reset glides and their end values;
  * the offline status text, and an update check failing offline without losing data;
  * a course built on Crossroads in 2D and saved;
  * core tests on the relief, lift loading ends and base-area data with the real Buck Hill files.
* **Not tested:** on a real Beam Pro or phone (frame rate, gesture feel, the GL 3D view on hardware), or on the XREAL glasses.

## Version 6.3: Alpine Factory Training (indoor, before/after sessions only)

> ⛔ **The Alpine Factory prohibits cell phones, headphones and other electronic devices while
> skiing or snowboarding on the slopes.** Use this mode only before or after a session, where
> staff allow devices. Never use it on the slope.

**ALPINE FACTORY TRAINING** on Home opens a dashboard for indoor revolving-slope training at
The Alpine Factory (Arden Hills, MN). From there you can:
- start a training log (a pre-session plan with focus, goals, checklist and instructor notes);
- choose one of 7 focus profiles with goals you can edit;
- log a session afterwards: duration, repetitions, what went well, what to improve, instructor
  feedback, notes and goal ratings;
- view previous sessions, review performance and see progress charts;
- design **virtual** red/blue gate courses with a 3D preview.

- **Nothing is measured.** Every number is typed by you and labelled that way. Blank fields stay
  blank.
- **Virtual courses are visualisations.** They are not the facility's setup, and the real slope
  may not be able to reproduce them.
- The AR preview and glasses calibration open only after a "stationary, permitted area"
  confirmation.
- **No equipment integration.** No documented, authorised interface to the slope was found. The
  app never connects to, controls or changes facility equipment.
- **Tested** with JVM/Robolectric only (17 new tests). **Not tested** on a device or on the
  glasses.

Details, sources and the tested/untested list: [docs/ALPINE_FACTORY.md](docs/ALPINE_FACTORY.md).

## Version 6.2: full-screen mountain map

The Mountain screen was rebuilt around the map. The look stays the same; the layout, scale, labels and terrain drawing changed.

![Full mountain view](docs/images/v62_mountain_3d_full.png)
![Close-up of Little Jibber](docs/images/v62_mountain_closeup_little_jibber.png)

*These images are Robolectric renders at 2400×1080, not phone captures. The runs, labels, cards and buttons
are the app's own drawing code. The terrain is a CPU approximation of the GL shader, because Robolectric cannot run OpenGL (see "Tested vs not tested").*

**Why the screen recording had black areas above and below the mountain.** The cause was layout and camera, not the screen ratio:
* The reset camera sat about 980 m from the centre, but the lidar terrain only covers about ±520 m. The camera
  looked at a floating square of terrain with black (the GL clear colour) above and below it.
* The map also lived in a column beside a fixed 300–320 dp panel. Because orientation isn't locked, portrait would squeeze it further.

Fixes:
* The camera now fits the mapped runs and lifts into the free part of the screen. It refines the fit on the real projection.
* The camera can't leave the lidar area (centre ±480 m, at most 1.1 km away).
* The sky and distance fog are a hazy blue instead of black.
* The AR view still clears to black, because the glasses need that.

**Layout.**
* The map uses the whole content area. The run browser is a **☰ Runs** panel that you open or close.
* **⛶ Full screen** also hides the bottom navigation; Back leaves it.
* Layer switches are on a floating **Layers** card.
* In portrait, the map sits above the panel (58 / 42 split).
* The Course Creator keeps its panel, with a **Hide panel** chip.
* The gesture hint shows for 8 s only.

**Trail names.**
* Runs and labels are drawn on the 2D overlay, so a run can no longer sink into a cross-slope.
* Each label is placed along its own run line where the line is straight enough. Otherwise it goes beside the line, or as a callout with a leader line to the run.
* Labels never overlap each other, the buttons, the legend or the cards. They are laid out again on every zoom, rotation and tilt.
* Labels are larger: 14.5 sp, 16 sp for the selected run, 12.5 sp only as a fallback.
* If a name doesn't fit, the legend and the gesture hint make room.
* Runs hidden behind terrain are not labelled.

**Runs.**
* Each run has a white casing so it stands out from the snow.
* The selected run gets a coloured glow along its whole length, and the other runs are dimmed.
* Selecting a run fits its whole line into the space beside the run card.

**Terrain.**
* The shader lights the hill from the north-west with a fill light, and gives steep slopes a cool tint.
* Contours: 5 m minor and 25 m major. The minor lines fade where they would crowd together.
* The terrain mesh is finer (up to 420 cells across, was 300).
* The terrain data is unchanged: the same built-in lidar, no snow.

**Controls.**
* Top: Runs, 2D/3D, Layers, Full screen.
* Right: zoom in and out, rotate left and right, reset to the whole mountain.
* Layers card: runs & lifts, trail names, lifts, contours, hill shading, legend.

**GPS chip.** A short chip at the top-left that never covers labels; labels are laid out around it. Its states:
* `○ No GPS position · map works without it`
* `○ GPS off · no permission`
* `◆ SIMULATED position ±x m`, in purple, and never shown as a real fix
* `◐ Approximate (Wi-Fi/cell)`
* `● GPS ±x m`

Outside Buck Hill, the chip says `○ GPS: 24 km from Buck Hill · not shown` and no marker is drawn. Tap the chip for details.

**Kept.** Course Creator, terrain data, trail data, run card and Build course, search, saved courses and the AR preview.

**Tested vs not tested.**
* **Tested (JVM / Robolectric, landscape 2400×1080 at 420 dpi, assumed for the Beam Pro):**
  * the mountain uses more than 80 % of the content height and the full width;
  * every named run is labelled, with no overlaps and each label on or leading to its own line, in these views:
    * 3D full view;
    * 2D full view;
    * 2D zoomed in;
    * 3D zoomed out;
    * 3D rotated;
    * full screen;
    * the Course Creator with its panel;
    * a close-up of every run;
  * portrait layout;
  * the GPS chip text;
  * the existing tests (updated where button labels changed).
* **Not tested:**
  * **the Beam Pro itself.** No device here, and the emulator can't start without hardware virtualisation. The 420 dpi density and the absence of black bars on the real screen are not checked.
  * the GL terrain shader output, and the frame rate of the overlay on real hardware;
  * touch gestures on hardware.

**Safety.** The map is for planning while standing still. Run lines are approximate (OpenStreetMap), GPS is ± metres, and the map still hides itself when GPS shows you moving.

APKs: `dist/SkiGateHud-v6.2.0-release.apk` (and `-debug`), versionCode 15.

## Version 6.1: Buck Hill trail map

The 3D Mountain and the Course Creator now show a proper trail map of Buck Hill. Every name,
rating, line and disagreement is documented in [docs/BUCK_HILL_TRAILS.md](docs/BUCK_HILL_TRAILS.md).

**Data (checked 9 Dec 2026).**
* Lines come from OpenStreetMap. An extract is now **built in**, so runs show without a download.
* Names and ratings come from the official 2025–26 trail map. Older sources are used only to explain differences:
  * the 2022 official map;
  * the resort's responsibility-code page and posts.
* 15 numbered trails, 10 lifts.
* **Not drawn: Dash's Drop and Coyote Cutoff.** No mapped line exists, and no position is guessed. They are still listed.
* **Deer Run** is on the 2022 map, not the 2025–26 one. It is drawn with that warning.
* **Teacher's Pet** is green in OSM and on the 2022 map, and blue on 2025–26. Blue is shown.
* The one unnamed OSM run stays unnamed.

**Map.**
* **Runs:** continuous lines about 5 dp wide in the trail-map colours: ● green, ■ blue, ◆ black, orange park.
* **Labels:** name pills that never overlap each other or the buttons.
* **Lifts:**
  * chairlifts are solid with tower dots;
  * rope tows are dashed;
  * carpets are dotted;
  * each lift label has an icon.
* **Legend.**
* **Layer toggles:** runs and lifts, names, lifts, contours, terrain shading, legend.
* **2D / 3D:** 2D is a north-up top-down map with tilt locked. 3D is the tilted view.

**Selecting a run.**
* Tap a run line or its label, or search the run list.
* The run is highlighted and the others are dimmed.
* A card shows:
  * the rating;
  * the length along the mapped line;
  * the vertical drop from the built-in lidar (snow not included; not shown on coarse terrain);
  * the official-map status;
  * a details dialog with sources and disagreements.
* **Zoom** frames the run. **Full map** returns to the whole hill.

**Course Creator.**
* The Course Creator uses the same trail data and drawing.
* To start a course on a run:
  * tap **Build course** on the card (from either screen);
  * or use **Use a run…** under Start and finish.
* The start goes at the top of the run's line and the finish at the bottom (lidar elevation).
* The course line is kept within 15 m of that run's mapped line, and gates are placed if the course is empty.
* Picking a start or finish by hand releases the run.

**Tested vs not tested.**
* **Tested (JVM / Robolectric):**
  * catalogue ↔ bundled data;
  * lift order;
  * lidar drops;
  * names, ratings and search;
  * the card;
  * tap on a projected run line;
  * toggles and 2D;
  * building a course on Warner's Way, with all gates within 25 m of its line.
* **Not tested:**
  * the OpenGL drawing of the run lines, contours and shading switches. Robolectric cannot render GL, and the emulator could not start here (no hardware acceleration).
  * the map on the Beam Pro itself.
* `build/screenshots/v6_trailmap_approx*.png` are a labelled **software approximation** for layout review, not the app's GL output.

**Safety.** Lines are approximate map positions, for planning while standing still. They are not
for navigation or obstacle avoidance, and the map still hides itself when GPS shows you moving.

## Version 6.0: redesigned interface

A new look for every main screen. **Nothing was removed**, and **the Air 2 background bug below is
still open**: this release changes the phone interface only, not how the glasses display.

* **Design system:** deep navy backgrounds, white text, blue for actions and the selected tab,
  red and blue for gates, green only for "working/measured" and amber only for "estimate or
  limited". Rounded cards with subtle gradients, larger text (no 11 sp labels), and reusable
  components (`ui/Style.kt`, `ui/Components.kt`): cards, buttons, stat tiles, sliders,
  expandable sections, segmented controls, round map buttons. No continuous animations, so the
  GL scenes keep the CPU and GPU.
* **Bottom navigation:** Home · Mountain · Courses · AR Preview · Run History · Settings
  (60 dp, icons with short labels). It hides in full-screen glasses mode.
* **Home:** "Ready for the mountain?", a card for the selected mountain and course with
  **Create Course** and **View Mountain**, a summary of your runs with recent activity, GPS and
  location status, Record a run, AR Preview, a settings shortcut and the older tools under
  **More tools**.
* **Courses (Course Creator):** start and finish card, difficulty preset, **sliders** for gate
  spacing (or number of gates), gate width and course length, an expandable **Advanced Options**
  section (course width, gate 1 colour and side, follow runs, real-gate survey, map data), a
  live **course summary**, and a sticky **Save Course** button. Start and finish are drawn as
  pins on the exact ground spot.
* **Mountain:** the 3D terrain takes most of the screen, with round **zoom and rotate** buttons
  and **Elevation** and **Slope** cards for the tapped spot.
* **AR Preview:** two large buttons (**Show on glasses**, **Calibrate**) and a status card that
  separates what works from what the hardware does not support: gate rendering on this screen,
  see-through on the glasses (shown as *not confirmed* until you confirm it in the transparency
  test), head-relative only, world-locked anchoring not supported.
* **Run History:** a headline row (runs, top speed, total distance, total time), personal bests
  with dates, the progress chart, and comparison bars for two runs. Every value comes from
  recorded GPS points; simulated demo runs are labelled and never counted.

| Home | Run History |
|---|---|
| ![Home](docs/images/v6_home.png) | ![Run History](docs/images/v6_history.png) |
| **Course Creator** | **AR Preview** |
| ![Course Creator](docs/images/v6_creator_sliders.png) | ![AR Preview](docs/images/v6_ar_controls.png) |

*These pictures come from Robolectric (`UiScreenshotTest`) at a Beam Pro-like 891 × 411 dp
landscape size. They show the views only. OpenGL content (terrain, gates) is not drawn on the
JVM. The runs are the app's labelled simulated demo runs, which is why the totals show "--".
The redesign has not been tried on a Beam Pro or the glasses yet.*

## Version 5.4.1: OPEN BUG — background not transparent on the Air 2 (not fixed yet)

On a real Air 2 + Beam Pro, the AR Preview showed a black background instead of the room. This
is **not fixed and not verified on hardware.** See
[docs/AR_HARDWARE.md](docs/AR_HARDWARE.md#open-bug-v540-reported-on-a-real-air-2--beam-pro-background-not-transparent).
* **Confirmed cause, removed:** in mirror mode, the AR Preview sent its grey side panel and rail
  to the glasses. It now starts full screen, with only the gates on black.
* **New: glasses transparency test.** Two 3D poles, three rendering methods (GL opaque black,
  plain view black, GL alpha 0). It reads back each rendered frame to show it is pure black,
  and records your answers. The AR Preview switches method only after you confirm on the glasses
  that the room is visible.
* **Unity scenes** now clear to black with alpha 0 (unbuilt, untested).
* An additive display cannot block light. If the room is fully invisible, check for the
  light shield, the dimming setting and the room lighting first.

## Version 5.4: AR hardware validation and improvement

APKs: `dist/SkiGateHud-v5.4.0-release.apk` (and `-debug`). Full details: [docs/AR_HARDWARE.md](docs/AR_HARDWARE.md).

> **Not tested on the hardware.** Nothing in this version has been run on a Beam Pro or Air 2.
> No device was available, and the emulator could not start on the build machine (no KVM).
> Tested here means: 164 Android unit/Robolectric tests, software renders of the exact frames
> sent to the glasses, and the Unity C# compiled plus 21 tests under `dotnet test`. Use the new
> tools below to check the glasses yourself, standing still.

* **AR calibration** (AR Preview → Calibrate, or Settings): a stationary pattern on black with a
  horizon line, centre cross, one red gate at 5, 10 or 20 m, and ground bars every 5 m. You can
  adjust the centre, the left/right eye offset (SBS), horizon roll, gate size and gate distance,
  then save, undo or reset. The AR Preview applies the saved values. They are chosen by eye; it
  adds no tracking.
* **AR diagnostics** (AR Preview → Diagnostics, or Settings) shows, each with its source:
  * displays as Android reports them, plus USB devices;
  * rendering mode, GL renderer and measured fps;
  * tracking capabilities, stated as limits (no glasses IMU on Android, no world lock, no anchors);
  * GPS accuracy and compass accuracy as reported;
  * the current AR viewpoint.

  A **see-through checklist** records your own answers (real world visible, black transparent,
  red and blue visible, no opaque box, both eyes, SBS fusing), labelled "reported by you".
* **3D course inspection** (AR Preview → Inspect the course in 3D): Overview, Side, From start,
  From finish and gate-by-gate views on the lidar terrain. Gate numbers, colours, elevations,
  spacing and drop are shown, and gates outside mapped runs are flagged with an amber ring.
* **Better AR positioning:**
  * the pitch is aimed at the visible gates;
  * gates whose base is hidden behind a rise are reported;
  * apparent gate width includes foreshortening;
  * the calibration's distance offset and size are applied.

  The view is still **HEAD-RELATIVE · NOT WORLD-LOCKED**.
* **Unity viewer**, corrected claim: it is *written to use* the Air 2's 3DoF head rotation
  through the XREAL XR plugin, but it has never been built or run on the glasses. v5.4 improves
  it:
  * gates stand at their lidar elevations;
  * it uses GS gate panels and reads the course start and finish;
  * it can be started from AR Preview → **Open in Unity viewer (3DoF)**, which passes the course.

  If it isn't installed, the app says so.

![calibration pattern, side by side](docs/img/ar_calibration_pattern_sbs_render.png)

## Version 5.3: real ski hill AR course generator

The workflow: open the **3D Mountain** (Buck Hill on real lidar), pick a start and a finish,
choose the number of gates, and **generate** a terrain-following slalom. Check it in the
**course preview** and save it. Then view the red and blue 3D gates in the **AR Preview**, on
the Air 2's see-through display. Full details:
[docs/COURSE_GENERATOR.md](docs/COURSE_GENERATOR.md).

* **Six tabs:** Home · 3D Mountain · Course Creator · AR Preview · Run History · Settings.
  Live Run and the Gate Editor are still there (Home and Settings).
* **Terrain:**
  * USGS 3DEP 2022–23 lidar (default), plus the new **Minnesota DNR 2011 lidar**, selectable in
    Settings;
  * the two agree to 0.39 m RMS over the ski area;
  * tap any spot for its coordinates, elevation, slope and nearest run;
  * 5 m elevation contours;
  * OpenStreetMap runs and lifts with mirror fallback.
* **Generator:**
  * difficulty presets (Easy, Medium, Slalom, GS);
  * gate count or spacing, course width, gate width, course length, colour order;
  * gates follow the terrain;
  * gates are checked against mapped runs and pulled onto them, or reported. Without run data
    the check says "not done", never "passed".
* **Preview before saving:**
  * every gate with its number, colour, coordinates, elevation, spacing and height change;
  * start, finish, length, drop and steepest section;
  * a rotating 3D view.
* **AR Preview:**
  * true-size 3D gates from a viewpoint on the terrain, on pure black (transparent on the
    glasses);
  * gates behind the slope are hidden;
  * optional side-by-side stereo;
  * a one-line HUD.
  * Clearly labelled **HEAD-RELATIVE · NOT WORLD-LOCKED**: the Air 2 gives this Android app no
    head tracking, and world-locking needs 6DoF glasses.
* **Course best times:** gate 1 → last gate, estimated from GPS, ± one fix interval. Only runs
  that came near every gate in order count.
* **Not tested on a Beam Pro or Air 2.** No emulator was available for this build (no hardware
  virtualisation). Checks were unit and Robolectric tests, plus a software render of the AR
  frame data:

![AR preview frame data, software render](docs/img/ar_preview_start_render.png)

## Version 5.2: real gates (survey, estimate, plan) and after-run review

The app now maps **physical gates**, not only imaginary ones. It shows, for every gate, how well
its position is known. Full explanation, error budget and hardware levels:
[docs/REAL_GATE_ALIGNMENT.md](docs/REAL_GATE_ALIGNMENT.md).

* **Survey gate where I stand** (Hill Map):
  * stand at the real pole; the phone averages 20 GPS fixes;
  * the gate is stored with its uncertainty: **✓ verified on site** at ±5 m or better, **≈ low
    accuracy** above that;
  * tapping the map gives **~ estimated on map** (error unknown);
  * generated gates are **○ planned**.
* Sources and survey records are saved in the course GPX. Moving a surveyed gate by hand turns it
  into an estimate.
* **Camera preview:**
  * the error shown combines your GPS, each gate's own uncertainty and the heading;
  * **Align on a real gate** measures the heading by sighting a surveyed pole, instead of
    assuming the compass is ±10°.
* **Run History → Track vs course:** per gate, closest approach, side, and combined error. It
  never says "passed" or "missed"; a side is called only when it is clear of twice the error.
  You can compare a run with any saved course.
* **Glasses (Unity):** reads the gate source and dims estimated and planned gates.
* **What it can't do:** with phone GPS, a compass and the Air 2's 3DoF tracking, markers are
  metres off. Putting a marker *on* a real pole needs 6DoF glasses with cameras (Air 2 Ultra, or
  the One series with the Eye camera), registered to surveyed reference points, and possibly an
  RTK receiver. **None of this has been verified on XREAL hardware.**

## Version 5.1: see-through display test (do this first on the glasses)

Before any more glasses features, the transparent background and real-size 3D poles must be
confirmed **on the Air 2 and Beam Pro**. Full guide and checklist:
[docs/SEE_THROUGH_TEST.md](docs/SEE_THROUGH_TEST.md).

* **Unity + XREAL SDK test scene** (*Ski Gates → 0. Create See-Through Test Scene*):
  * camera clears to **(0,0,0,0)**, matching XREAL's own `XR Interaction Setup` prefab (Solid
    Color, black). Black adds no light on the Air 2, so the real world stays visible;
  * one red and one blue lit 3D pole, Ø 27 mm × 1.80 m, floating 3–12 m ahead;
  * true stereo and 3DoF head rotation;
  * an on-glasses self-check of background, scene content, the provider's `displayOpaque`, stereo
    eye separation, head tracking, and whether the glasses support position tracking (asked
    through the XREAL SDK).
* **Native test** (Home → *Glasses see-through test*): the same poles on pure black through plain
  Android (same image to both eyes, no head tracking). A pixel self-check proves that everything
  except the poles is exactly (0,0,0).
* **Live Run:** when the glasses are a separate presentation display, the black glasses HUD opens
  there automatically.
* **Not anchored.** The Air 2 is 3DoF, and GPS cannot pin a gate to a spot. Stationary use only.
* **Not yet tested on hardware** (I have none). §5 of the guide is the checklist to fill in.

## Version 5.0: Buck Hill 3D map

The **Hill Map** (rail item, and *Buck Hill map* on Home) is now the main way to plan a course. It
shows Buck Hill in Burnsville, Minnesota, in 3D, built from real data. Details of the sources,
licences and checks are in [docs/BUCK_HILL_DATA.md](docs/BUCK_HILL_DATA.md).

| | Source | Status |
|---|---|---|
| Terrain | USGS 3DEP **1 m lidar** (flown 2022–23), resampled to 0.85 m tiles | **Built into the APK**, works offline. Summit 369.2 m, base ≈ 301.6 m. Agrees with AWS Terrain Tiles within 0.30 m RMS |
| Runs and lifts | OpenStreetMap (ODbL) via the Overpass API | **Downloaded on the phone** (*Download runs*, needs internet once), then cached. Not bundled: overpass-api.de was unreachable from the build environment, so nothing is shown until you download it, and nothing is invented |
| Trail names | OSM tags only | Unnamed runs stay unnamed. The resort's drawn trail map is not copied |

**Map controls:**
* one finger pans; two fingers pinch to zoom, twist to rotate, and slide up or down to tilt;
* *Reset view*, *Top*, *Fall line* and *Course* views;
* the north arrow turns with the view;
* the scale bar is measured at the screen centre.

**Creating a course from two points:**
1. *Set start*, then tap the hill; *Set finish*, then tap the hill.
2. Choose the settings:
   * gate count **or** spacing (each shows the other);
   * course width;
   * gate 1 red or blue, left or right;
   * *Swap direction*;
   * *Follow mapped runs* (once runs are downloaded).
3. *Generate course*. The course line is a least-cost path over the lidar terrain: it avoids
   climbing and traversing and stays on mapped runs when they are loaded. Gates are spaced along
   that line, alternating sides. On Buck Hill, summit → base gives 343 m of line with a 67.6 m
   drop and no climbing.
4. Edit the gates:
   * drag a gate to move it;
   * *Add gate* inserts one in course order;
   * *Delete gate* removes the selected one;
   * every gate shows its lidar elevation in the list.
5. *Save course*. *Saved courses* lets you open or delete one. The start, finish and course line
   are saved in the GPX as well.

**What the map shows:**
* start and finish arches, numbered red/blue gates, and the white course line;
* racing poles drawn to scale: 27 mm, 1.8 m, hinge and panel. They are enlarged when you zoom
  out, so they stay visible;
* total line length, gate-to-gate length, elevation change, and average and steepest pitch.

**GPS on the map:**
* your position with its accuracy circle;
* heading: GPS course when moving, otherwise the compass, labelled as ±10° or worse;
* the ground elevation at your position from the lidar, and the GPS altitude.
* Anything worse than ±5 m is flagged as *too inaccurate to place or find a gate*. GPS is never
  used to place gates.

**Camera preview (approximate):** a saved course drawn over the live Beam Pro camera image.
* Placement comes from GPS (or *I'm standing at the start/finish*), the compass and the lidar
  heights.
* It shows an alignment label, the expected sideways error, and error bands around the gates,
  plus a ±2° compass correction.
* It is **not anchored**: nothing is tracked in the image, and the Air 2 is 3DoF only (see
  [docs/V5_FEASIBILITY.md](docs/V5_FEASIBILITY.md)).
* It is hidden while you are moving.

**Kept from earlier versions:** the v4 course editor (now *Gate Editor*), Live Run recording and
the HUD, Run History, the camera planner, and AWS terrain for every other hill.

> This is a **virtual course-planning and visualisation tool**. Test it standing still. Don't use
> the display as guidance while skiing, and don't set up a real course without the ski area's
> permission.

## Version 4.0: real terrain, clearer GPS, simpler HUD

Version 4 improves the v3 app; nothing working was removed. Before coding I wrote
[`docs/V4_ASSESSMENT.md`](docs/V4_ASSESSMENT.md): what works, what is simulated, and the four
problems from the walkthrough investigated one by one.

### Real 3D ski hill

* **Real elevation data.** The hill is now drawn from the public **AWS Terrain Tiles** dataset
  (Terrarium PNG tiles, decoded as `R·256 + G + B/256 − 32768` m, from the tilezen/joerd
  format docs). This replaces the flat tilted plane.
  * The app downloads the tiles around a course once and **caches them on the device**, so the
    hill works offline afterwards.
  * The mesh shows the **slope shape** with lighting, **contour lines every 10 m** (bold every
    50 m) and steep ground shaded darker.
* **Your GPS position** is a **"You"** pin with its accuracy ring. A Wi-Fi/cell position is
  labelled *approximate*.
* **Views.** Drag to rotate and pinch to zoom. Preset chips on the view: **Overview, Side,
  Top, From start**.
* **No internet and no cache?** The editor says *Terrain not loaded (reason) · flat plane shown,
  estimated* and falls back to the v3 plane. It never makes up ground.
* **Accuracy:**
  * The tile grid is ~3 m at z15, but the source data is often coarser (≈25–30 m EU-DEM in much
    of Europe).
  * It shows the **shape of the hill**, not snow, moguls or the exact piste surface.
  * Gate positions are GPS coordinates (± metres).
* **Not claimed:** nothing is anchored to the real slope in AR. The terrain is a model.
* Data sources and the required attribution are under **Course Setup → Terrain → Sources**.

| Course Setup on real terrain (demo course on a real ~20° slope) | Top view |
|---|---|
| ![](docs/images/v4_course_setup_terrain.png) | ![](docs/images/v4_course_setup_top.png) |
| Gate 7 dragged along the terrain | 3D course view on the same terrain |
| ![](docs/images/v4_drag_gate.png) | ![](docs/images/v4_course_view_terrain.png) |

### Course creation on the terrain

* **Add gates**, then tap the snow. A ray is cast onto the real terrain surface, not a plane.
  Gates are numbered and alternate **red/blue**.
* Tap a gate to select it, then **drag it along the terrain**. You can also delete it or turn
  the whole course.
* An empty course opens **looking down the real fall line**, so you can see which way is
  downhill.
* The panel shows:
  * **gate count** and **course length**;
  * the **elevation drop from terrain data**, plus **start and finish elevation** above sea
    level;
  * the **average slope**.

  A course that goes uphill is named as such. The slope buttons are disabled while real terrain
  is used.
* **Save / Load / New** as before.
* The demo course now sits on a real slope near St. Anton, chosen from the DEM for an even ~20°
  fall line. Its start altitude (≈2136 m) is the DEM value. The old one was invented and sat in
  the valley.

### Live Run

New tiles: **Heading**, **GPS accuracy** and **GPS connection**.

* **Heading** is the receiver's direction of travel, shown only while moving (≥5 km/h) and only
  when the receiver reports a bearing. It is not where you are facing.
* **GPS accuracy** is the 68% radius, with the fix grade.
* **GPS connection** shows *GPS / Searching / Approx. / Lost / Off*, satellites used/visible and
  the cause. Tap it for the raw facts.

Every value shows `--` and the reason when there is no sensor reading. Elevation and descent stay
marked **≈ estimate**.

![Live Run](docs/images/v4_live_run.png)

### Glasses HUD: five things only

**Speed** (largest), **run timer** (with a recording dot), **course name**, **≈ Gate N/M**
(estimated from GPS position, never "passed") and a **GPS dot**. Everything else is black, which
is transparent on the Air 2. There are no arrows, no gate guidance and no animation.

![Glasses HUD](docs/images/v4_glasses_hud.png)

### The four problems in the walkthrough

| Seen in the recording | Cause found | What v4 does |
|---|---|---|
| **GPS: no signal** | v3 showed one message for three cases: no receiver, receiver not seeing satellites (indoors), location off | A **GPS diagnosis** names the cause, e.g. *Approximate location only*, *Location is off*, *No satellites: indoors?*, *Searching (3 visible, 0 used, best 18 dB-Hz)*. It is based on permission precision, the location setting, GNSS hardware, providers, satellites and signal strength, and time searching. Each cause comes with one action (grant precise location, open settings, go outside). Tap for the raw facts |
| **Approximate location** | (a) Android 12+ **Approximate** permission: Android blurs the position on purpose. (b) A Wi-Fi/cell fix. v3 also listened to only one provider | Approximate-only permission is detected, and the app offers the **Precise** upgrade. Network location is now heard as well, but it is **shown as approximate and never used for speed, distance or recording** |
| **Room camera view** | The camera planner shows the real back camera; indoors that is your room | Labelled **LIVE CAMERA**, *for use on the slope; indoors you will see your room* |
| **Indoor simulation** | The labelled V1 simulated slalom looked like the main feature | Renamed **Indoor demo (simulated)**, moved to the end of *Tools*, and its banner says *simulated course, not your hill* |

### Polish

* One race palette:
  * **gate red/blue** are also the status red/blue;
  * **green** = working/measured;
  * **amber** only for limited accuracy or an estimate;
  * neutral greys for everything else.
* Larger, clearer view controls on the 3D scene.
* Shorter notes under the tiles.
* *More* is renamed **Tools**.

![Home](docs/images/v4_home.png)

### Checked on the emulator (v4.0.0 debug APK, Android 11, injected stationary GPS)

* **Terrain:** the emulator has no route to the internet, so real z15 tiles downloaded in the
  dev container were placed in the app's tile cache. That tests the **offline-cache path**. The
  download path is covered by JVM tests with a fake server, and the tile URL was checked from
  the container.
* **Course Setup:**
  * the demo course showed *Elevation drop 119 m (terrain data) · start 2125 m · finish 2006 m ·
    20° average*;
  * tapped gates landed on the surface;
  * dragging gate 7 moved it along the terrain (length 325 → 451 m);
  * the Top / From start presets worked.
* **Live Run and HUD** as in the screenshots above. The 3D course view showed the same terrain.
* **Speed of the terrain mesh build:** on this **unaccelerated** emulator it took 20–40 s. It
  runs off the main thread, and the old view stays usable meanwhile. Expect about a second on
  real hardware. That is **not measured on a Beam Pro**.
* Not testable here: real GNSS on the Beam Pro, the Air 2 optics, live tile download on the
  device.

### Tests

* **128 JVM tests** (89 core + 39 app), all passing; lint has no errors.
* New in v4:
  * GPS diagnosis (4);
  * terrain maths against a **real Terrarium tile** (6): tile maths, decoding, DEM sampling,
    slope and fall line, mesh winding and holes, ray-to-terrain hits;
  * screen tests: approximate permission and network fix (1); the editor on synthetic terrain
    and the offline fallback (2).

---

## Version 3.0: redesigned interface

Version 3 reorganises the app into **four sections** on a left navigation rail: **Home**,
**Course Setup**, **Live Run** and **Run History**. They use one dark, high-contrast design with
large buttons and big numbers. **Nothing working was removed:** GPS recording, the 3D course
view and replay, the GPS course tools, GPX import/export, the camera planner and the V1 indoor
simulation are all still there (under *More* on Home, or *More tools* in Course Setup).

The colours mean the same thing everywhere: **green** = GPS working / measured,
**yellow** = limited accuracy or an **estimate (≈)**, **red** = unavailable.

![Home](docs/images/v3_home.png)

| Section | What you see and do |
|---|---|
| **Home** | Current **ski hill** (typed by you, or taken from a saved course: the app has no map database), **GPS status** with accuracy and satellites, **location status** (unknown / approximate / located / *at your course*), **selected course** (gates, length, ≈ drop), **total runs** and the last run date. Two big buttons: **Quick Start Run** (starts recording at once and opens Live Run; GPS joins as soon as it has a fix) and **Course Setup**. *More*: camera planner, 3D course view, indoor simulation, device check |
| **Course Setup** | A **3D editor** of the course on a model of the hill. Drag to turn the view, pinch to zoom. **Add gates**, then tap the snow: gates are numbered and alternate **red/blue**. Tap a gate to select it, **drag it to move it**, delete it. **⟲ ⟳** turn the whole course (direction shown as a compass bearing). **− / +** set the hill steepness. **Preview** flies along the course. **Save / Load / New** (new at your GPS position, or in a labelled practice area). Shows **number of gates, course length and elevation change** with its source |
| **Live Run** | **Speed** (largest), **run time**, **max** and **average speed**, **distance**, **elevation**, **vertical descent**, **GPS accuracy/status**, **course name** and an **estimated course-progress bar** with gate ticks. Each value says where it comes from: *Measured · GPS Doppler*, *Calculated from GPS track*, or *≈ estimate*. **Start / Pause / Resume**, **Stop & save**, **Glasses HUD** |
| **Run History** | Every run as a card: **date, ski hill, duration, max speed, avg speed, distance, vertical descent**, with *LOW GPS* and *SIMULATED* badges. **Personal bests**, a **progress chart** (max speed, avg speed, distance or descent per run) and **Compare**: pick two runs to see them side by side with the change. Tap a card for the route map, statistics and 3D replay |

| Live Run while recording (emulator, injected GPS) | Course Setup: 3D editor |
|---|---|
| ![](docs/images/v3_live_run.png) | ![](docs/images/v3_course_setup.png) |
| **Run History** with a comparison | **Glasses HUD** (black is transparent on the Air 2) |
| ![](docs/images/v3_history.png) | ![](docs/images/v3_glasses_hud.png) |

### Honest numbers: measured vs estimated

* **Speed** is shown only from a current fix of ±15 m or better, otherwise **--** with the
  reason. It is labelled *Measured · GPS Doppler*, or *Calculated from GPS positions* (yellow)
  when the receiver gives no Doppler speed.
* **Max speed** counts only fixes that were accurate enough. **Average speed** is distance ÷ run
  time. It appears after 5 s with a usable fix.
* **Elevation** and **vertical descent** come from GPS altitude, which is 2–3× less accurate than
  the position. They are always shown with **≈** and the vertical accuracy when the receiver
  reports it. Descent ignores ups and downs under 5 m.
* **Course progress** is the nearest point on the gate-to-gate line, so it is an **estimate**
  (≈ gate N of M, GPS ±). It is never shown as a gate being passed, and it reads *unknown* without
  a usable fix or more than 60 m from the course.
* **The hill in Course Setup** (v3; in v4 it is real terrain when it can be loaded, and this
  plane is the labelled fallback) is a **flat tilted plane**, not terrain. Its slope is either your
  setting (labelled *your estimate*) or a plane fitted through the GPS altitudes saved with 3+
  gates (*from GPS altitude ±*). With neither, it is drawn flat and the elevation change reads
  *unknown*.
* **Personal bests and charts** leave out runs with poor GPS (fewer than 70% of fixes at ±15 m or
  better) and simulated demo runs.

### Glasses HUD (XREAL Air 2)

*Live Run → Glasses HUD.* It shows only **speed, run timer, course name, an estimated progress
bar and GPS status**, in one corner, using at most about 30% of the width and 28% of the height.
Everything else is black, which is transparent on the Air 2's see-through display. There are no
gate directions, no flashing and no animation. Tap to close; long-press to move it to another
corner.

* The Air 2 is **3DoF only**, and in this mode it is a head-locked screen, so the HUD stays fixed
  in your view and needs no tracking. It is not anchored to the slope.
* If Android exposes the glasses as a separate **presentation display**, the HUD goes there and
  the Beam Pro screen stays as the controller. Otherwise (mirror mode) the Beam Pro window itself
  becomes the HUD.
* **Safety:** the HUD is for glances while standing, on the lift, or between runs. Don't watch it
  while skiing. The run records with the screen off in a pocket either way.

### Checked on the emulator (v3.0.0 debug APK, Android 11, injected GPS)

* **Home** showed GPS *Good ±5 m*, location *At your course* (≈24 m from the course line), the
  selected course (14 gates, 325 m), the run count and the hill name typed in the dialog.
* **Course Setup:** setting 19° gave *Elevation change ≈107 m (estimate from slope)*. Tapping
  gate 8 selected it and dragging moved it (length 325 → 407 m). With the last injected fix
  still moving at 9 m/s, the editor hid itself (*Course view hidden while moving*). It came back
  after a stationary fix.
* **Live Run:** a 20 s injected descent at 9 m/s showed 32 km/h *Measured · GPS Doppler*,
  180 m, ≈41 m descent (45 m injected; drops under 5 m are filtered), *≈ gate 7 of 14 · 50 %*.
  **Glasses HUD** opened as the corner block shown above.
* **Run History:** the run saved with its hill. Personal bests, the chart and the two-run
  comparison worked. It flagged *Different courses* because the older run had no course.
* Not testable here: real GNSS reception, the Air 2 optics, and whether the Beam Pro exposes a
  presentation display (the HUD falls back to mirror mode).

### Testing (stationary)

All development and testing were done indoors, standing still. GPS movement was injected on the
emulator (`adb emu geo fix …`) and in JVM tests (Robolectric `LocationManager` shadow). See
*§5 What was tested* for the earlier versions; v3 adds 11 core tests (hill model, course
summary and progress, descent, run comparison, editor maths, GPX hill/slope) and 4 screen tests
(`RedesignSmokeTest`: Home status and Quick Start; Live Run measured/estimated labels; history
loading and comparison; editor add/move/rotate/slope/save, including screen ↔ hill picking).

## Version 2

Version 2 adds two connected systems to the V1 app, which is still included.

* **System A, real ski tracking:** live GPS speed (km/h), distance, elapsed time, a GPS
  accuracy indicator, run recording (works with the screen off), post-run statistics, and the
  route on an OpenStreetMap map.
* **System B, AR visualisation:** red/blue slalom gates placed by **geographic coordinates**,
  real-time 3D course (OpenGL ES 3.0), overview / stationary look-around / post-run 3D replay,
  orientation tracking where the hardware allows it.

**Read first:** [`docs/COMPATIBILITY_V2.md`](docs/COMPATIBILITY_V2.md) is the technical
compatibility report written before the V2 changes. It has the sources and the reasoning.

## What works on XREAL Air 2 + Beam Pro, and what needs an upgrade

| Feature | Air 2 + Beam Pro today | Notes / upgrade path |
|---|---|---|
| GPS location, speed, distance, recording | ⚠️ **Only if the Beam Pro has a GNSS receiver.** Public specs list none for the Wi-Fi model. The app checks at runtime (**Device check** on the home screen) | Record on **any Android 10+ phone with GPS** (same APK), or pair a **Bluetooth GNSS receiver** (its fixes are accepted and labelled EXTERNAL). Then copy the GPX run to the Beam Pro to review it |
| Elapsed time, accuracy indicator | ✅ | Shows *NO GNSS* when there is no receiver |
| Post-run statistics, route map, 3D replay | ✅ for any recorded or imported GPX run | The map needs internet for OpenStreetMap tiles; the route draws anyway |
| Real-time 3D red/blue gates, course editor, geo positioning, 3D course | ✅ | The native app draws on the Beam Pro screen, which it shows in the glasses |
| Head orientation tracking | ⚠️ **3DoF (rotation) only**, through the **Unity/XREAL build** (Air 2 IMU). The native app uses the **Beam Pro's own** rotation sensor | No 6DoF on Air 2. Needs **Air 2 Ultra**, or XREAL One + Eye |
| Live camera course planning (v2.1) | ⚠️ **Prototype.** Beam Pro back camera through standard Android CameraX, gates drawn over it, aligned while you **turn** (rotation sensor). Camera access while the glasses are in use is checked on the device, not documented | Gates that stay put while you **walk** need ARCore (the app checks support) or 6DoF glasses. See [`docs/CAMERA_AR_FEASIBILITY.md`](docs/CAMERA_AR_FEASIBILITY.md) |
| Spatial anchors / gates pinned to the real slope | ❌ **Not possible.** The Air 2 has no cameras, and the Beam Pro cameras are not exposed for tracking by any XREAL API | Needs Air 2 Ultra (or One + Eye). The closest supported option is GPS geo-referencing in a model view, plus one-time compass north alignment (Unity) |

## Install

`dist/SkiGateHud-v7.0.0-release.apk` (or `-debug`). It is the same APK for the Beam Pro and for
a GPS phone. It installs over v2.x and keeps your runs and courses.

```bash
adb install -r dist/SkiGateHud-v7.0.0-release.apk
```

The first launch shows a safety notice. Tap the **GPS** tile on Home (or *Quick Start Run*) to
allow location; on Android 13+ also allow notifications, which the recording service needs.

## The V2 screens

V3 renamed these: the dashboard is *Live Run*, Runs is *Run History*, and *Gate courses* is *More tools → GPS & GPX* in Course Setup.

![Home screen with device check (emulator)](docs/images/v2_home.png)

These are screenshots of `SkiGateHud-v2.0.0-debug.apk` on an Android 11 emulator. GPS fixes
were injected through the emulator console (10 m/s down a 170° bearing), so the numbers are
not from a real slope.

| Dashboard, recording (36 km/h Doppler, ±5 m) | Run statistics and route (tiles blank: no internet on the emulator) |
|---|---|
| ![](docs/images/v2_dashboard.png) | ![](docs/images/v2_run_detail.png) |
| **3D course view, OVERVIEW** (DEMO course, 14 gates) | **LOOK AROUND** from the GPS position, turned by the device rotation sensor |
| ![](docs/images/v2_course_view.png) | ![](docs/images/v2_look_around.png) |
| **3D REPLAY** of the recorded run | JVM preview render of a replay with gates |
| ![](docs/images/v2_replay_recorded.png) | ![](docs/images/v2_preview_replay.png) |

| Screen | What it does |
|---|---|
| **LIVE GPS DASHBOARD** | Big live **GPS speed** (km/h). Shows Doppler speed from the receiver, or position-derived speed when Doppler is missing. **Never simulated**: "--" plus the reason when there is no usable fix. Also **ELAPSED** time (monotonic clock, pauses excluded), **DISTANCE** (jitter-filtered), **MAX**, the **GPS pill** (GOOD ≤5 m / FAIR ≤15 m / **INSUFFICIENT**, STALE, NO FIX, NO GNSS) with satellites used/visible, provider and fix age, the **current course**, and the **recording status** (NOT RECORDING / ● REC / PAUSED / SAVED). Buttons: **START REC / PAUSE / RESUME**, **STOP & SAVE** |
| **GATE COURSES** | Create a course **from your position** (fall-line bearing from the device compass, gate count, spacing, zig-zag offset, gate width). **ADD GATE AT MY POSITION** stands you at each gate spot and averages 5 fixes of ±10 m or better. Also remove last gate, select, delete, a **labelled DEMO course** (sample coordinates), and **import/export GPX** (waypoints that open in any GPS tool) |
| **3D COURSE VIEW** | Live OpenGL view of the selected course. **OVERVIEW**: drag to orbit, pinch to zoom. **LOOK AROUND**: stand still; the view turns with the device's rotation sensor (true north via magnetic declination), or by drag. **REPLAY**: a recorded run through the course with play/pause, 0.5–4× speed and a scrubber. **Hidden above 5 km/h** of live GPS speed |
| **RUNS · MAP · REPLAY** | Saved runs (GPX), **IMPORT GPX** (runs from other apps or another phone), and **CREATE DEMO RUN (SIMULATED)**, which is clearly labelled. A run's page has statistics, the **OpenStreetMap route coloured by speed** with gates, start and end, **3D REPLAY**, **EXPORT GPX** and DELETE |
| **INDOOR SIMULATION (V1)** | The original interactive slalom simulation (steering, cleared/missed gates), unchanged |

**Post-run statistics:** duration, moving time, distance, max speed, average and average moving
speed, descent and altitude range (GPS altitude, marked ±), GPS point count with the % usable,
and median accuracy. A **LOW GPS QUALITY** warning appears when fewer than 70% of fixes were
±15 m or better.

## How to test each V2 feature

Watch the state log while testing:

```bash
adb logcat -s SkiGateHud
```

Each dashboard line shows `rec=… time=… dist=… speed=… src=DOPPLER|POSITIONS gps=GOOD|FAIR|INSUFFICIENT acc=… points=…`.

**Indoors, no GPS needed:**

1. **Device check** (home screen): what this device has (GNSS, providers, rotation sensor,
   displays) and what it can't do (6DoF, anchors).
2. **GATE COURSES → DEMO COURSE**, then **VIEW IN 3D**. Red and blue gates alternate, face the
   course direction, and stand on a 10 m grid with a yellow north arrow. Try OVERVIEW
   (drag/pinch) and LOOK AROUND (turn the device, or drag with SENSOR: OFF).
3. **RUNS → CREATE DEMO RUN (SIMULATED)**, then open it. Check the statistics (marked SIMULATED),
   the map route coloured by speed, and **3D REPLAY** (play/pause, 1×/2×/4×/0.5×, scrubber).
4. **GPX:** EXPORT a course or run, then IMPORT it back. It also opens in desktop GPX tools.

**Outdoors, standing still (GNSS needed):**

5. Open the **dashboard** with open sky. The pill goes NO FIX → FAIR/GOOD with ±m, the satellite
   count rises, speed reads **0**, and distance doesn't creep while you stand still.
6. Walk under a roof or next to a building. The pill turns **INSUFFICIENT**, speed reads **"--"**
   and the message gives the reason.
7. **GATE COURSES → NEW FROM MY POSITION** (point the device downhill: the bearing is filled in
   from the compass). Or walk to each gate spot and use **ADD GATE AT MY POSITION**. Then
   **LOOK AROUND** from where you stand: you are the green marker with your accuracy ring
   (visible in OVERVIEW).

**Recording a run (device in a pocket, screen off):**

8. Dashboard → **START REC**, lock the screen and ski. The notification shows time and distance.
   Afterwards: **STOP & SAVE**, then **RUNS**, then the run page for statistics, map and 3D replay.
   **PAUSE** while you ride a lift: paused time and the lift ride are excluded.
9. While moving, open **3D VIEW**: it is replaced by "Course view hidden while moving".

**Glasses (Unity build, 3DoF head tracking; written for it but never run on the glasses, see
docs/AR_HARDWARE.md):** use AR Preview → *Open in Unity viewer (3DoF)* (v5.4), or export the course
GPX and copy it to the Unity app's data folder as `course.gpx`. Open the **Geo Course Viewer** scene (menu
*Ski Gates → 2b*), hold the Beam Pro pointing where you look and tap to align north. Head
rotation from the Air 2 then looks around the course (§3).

## Camera course planner (prototype, v2.1)

**Read first:** [`docs/CAMERA_AR_FEASIBILITY.md`](docs/CAMERA_AR_FEASIBILITY.md) checks what
this hardware can and cannot do. It was written before this feature was built.

Home → **CAMERA PLANNER** shows the Beam Pro's **back camera** live, with virtual red/blue gates
drawn over it. It is for planning a course **while standing still**.

| Planner on the emulator: live back camera (the emulator's synthetic test pattern) with 4 tapped gates at 13–30 m | GLASSES VIEW: full screen, no controls |
|---|---|
| ![](docs/images/v21_camera_planner.png) | ![](docs/images/v21_glasses_view.png) |

| Do this | What happens |
|---|---|
| Stand at your planning spot, point the camera at the slope | Live camera picture. The dashed yellow line is the level horizon |
| Set **HEIGHT** (camera above the snow) and **SLOPE**; point downhill and tap **DOWNHILL = WHERE I POINT** | This is the ground model that turns a tap into a distance. A wrong value makes gates nearer or farther than intended |
| **Tap the snow** | Adds a gate there (alternating red/blue), numbered, with its distance |
| Tap a gate / **drag** it | Selects it / moves it over the snow |
| **COLOUR**, **▲ EARLIER**, **▼ LATER**, **DELETE**, or tap a row in the list | Recolour, reorder, delete, select |
| Turn the camera left/right/up/down | Gates stay on the same spot of the picture (rotation sensor). **ALIGN ◀ ▶** corrects compass error; **FOV − +** calibrates the lens if gates drift when you turn |
| **SAVE / LOAD / NEW** | Layouts are `.camcourse` text files (gates in metres from you, the ground model, and the GPS position if available) |
| **GLASSES VIEW** | Camera and gates full screen, no controls, for the Air 2 virtual screen. **EXIT GLASSES VIEW** or Back returns |

**What it is, honestly:**

* Camera access uses **standard Android CameraX**. XREAL's SDK has no API for the Beam Pro's
  cameras; its camera API is for a camera *on the glasses*, which only the XREAL One + Eye has.
* Gates are 3D points around **your standing spot**. They stay aligned while the camera
  **rotates**, because the Beam Pro's rotation sensor is used. **If you walk, they slide.**
  Nothing is anchored to the slope, and the screen says so.
* In the Air 2 you see a **flat window** with the camera picture. It is not overlaid on the real
  slope you see through the lenses: the Air 2 has no camera and only 3DoF rotation, so it cannot
  register anything to the terrain.
* Whether the Beam Pro lets third-party apps use its rear camera **while the glasses are in use**
  is not documented. The screen shows the camera state, and any error, in its bottom line and in
  logcat (`SkiGateHud`).
* Device check on the home screen lists every camera Android exposes (focal length, sensor size,
  logical multi-camera) and asks ARCore whether this device supports 6DoF camera tracking. If it
  says `SUPPORTED_*`, an ARCore-based tracker is the next step for gates that stay put while you
  walk (on the Beam Pro screen).
* The overlay hides above 5 km/h of GPS speed, like the 3D course view.

**Test it (stationary, indoors is fine):**

1. Home → read the **Device check**: `Cameras (Camera2)` and `ARCore` lines.
2. CAMERA PLANNER → allow the camera → the bottom line must say `LIVE`. If it says `FAILED`,
   `DISABLED BY DEVICE POLICY` or `NO back camera`, that line answers "can third-party apps use the
   camera in this mode".
3. Tap three spots on the floor → three numbered gates. Turn the device slowly: the gates should
   stay on their spots (small lag is normal). Walk two steps: they slide (expected).
4. Drag a gate, reorder with ▲/▼, recolour, delete. SAVE, NEW, LOAD → the layout comes back.
5. Connect the Air 2, open the app on the glasses screen, tap GLASSES VIEW.

## V2 architecture

```
android/core (pure Kotlin, JVM-tested)
  geo/Geo.kt           WGS84 haversine, bearing, destination; LocalProjection (east/north metres)
  geo/GeoCourse.kt     geo gate course (alternating colours, gate facing), generator, PositionAverager
  geo/Gpx.kt           GPX 1.1 read/write (runs = trk, courses = wpt), XXE-safe parser
  geo/GeoScene.kt      course → SceneFrame (rotated boxes); orbit / look / chase cameras
  geo/Replay.kt        run playback on its own timeline (pauses removed)
  geo/DemoData.kt      clearly-labelled SIMULATED demo course and run
  gps/GpsQuality.kt    GOOD / FAIR / INSUFFICIENT / STALE / NO FIX / NO GNSS
  gps/Tracking.kt      SpeedEstimator (Doppler, else positions ≥2 s; never simulated), DistanceAccumulator (jitter filter)
  gps/RunRecorder.kt   IDLE → RECORDING ⇄ PAUSED → STOPPED, monotonic time, segments
  gps/RunStats.kt      post-run statistics
  cam/CameraPlan.kt    v2.1: camera pose, pinhole view model, ground-plane model, gate quads, hit test, .camcourse format
android/app
  gps/LocationHub.kt   framework LocationManager (no Play services), GNSS status, mock → EXTERNAL
  gps/RecordingService foreground service (type location): records with the screen off
  gps/Storage.kt       GPX files in app storage, selected course
  HomeActivity, DashboardActivity, CoursesActivity, CourseViewActivity, RunsActivity, RunDetailActivity (osmdroid)
  OrientationTracker   rotation-vector sensor → (east, north, up), magnetic declination → true north
  cam/CameraPlanActivity  v2.1: CameraX back-camera preview + editor panel + save/load + glasses view
  cam/PlanOverlayView     v2.1: draws projected gates over the preview; tap/drag editing
  cam/CameraDiagnostics   v2.1: Camera2 camera list, device-policy block, ARCore availability check
  GateRenderer         unchanged GLES 3.0 renderer, generalised to any SceneFrame (rotated boxes, free camera)
unity/…/Core/GeoCourse.cs, Runtime/GeoCourseView.cs, Runtime/GeoViewerApp.cs   3DoF geo viewer for the glasses
```

---

## Indoor simulation mode (V1, still included)

> ⚠️ **Safety: simulation only.** This is an experimental prototype for **stationary, indoor use**
> (seated or standing still). Do **not** use it while skiing, walking, cycling or driving.
> The XREAL Air 2 has no outward-facing cameras: the app **cannot** see real gates, snow,
> terrain or your position. Everything shown is a simulated course.

An **interactive** slalom game. Alternating red and blue gates (each two poles plus a
horizontal panel) are rendered **live with OpenGL ES 3.0**, every frame, from the simulated
skier's position. **You steer** the skier through them (touch and slide, D-pad, keyboard or
gamepad). Each gate is judged **CLEARED** or **MISSED** the moment you reach it. A minimal HUD
shows speed, run time, gates cleared, missed gates, next gate colour and run status.

**There is no video in the app.** Nothing is pre-rendered. The run depends entirely on your
inputs (steering, speed, pause), and no two runs are the same.

![Live run on an Android emulator (real APK, real-time GL render)](docs/images/emulator_live_run.png)

*Above: a screenshot of `SkiGateHud-v1.1.0` running on an Android 11 emulator (2160×1080),
taken mid-run on the Advanced course with auto-steer on.*

| Course preview (beginner, start) | Course preview (advanced, running) |
|---|---|
| ![](docs/images/preview_beginner_start.png) | ![](docs/images/preview_advanced_running.png) |

Controller screen layout (Robolectric render, no GPU):

![](docs/images/controller_screen.png)

*The course previews come from the JVM preview renderer (`SceneProjectionTest`), which uses the
app's geometry, camera and shading. The controller screenshot is the app's real layout rendered
by Robolectric; the 3D view is black there because there is no GPU on the JVM.*

---

## 1. Compatibility findings (checked before choosing the architecture)

Sources: XREAL developer docs at `docs.xreal.com` (SDK 3.1.0 pages: *Getting Started*,
*Release Notes 3.0.0 / 3.1.0 / 3.1.9 Preview*, *FAQ*, *Design Guide → Displaying*), plus
the contents of the official SDK package `com.xreal.xr.tar.gz` 3.1.0, which I downloaded and
inspected.

| Topic | Finding |
|---|---|
| SDK | **XREAL SDK 3.1.0** (Nov 2025; 3.1.9 is a preview). It is a **Unity XR Plug-in** (`com.xreal.xr`, namespace `Unity.XR.XREAL`). There is no supported native Android/Kotlin API. The bundled `.so` files are Unity plug-in internals. |
| Unity versions | 2021.3 LTS, 2022.3 LTS, 6000.0 LTS, with Android Build Support. |
| Host device | **Beam Pro** is a tested host for SDK 3.1.0 (Samsung S24/S25 is the other option). |
| Glasses | **Air 2** = device category `XREAL_DEVICE_CATEGORY_VISION` → **3DoF** head tracking (rotation only). 6DoF needs Air 2 Ultra, or XREAL One + Eye. |
| Player settings | OpenGL ES3 only, IL2CPP, ARM64 (ARMv7 dropped), Android 10+ (API 29) minimum, Android SDK API 31+ installed, VSync off. |
| Input | The Beam Pro acts as a **virtual controller**. The SDK's Input System device `XREALController` exposes `TriggerButton`, `Primary2DAxis`, `ButtonId0`… The default on-screen layout is *Trigger touchpad*, *App* and *Home*. |
| Display | XREAL design guide: *"Whiter = occludes more … Black = Transparent"*. Both apps render on pure black. |
| Air 2 hardware | No outward-facing cameras, so no gate, terrain or position sensing. V1 is a simulation. |

### Architecture decision

* **Unity + C# is the right path for XREAL features** (3DoF head tracking, stereo rendering,
  Beam Pro virtual controller), because XREAL SDK 3.x supports only Unity.
* **But Unity cannot run in this build environment** (no Unity licence, and Unity's servers are
  unreachable), so a Unity APK can't be built or tested here.
* So Version 1 ships **two front-ends over the same, separately tested simulation design**:

| | A. Native Android app (`android/`) | B. Unity + XREAL SDK project (`unity/`) |
|---|---|---|
| Tech | Kotlin, OpenGL ES 3.0, plain Android SDK (no XREAL SDK) | Unity 2022.3 LTS, C#, XREAL SDK 3.1.0 |
| Status | **Built here. APKs in `dist/`.** 85 JVM tests pass (68 core + 17 app), lint has 0 errors, verified running on an Android emulator | C# **compile-checked here** against Unity reference assemblies; core tests pass. **You build the APK on Windows.** |
| Head tracking | None: the course is fixed in the view | 3DoF via XREAL (`XRInputSubsystem` "XREAL Head Tracking"), course recentred to where you face |
| Glasses output | Uses Android's **Presentation API** when the glasses appear as a secondary display; otherwise renders on the device screen (see §2.4) | Stereo rendering through the XREAL display subsystem |
| Controls | Touch steering, on-screen buttons, keyboard, gamepad, BT remote | Beam Pro virtual-controller gestures and keyboard (no steering yet: follows the racing line) |

---

## 2. A — Native Android app (ready to install)

### 2.1 Install

APKs are in `dist/`:

* `SkiGateHud-v5.2.0-debug.apk`: debuggable build
* `SkiGateHud-v5.2.0-release.apk`: optimised build, **signed with the Android debug key**
  (prototype only; sign with your own key before sharing)

On the Beam Pro: *Settings → About → tap Build number 7× → Developer options → USB debugging*.
Then from the Windows PC (Android SDK Platform-Tools installed):

```bash
adb install -r dist\SkiGateHud-v5.2.0-release.apk
```

You can also copy the APK to the Beam Pro and open it in the file manager (allow *Install unknown apps*).

### 2.2 Use (indoors, stationary)

1. In V2, open it from the home screen with **INDOOR SIMULATION (V1)**. Read the safety notice and confirm **"I understand: stationary use"**.
   The controls stay locked until you confirm.
2. **START** begins the run. Speed ramps up to the target speed, the timer counts, and gates
   come towards you.
3. **Steer:** touch the course area and slide. Left of centre steers left and right of centre
   steers right; the further out you touch, the harder you carve. Lift your finger to go straight.
   The indicator above the hint shows your steering.
4. Pass **between the poles** to clear a gate (green flash). Pass outside them and it counts as
   **MISSED** (red flash).
5. **AUTO STEER: ON** makes the skier follow the racing line by itself (hands-free demo or
   accessibility mode).
6. Other controls: **PAUSE / RESUME**; **RESET** (back to the start line); **− SPEED / SPEED +**
   (±5 km/h, limited per course); **BEGINNER / ADVANCED** (only when not running).
7. At the finish arch the status changes to **FINISHED**; **RUN AGAIN** restarts.

| Course | Gates | Spacing | Gate width | Gate offset | Default speed | Speed range |
|---|---|---|---|---|---|---|
| Beginner | 12 | ~16 m | 4.5 m | ±2.0 m | 25 km/h | 10–45 km/h |
| Advanced | 24 | ~11 m | 3.5 m | ±2.6 m | 45 km/h | 20–90 km/h |

Keyboard / gamepad / Bluetooth remote:

* `←`/`→` (D-pad) or `A`/`D`, or the left stick: steer
* `Space`/`Enter`/gamepad `A`/Play-Pause: start, pause or resume
* `R`/gamepad `B`: reset
* `↑`/`+` and `↓`/`−`: speed
* `C`/gamepad `Y`: switch course
* `S`: auto-steer on/off

The run auto-pauses when the app goes to the background.

**How the simulation works.** Forward speed comes from `SimulatedMotionSource`, which ramps
smoothly toward the target speed. Lateral motion comes from your steering. The fastest sideways
speed is 75% of the forward speed (at least 2.5 m/s), with about 0.15 s of edge response, and
the piste is ±12 m wide. The camera sits at the skier's position and yaws with the heading, so
the gates move across the view as you carve. Everything lives in `android/core` (pure Kotlin,
unit-tested). The app drives it once per display frame (`Choreographer`) and the GL thread draws
the latest snapshot.

### 2.3 HUD

Top: **run time** (left, live to 0.1 s); **speed in km/h** (centre, large); **gates cleared /
total** (right, flashes green on a clear) with **MISSED n** under it (turns red and flashes on a
miss). Centre: **status** pill (READY / RUNNING / PAUSED / FINISHED) and
`COURSE · SIM · MANUAL|AUTO`. Bottom: steering indicator, **NEXT GATE** colour swatch and name,
and the safety banner. In 3D, the next gate pulses gently and has a white bar on top. Distant
gates fade to black, which is transparent on the glasses.

### 2.3.1 How to test each feature

Live state log: connect over USB, then

```bash
adb logcat -s SkiGateHud
```

Every second (and on every button, key, gate and status change) the app logs one line, e.g.
`gate 3 RED CLEARED | status=RUNNING time=5.6 speed=45 target=45 steer=0.00 x=-3.26 cleared=3 missed=0/24 course=ADVANCED auto=true display=PHONE`.

| # | Feature | How to test | Expected |
|---|---|---|---|
| 1 | No video, live render | Start a run, then steer or change speed | The view reacts at once; every run differs |
| 2 | Real-time gates | Watch the course while running | Gates grow, slide past and leave the view; distant ones fade |
| 3 | Gates follow the skier | Hold a finger on the right side | The skier moves right, the view yaws, gates drift left; `x=` rises in the log |
| 4 | Speed | Tap **SPEED +** a few times while running | km/h ramps smoothly to the new target; gates approach faster |
| 5 | Timer | Watch TIME | It counts up in 0.1 s steps while RUNNING |
| 6 | Start / Pause / Resume / Reset | START, then PAUSE (wait 5 s), RESUME, then RESET | Paused: time freezes, speed eases to 0, status PAUSED. Resume: continues from the same time and gate. Reset: 0:00.0, READY, counters 0 |
| 7 | Beginner / Advanced | While READY, tap the course button | Gates total 12 ↔ 24, default speed 25 ↔ 45; the button is disabled while running |
| 8 | Red/blue alternate | Look at the gates, or the log | RED, BLUE, RED… and NEXT GATE alternates |
| 9 | Clear / miss | Run with no steering; then use AUTO STEER: ON | No steering misses the offset gates (e.g. 5/12, MISSED 7); auto-steer clears all 24/24 |
| 10 | Glasses | Connect the Air 2 to the Beam Pro and launch | Either the course goes to the glasses (log `display=GLASSES`, Beam Pro shows the controller) or it renders on the virtual screen (`display=PHONE`); see §2.4 |

### 2.4 How it reaches the glasses (please read)

The app makes no XREAL-specific calls. It uses standard Android:

* If Android exposes the glasses as a **secondary presentation display**, the app shows the
  course and HUD full-screen there (`android.app.Presentation`). The Beam Pro screen then
  becomes the controller and shows *"Course is shown on the external display (glasses)"*.
  The XREAL docs confirm the glasses can appear as a secondary display (the SDK's *Support Multi
  Resume* mode launches activities there), but whether a non-SDK app gets one depends on the
  Beam Pro's glasses mode. **I could not verify this on hardware.**
* Otherwise the course renders on the device screen, and the Beam Pro shows it in the glasses
  the way it shows any Android app (a virtual screen). The black background reads as transparent.

For head-tracked, stereo, world-anchored gates, use **project B (Unity + XREAL)**.

### 2.5 Build from source (Windows)

Requirements: JDK 17+ (Android Studio's bundled JBR works) and Android SDK Platform 35
(compileSdk 35, targetSdk 34 = Beam Pro's Android 14). Open `android/` in Android Studio, or:

```bash
cd android
```

```bash
gradlew.bat :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

APKs end up in `android/app/build/outputs/apk/{debug,release}/`. Preview PNGs of the course end
up in `android/core/build/preview/`, and a controller-screen screenshot in
`android/app/build/screenshots/`.

---

## 3. B — Unity + XREAL SDK project (build on your Windows PC)

The project folder is `unity/XrealSkiGates/`. It holds scripts, assembly definitions, editor
tooling and `Packages/manifest.json`. Unity generates `ProjectSettings/`, `Library/` and `.meta`
files on first open.

### 3.1 Prerequisites

* **Unity 2022.3 LTS** (recommended; 2021.3 LTS and 6000.0 LTS are also supported by XREAL) with
  **Android Build Support** (including OpenJDK and Android SDK & NDK Tools).
* **XREAL SDK for Unity 3.1.0**: download
  [`com.xreal.xr.tar.gz`](https://public-resource.xreal.com/download/XREALSDK_Release_3.1.0.20251125/com.xreal.xr.tar.gz)
  (linked from the XREAL SDK 3.1.0 release notes) and save it as
  `unity/XREAL-SDK/com.xreal.xr.tar.gz`. `Packages/manifest.json` already points there
  (`"com.xreal.xr": "file:../../XREAL-SDK/com.xreal.xr.tar.gz"`). The tarball is not committed
  (it's 248 MB and XREAL's to distribute).
* Beam Pro with **MyGlasses** up to date, and the Air 2 firmware updated through it.

### 3.2 First-time setup

1. **Unity Hub → Add → `unity/XrealSkiGates`** and open it with 2022.3 LTS. Package Manager
   resolves `com.xreal.xr` 3.1.0, XR Plug-in Management 4.4.1, Input System 1.7.0 and XR
   Interaction Toolkit 2.5.4. If Unity offers to update packages, accepting is fine. If it asks
   to enable the new Input System backend and restart, say **Yes**.
2. Menu **Ski Gates → 1. Configure Android Player Settings**. This switches to Android and
   applies the XREAL *Manual Configuration* table: OpenGL ES3 only, IL2CPP, ARM64, min API 29,
   portrait default orientation, VSync off, External (SDCard) write permission, package id
   `com.skigatehud.xreal`.
3. **Edit → Project Settings → XR Plug-in Management → Android tab → tick _XREAL_**. Then open
   **Project Validation** and click **Fix All**. This is XREAL's recommended route.
4. **Project Settings → XR Plug-in Management → XREAL**:
   * *Initial Tracking Type*: **MODE_3DOF** (Air 2 is 3DoF)
   * *Initial Input Source*: **Controller** (Beam Pro as virtual controller)
   * *Support Devices*: include **XREAL_DEVICE_CATEGORY_VISION** (Air 2)
   * *Stereo Rendering Mode*: Multi-view (default) is fine
5. Menu **Ski Gates → 2. Create Ski Gates Scene**. This creates `Assets/SkiGates/Scenes/SkiGates.unity`
   (black camera with `HeadPoseDriver`, the `SkiGatesApp` bootstrap and an `Unlit/Color` gate
   material) and adds it to Build Settings.
6. Optional: open **Window → General → Test Runner → EditMode** and run the core tests.

### 3.3 Build and deploy

* Menu **Ski Gates → 3. Build APK** writes `unity/XrealSkiGates/Builds/XrealSkiGates.apk`.
  Command line (adjust the Unity path):

```bash
"C:\Program Files\Unity\Hub\Editor\2022.3.XXf1\Editor\Unity.exe" -batchmode -quit -projectPath unity\XrealSkiGates -executeMethod SkiGates.EditorTools.SkiGatesSetup.BatchBuild -logFile build.log
```

  (Do steps 3–4 in the editor once before using batch mode; the XREAL loader has to be enabled.)
* Install it with `adb install -r unity\XrealSkiGates\Builds\XrealSkiGates.apk`, unplug the PC,
  plug in the glasses, open **MyGlasses** on the Beam Pro, find the app and launch it. Grant the
  permissions it asks for, especially **"Allow display over other apps"**. This follows XREAL's
  *Deploy to XREAL Device* steps; the SDK build processor adds the required
  `com.nreal.supportDevices` manifest entry. If MyGlasses doesn't list the app, XREAL's FAQ says:
  with no glasses connected, tap the glasses icon in MyGlasses 10× to open developer mode, then
  choose *select other MR App*.

### 3.4 Controls in the glasses (Beam Pro virtual controller)

| Input | Action |
|---|---|
| First touchpad tap | Acknowledge the safety notice (also recentres the course) |
| Touchpad **tap** | Start / pause / resume / run again |
| Touchpad **swipe up / down** | Target speed ±5 km/h |
| Touchpad **swipe left / right** | Switch Beginner ↔ Advanced (only when not running) |
| **App** button | Reset course (and recentre) |
| **Home** button | Left to the XREAL SDK (system home menu) |
| Keyboard (Editor or BT) | `Space`/`Enter` start/pause, `R` reset, `↑`/`↓` speed, `C` course, `H` recentre |

The course is fixed in the world on the yaw you faced when you started or reset, so you can look
around while gates come from "downhill". The HUD is head-locked 2.5 m ahead, inside the central
part of the Air 2's field of view.

### 3.5 V2: Geo Course Viewer (glasses, 3DoF)

The Unity build is the only way to use the **Air 2's own head tracking**, which is 3DoF
(rotation only). The V2 scene shows a GPS course around you in the glasses. *(v5.4 note: this
scene has been compile-checked only. It has never been built or run on the glasses, so its head
tracking is unverified.)*

1. Menu **Ski Gates → 2b. Create Geo Course Viewer Scene (V2)**. It becomes the first scene in
   Build Settings.
2. **Player Settings → Active Input Handling = Both.** Unity's `Input.location` / `Input.compass`
   are legacy-input APIs. With "Input System only" the viewer still runs, but without location
   or compass.
3. Build and install, then copy a course GPX exported by the Android app to the Unity app's
   `Application.persistentDataPath` as `course.gpx`
   (`/sdcard/Android/data/com.skigatehud.xreal/files/course.gpx`).
4. Stand still. If the device has a usable GPS fix (±15 m) within 3 km of the course, you stand
   at your GPS position. Otherwise you stand 20 m above gate 1.
5. Hold the Beam Pro pointing where you look and **tap the touchpad** (or press Space) to align
   north. This uses the Beam Pro compass (`Input.compass.trueHeading`) once: the course rotation
   is head yaw minus compass heading.
6. Head rotation from the Air 2 now looks around the course. Moving your head does **not** move
   you through it: there is no 6DoF and no spatial anchor on this hardware. The course hides
   above 5 km/h (GPS position change).

---

## 4. Architecture

```
                ┌───────────────────── simulation core (no UI, no engine) ─────────────────────┐
                │  Course / CourseLevel / Gate   – red/blue alternating course, racing line    │
                │  RunSession                    – READY/RUNNING/PAUSED/FINISHED, time, gates   │
                │  MotionSource (interface)      – SimulatedMotionSource (V1)                   │
                │  HudFormat                     – shared text formatting                       │
                │  Kotlin: android/core          C#: unity/.../Assets/SkiGates/Core (same logic)│
                └───────────────┬───────────────────────────────────────────────┬──────────────┘
                                │                                               │
   android/app (Kotlin)         │                       unity/.../Runtime (C#)  │
   MainActivity  ─ Choreographer loop → RunSnapshot     SkiGatesApp ─ Update loop
   SnapshotHolder ─ lock-free hand-off to GL threads    CourseView  ─ gates as unlit cubes
   GateRenderer  ─ GLES 3.0, fog-to-black               HudView     ─ head-locked TextMesh HUD
   HudBinder     ─ Android Views HUD                    HeadPoseDriver ─ UnityEngine.XR head rotation
   GlassesPresentation ─ secondary-display output       SkiInput / TouchpadGesture ─ XREALController
```

**Extension points for later versions**

* **Real speed**: implement `MotionSource` (Kotlin) / `IMotionSource` (C#), for example a GPS
  source using `android.location` Doppler speed, or a BLE speed sensor. `RunSession` only needs
  speed.
* **Real position on a mapped course**: replace "distance = ∫speed" with a course-projection
  source (GPS plus a course map). `Course.lateralAt()` already defines the racing line.
* **6DoF / spatial anchoring** (Air 2 Ultra, or XREAL One + Eye): switch XREAL *Tracking Type*
  to `MODE_6DOF`; `CourseView` already works in world space under one anchor transform.
* **Audio cues** (more appropriate than visuals while moving): hook `RunSession.onGatePassed` /
  `GatePassed`.

---

## 5. What was tested, and what wasn't

**Tested in this environment (Linux container, no XREAL hardware):**

| Check | Result |
|---|---|
| **V2 core tests** (geo maths, projection, course generator and alternation, gate facing, averager, GPX round trips incl. pauses and foreign GPX, XXE rejection, GPS quality grades, Doppler vs position speed, no speed from poor or network fixes, stationary jitter, walking without Doppler, recorder distance/time/max/pause, stats, low-confidence flag, replay, demo data, 3D scene and camera geometry) | ✅ 34 tests (54 core tests in total) |
| **V2 Robolectric tests** (real activities + Android LocationManager): home device check, dashboard **NO FIX → GOOD → 36 km/h → INSUFFICIENT "--"**, START/PAUSE/STOP & SAVE writing a GPX whose stats match, recording service started, no-GNSS detection, demo course → 3D view modes, **course view hidden at 21.6 km/h**, demo run → statistics → 3D replay | ✅ 6/6 |
| Unity V2 geo core (GPX from the Android app, projection vs haversine, DTD rejection, movement lock) | ✅ 4 tests (12 Unity core tests in total) |
| **Real v2.0.0 APK on an Android 11 emulator**, with fixes injected through the emulator console | ✅ device check (GNSS YES, rotation vector YES). Dashboard: GPS GOOD ±5 m, START REC → 36.0 km/h `src=DOPPLER`, distance 220 m for 22 × 10 m steps (no distance added while standing), STOP & SAVE wrote a 47-point GPX. Runs list and run page: 220 m, max 36.0 km/h, descent 53 m (55 m fed), route drawn. 3D REPLAY. DEMO course → OVERVIEW and LOOK AROUND (`view mode LOOK`). Moving lock: `view lock=true` at 36 km/h, `lock=false` again once stopped. Found and fixed here: the emulator's GNSS HAL puts wall-clock time into `elapsedRealtimeNanos` (fix age showed −1.8e9 s), so the app now uses the delivery time when a fix's timestamp is in the future |
| **Camera planner v2.1**: 14 core tests (tap → ray → ground model → screen round trip, flat and sloped ground, pure rotation keeps a gate on its 3D point, gate geometry, add/move/recolour/delete/reorder, hit test, `.camcourse` round trip and rejection) + 2 Robolectric tests (editing, sky taps ignored, drag, panel buttons, save/new/load, glasses view, home button, ARCore line) | ✅ 16/16 |
| **Camera planner on the Android 11 emulator** (real v2.1.0 APK, emulator's synthetic back camera) | ✅ Device check lists the camera (`id 1 BACK · f=3.30 mm · sensor 3.20×2.40 mm · LEVEL_3`). CameraX bound the back camera (`state=LIVE`, 4:3 stream 640×480, lens FOV 52°×40°). 4 taps added RED/BLUE gates at 12.6, 18.4, 24.7 and 30.0 m. Tilting the emulated device from −5° to −14° pitch moved every gate up the screen (pose-driven reprojection). GLASSES VIEW (`cam glasses view true`). ARCore on this emulator image: `UNKNOWN_ERROR` (no Google Play Services for AR). The emulator's camera picture ignores its virtual sensors, so alignment against a real scene could **not** be tested here. While testing I capped the overlay redraw at ~30 fps and fixed the FOV label refresh |
| `android` Gradle build: debug + release APK | ✅ builds (AGP 8.13.2, Kotlin 2.1.21, compileSdk 35, minSdk 29) |
| Android Lint | ✅ 0 errors (benign warnings: targetSdk 34 on purpose, fixed landscape) |
| Core unit tests (course, run state machine, speed ramp, pause, finish, formatting, steering) | ✅ 20/20 |
| Projection tests (next gate on-screen and ≥ 8% of frame height, camera follows line) + preview renders | ✅ 3/3 |
| Core steering tests (clear/miss judging, smooth carving, piste edge, steering ignored while paused, a manually steered run clears ≥ 22/24, auto-steer clears all) | ✅ included above |
| Robolectric smoke tests on the real activity and layouts (safety lock, start/pause/reset, speed, course switch, keyboard, touch steering, keyboard steering, auto-pause on background) | ✅ 8/8, plus layout screenshot |
| **Real APK on an Android 11 emulator** (x86_64, 2160×1080, SwiftShader GLES 3) | ✅ launches, safety lock works, live GL render; checked through the state log: START, touch steering (`steer=1.00`, skier carved to the piste edge and missed the gates), PAUSE (time held at 17.0 s while speed eased to 0), RESUME (continued from 14.1 s), RESET (keyboard `R`), course switch to ADVANCED (24 gates, 45 km/h), SPEED −/+ (target 45 → 40), AUTO STEER (24/24 cleared, twice), finish |
| Unity core EditMode tests, run with NUnit under .NET 8 at C# 9 | ✅ 12/12 (incl. touchpad tap/swipe recogniser, V2 geo) |
| Unity Runtime scripts compiled against Unity 2021.3 engine reference assemblies (both `UNITY_2022_2_OR_NEWER` variants) | ✅ 0 errors, 0 warnings |
| Unity Editor tooling compiled against `UnityEditor.dll` reference assemblies | ✅ 0 errors, 0 warnings |
| XREAL / Input System APIs used | ✅ checked against the SDK 3.1.0 C# source (`XREALController.TriggerButton/Primary2DAxis/ButtonId0`) and Input System 1.7.0 source (`InputSystem.GetDevice<T>()`, `Keyboard.current.*Key`, `ButtonControl.isPressed/wasPressedThisFrame`) |

Re-run the C# checks on Windows with:

```bash
dotnet test unity/ci/CoreTests
```

```bash
dotnet build unity/ci/RuntimeCompileCheck
```

```bash
dotnet build unity/ci/EditorCompileCheck
```

**Not tested (needs your hardware or a licensed Unity editor):**

* **The camera planner on a Beam Pro**: whether its rear camera opens while the Air 2 is attached
  and in its glasses mode, how well the gates hold their spots as you turn (sensor lag and compass
  error), the real lens FOV, and what ARCore reports on the Beam Pro.
* **Real GNSS outdoors.** On the emulator, fixes were injected through the emulator's location
  console, so accuracy and Doppler behaviour of a real receiver on snow was not observed.
  Whether your Beam Pro has a GNSS receiver at all: see the Device check screen.
* Screen-off recording for a long run on a real device (battery, OEM background limits).
* OpenStreetMap tiles. The emulator here has no internet route to the tile servers; the route
  and markers render on a blank map.
* The Unity geo viewer on hardware: compass alignment accuracy, and whether `Input.location`
  works on the Beam Pro.

* Running either APK on a real Beam Pro with Air 2 glasses (no hardware here; the native APK was
  run on an emulator only, with software GL).
* Whether Beam Pro hands a non-SDK app a presentation display for the glasses (§2.4).
* The Unity project opening, importing and building in the Unity Editor, plus the code inside
  `#if SKIGATES_XREAL_SDK / SKIGATES_INPUT_SYSTEM`. Those APIs were checked against source, but
  that code was not compiled here because Unity packages aren't on NuGet.
* Whether XREAL's head-tracking input device reports `CommonUsages.centerEyeRotation` /
  `deviceRotation` through `UnityEngine.XR.InputDevices`. The SDK registers an
  `XRInputSubsystem` named "XREAL Head Tracking", but its feature list is inside the native
  plug-in. If the camera doesn't rotate, replace `HeadPoseDriver` with XREAL's
  *XR Interaction Setup* prefab (from the *Interaction Basics* sample).
* HUD text sizes in Unity (TextMesh scale is approximate); adjust `HudView` heights if needed.

## 6. Known limitations

* **V2 GPS:** positions are ±several metres; altitude statistics are rough. There is no gate
  pass/miss detection from GPS, on purpose: GPS is too coarse for that and it would invite
  looking at the display while skiing.
* **V2 3D view:** gates stand on a flat reference plane (no terrain model). The native app's
  look-around uses the phone/Beam Pro orientation, not the head. Use the Unity build for Air 2
  head rotation.
* **No spatial anchors / 6DoF** on Air 2 (hardware). See `docs/COMPATIBILITY_V2.md` for upgrades.
* **Camera planner gates follow rotation only.** They slide when you walk, distances depend on the ground model you set (camera height, slope), and the camera picture in the glasses is a flat window, not registered to the real slope.
* Map tiles come from the public OpenStreetMap servers, which is fine for light personal use.
  Heavy use needs your own tile source (OSM tile usage policy).
* V1 simulation: native app has no head tracking. The view is fixed to the screen or glasses.
* Unity project: steering, clear/miss judging and auto-steer are only in the native app so far.
  The Unity version still follows the racing line (gate proportions were updated to match).
* The course is generated from a fixed seed, so the same layout repeats for each level.
* Release APK is signed with the debug key.

## 7. Repository layout

```
android/                 Native app (Gradle): core/ (pure Kotlin) + app/ (Android)
dist/                    Prebuilt APKs (debug + release)
docs/COMPATIBILITY_V2.md V2 hardware/SDK compatibility report (read first)
docs/CAMERA_AR_FEASIBILITY.md  Camera AR planning: what this hardware can do (v2.1)
docs/V4_ASSESSMENT.md    What worked, what was simulated, the walkthrough issues (before v4)
docs/images/             Previews and screenshots
unity/XrealSkiGates/     Unity project (Assets/SkiGates/{Core,Runtime,Editor,Tests}, Packages/manifest.json)
unity/XREAL-SDK/         Put com.xreal.xr.tar.gz here (not committed)
unity/ci/                .NET projects: run Unity core tests and compile-check C# without Unity
```
