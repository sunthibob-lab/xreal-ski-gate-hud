# Real gates: what it takes to line virtual markers up with physical gates

From v5.2 the app maps **real, physical gates**. It also says, for every gate, how well its
position is known. This document covers:
* what hardware and tracking are needed to make an AR marker sit on a real pole;
* what the XREAL Air 2 + Beam Pro can and cannot do;
* what was built.

> **Nothing here has been verified on XREAL hardware.** I have none. No part of this app claims
> that a marker lines up with a real pole. The numbers below are error budgets from published
> specifications and from the app's own measurements (GPS accuracy, survey scatter), not tests on
> the glasses.

> Stationary use only. Survey gates and look at the AR views while standing still. Map or set up
> a course only with the ski area's permission. The app never guides anyone down the hill.

## 1. The alignment problem

For a virtual marker to cover a real pole, **four things** must be known well enough.

| # | What | Where it comes from in this app | Typical error |
|---|---|---|---|
| 1 | Where the **gate** is | On-site GPS survey (averaged), or a map estimate | Survey: **±2–5 m** in the open with a phone; map estimate: unknown |
| 2 | Where the **viewer** is | Phone GPS (live) | **±3–10 m**, worse near trees and buildings |
| 3 | Which way the **view** points (yaw) | Compass / rotation sensor, or a sighting on a surveyed gate | Compass: ~**±10°** assumed (Android reports no figure). Sighting: computed (§4) |
| 4 | How the view **moves** (head tracking) | Air 2: rotation only (3DoF). Beam Pro camera preview: none | No position tracking at all |

* At distance *d* the sideways error is about *d* · tan(heading error) plus the two position
  errors combined. The app shows exactly this number in the camera preview and on the map.
* **Example:** a gate 40 m away, with GPS ±4 m (you) and ±3 m (gate), and a compass ±10°:
  * position errors combined: √(4² + 3²) = **5 m**;
  * heading error: 40 m × tan 10° ≈ **7 m**;
  * the marker can be **≈ 9 m** off sideways.
* A slalom pole is 27 mm thick, and a GS gate is 4–8 m wide. So **phone GPS + compass cannot put a
  marker on a real pole.** It can show roughly where the course is, with its error drawn around it.

## 2. Hardware and tracking needed for genuine alignment

| Level | What it needs | What it gives |
|---|---|---|
| **A. This app on Air 2 + Beam Pro (today)** | Phone GPS, compass, Air 2 3DoF rotation | A course **model**. Gates are placed from coordinates, metres off, and drift with the compass. Good for planning and reviewing, not for overlaying real poles |
| **B. Better coordinates** | An external **RTK GNSS** receiver (cm-level with a correction service or base station), feeding Android's location as a mock provider | Gate surveys and the viewer's position to a few cm. **Heading is still the weak link**, and the Air 2 still can't follow head *position* |
| **C. Real world tracking** | **6DoF glasses with cameras**: XREAL Air 2 Ultra, or the One series with the Eye camera. Through the XREAL SDK they track position and rotation against what the cameras see (visual-inertial tracking, anchors, planes) | Markers stay put in the room or on the slope while you move your head and walk a few steps. On their own they don't know where *north* or the GPS coordinates are |
| **D. Geo-registered AR** | **C**, plus a registration between the tracking frame and the map: sight **two or more surveyed reference points** (gates or markers), or use a visual positioning service | Markers line up with real poles **to the accuracy of the reference points and the registration**. This is the minimum for "the marker is on the pole", and it must be checked on the hardware, pole by pole |

Notes:
* The XREAL SDK 3.1.0 defines device types for the Air 2 Ultra and the One series. Its feature
  query `IsHMDFeatureSupported(XREAL_FEATURE_PERCEPTION_HEAD_TRACKING_POSITION)` is what tells
  you whether position tracking is available. The see-through test scene (v5.1) shows the answer
  on the glasses.
* **Beam Pro cameras:**
  * they are ordinary Android cameras;
  * no XREAL API links them to the glasses' head pose;
  * opening the camera does **not** give spatial anchors.
* **Snow and light:** visual tracking needs texture. Flat, freshly groomed snow in flat light is
  a known hard case for camera tracking. Expect poorer anchoring there even with level C.
* **GPS on a slope:** the open sky helps. Trees, lift towers and the hill itself block
  satellites. The survey shows its own scatter, so a bad spot is visible, not hidden.

## 3. What was built (v5.2)

1. **Map real gates** (Hill Map → *Real gates on the slope*):
   * **Survey gate where I stand:**
     * the phone averages **20 GPS fixes** (about half a minute), weighted by their accuracy;
     * only fixes from a real receiver count (not Wi-Fi/cell, file or simulated), each ±15 m or
       better, taken while standing still;
     * height comes from the 1 m lidar, not GPS altitude;
     * it can add a new gate (put in course order) or re-survey the selected one;
     * if it can't finish within 2 minutes, it saves nothing and says why.
   * **Tap the map** adds a real gate as a *map estimate* (or, if switched, a *planned* gate).
   * Any gate can be switched between real and planned.
   * **Generated courses are planned gates.**
2. **Stored coordinates for every gate**, in the course GPX:
   * WGS84 lat/lon (7 decimals) and lidar height;
   * source `SURVEYED` / `MAP_ESTIMATE` / `PLANNED`;
   * for a survey: fixes, median reported accuracy, scatter, time and duration;
   * a readable `<cmt>` for other GPS tools, e.g. "Verified on site ±2.8 m".
   * Files from before v5.2 have no source, so their gates show as planned.
3. **Clear distinction everywhere:**

   | Mark | Status | Rule | Map | Camera preview | Run map | Glasses (Unity) |
   |---|---|---|---|---|---|---|
   | ✓ | **Verified on site** | Surveyed, uncertainty ≤ 5 m | solid badge, green ± circle | solid poles | solid dot, green circle | full colour |
   | ≈ | **Surveyed, low accuracy** | Surveyed, > 5 m | solid badge, green ± circle | solid poles | solid dot | full colour |
   | ~ | **Estimated on map** | placed by hand; error unknown (5 m assumed for display, labelled as assumed) | outline badge, faint yellow circle | dashed poles | ring | dimmer |
   | ○ | **Planned** | a design, no physical gate | faded badge | faded thin poles | faded dot | faint |

   * Moving a surveyed gate by hand turns it into a map estimate: its survey no longer describes
     that point.
   * "Verified" means someone stood at the physical gate and the GPS survey was within ±5 m. It
     still is **± that many metres**, and the number is always shown next to it.
4. **AR markers with their confidence** (camera preview, and the glasses through Unity):
   * each marker's possible sideways error combines your GPS accuracy, the gate's own
     uncertainty and the heading error;
   * the preview shows "Tracking: GPS ±x m · camera image not tracked (no anchors)" and the
     heading source.
5. **Align on a real gate** (camera preview, §4).
6. **Review after the run** (Run History → a run):
   * *Track vs course* for the course recorded with the run, or any saved course
     (*Compare with a course*);
   * per gate: closest approach of the GPS track, the side, the receiver accuracy there, the
     combined error, and the time into the run;
   * a side is called **only when the offset is more than twice the combined error**;
   * for map-estimated gates the error is unknown, so no side is claimed;
   * fixes worse than ±20 m are left out and counted;
   * the screen says plainly that GPS cannot tell whether a gate was cleanly passed.
7. **Stationary:** nothing here gives directions on the hill. The 3D views and the camera preview
   still hide while GPS shows you moving.

## 4. Sighting on a surveyed gate (heading correction)

* **What you do:** in the camera preview, centre a **real, surveyed** gate pole in the crosshair
  and choose it. The app compares the bearing from you to that gate's coordinates with the
  camera heading the sensors report. The difference becomes the heading correction.
* **What's left:** the heading error is then no longer the assumed ±10°. It is the angle the two
  position errors subtend at that distance, plus 1° for aiming:
  * 60 m away, with you ±4 m and the gate ±3 m: atan(5 / 60) + 1° ≈ **5.8°**;
  * at 20 m it is ≈ 15°, which is no better than the compass. So the app refuses gates closer
    than 15 m, and the number shown is computed, never assumed.
* **Limits:** it holds only while you stay on the spot (it resets when GPS shows you moved). It
  corrects yaw only, not your position.

## 5. What would need hardware testing before claiming alignment

* Survey scatter and accuracy at Buck Hill (open slope vs near the trees and lifts), repeated on
  different days.
* Re-surveying the same pole: how far apart the results are (repeatability).
* Sighting: the measured heading correction vs a known landmark bearing.
* On 6DoF glasses (level C/D): the marker-to-pole offset, measured at several distances.

Until those are done and written down, the app keeps saying "approximate" and showing the
± numbers.
