# v5 plan: start/finish course generator, 3D hill, camera preview. What is possible on XREAL Air 2 + Beam Pro

This report comes **before** the big changes, as you asked. It is based on:

* the existing project (v4.0.0, inspected);
* the v2.1 camera investigation (`docs/CAMERA_AR_FEASIBILITY.md`, whose sources are re-used here);
* new searches;
* a small prototype built and tested first (§5).

Each claim is marked:

* **[TESTED]**: run in this repo's tests or on the emulator.
* **[DOC]**: XREAL / Android documentation.
* **[OPEN]**: needs your hardware. The app checks these on the device and shows the answer.

## 1. Short answer

| You asked for | Possible on Air 2 + Beam Pro? |
|---|---|
| Pick start and finish on the real hill, then generate a course | **Yes.** Prototype works **[TESTED]**. Gates get number, colour, lat/lon and **elevation from terrain data**, and are placed on the 3D terrain |
| Number of gates, spacing, course width; move a gate; regenerate | **Yes.** Count and spacing are linked (the start-finish distance is fixed), so you set one and see the other |
| 3D hill with terrain, start/finish, gates, your GPS position, length, elevation change | **Yes.** v4 already draws real terrain (AWS Terrain Tiles); v5 adds start/finish markers. Your position is GPS (± several m) |
| Live Beam Pro camera as background | **Probably.** Standard Android CameraX works for third-party apps **[TESTED on emulator]**. On the Beam Pro, especially with the glasses attached, it is **[OPEN]**: the app already reports the exact camera error if it is blocked |
| 3D red/blue poles over the camera at their saved locations | **Yes, but only approximately.** Placement uses the Beam Pro's GPS and compass. Typical error: **several metres sideways at 30 m**, roughly a whole gate spacing (§3). **Not world-locked**, and the screen will say so |
| Preview updates when the device turns | **Yes, for turning** (Beam Pro rotation sensor, smooth). **Walking:** the poles move only as fast and as well as GPS updates: about once a second, ± metres |
| Poles staying exactly on their real spots (true world anchoring) | **No, not with this hardware.** See §2 and §4 for what would be needed |
| Seeing it in the Air 2 | Only as a **floating video window** (the Beam Pro screen mirrored into the glasses). The Air 2 has **no cameras** and tracks only **head rotation (3DoF)**, so nothing can be registered onto the real slope you see through the lenses **[DOC]** |

## 2. The hardware, checked

### XREAL Air 2 (3DoF)

* **Head rotation only:** yaw, pitch, roll. No position tracking, no cameras, no plane
  detection, no spatial anchors. XREAL's compatibility table lists these as "No" for
  Air/Air 2/Air 2 Pro and says they "have no camera, hence no tracking features other than
  rotations" **[DOC]**.
* In the Beam Pro's normal mode the glasses show the Beam Pro screen as a **head-locked
  virtual display**. A camera preview appears there as a video in a window, offset from what
  you see through the lenses.
* Even with the XREAL SDK, the 3DoF head rotation measures where your **head** points, not
  where the **Beam Pro camera** points. The two are separate devices, so head tracking cannot
  stabilise the camera overlay.

### XREAL Beam Pro

* **Cameras:** two rear 50 MP cameras (used by XREAL's app for stereo 3D photos).
  * XREAL publishes **no developer API** for them. The public SDK's RGB-camera API is for a
    camera on the glasses, and only the *Eye* accessory for XREAL One supports it. The
    Enterprise SDK adds the glasses' grey-scale tracking cameras, not the Beam Pro's
    **[DOC]**.
  * Third-party access is therefore through standard Android **CameraX/Camera2**, as the
    existing camera planner already does.
  * Whether the camera stays open while the glasses are attached is **[OPEN]**.
* **Orientation:** the standard Android rotation-vector sensor (gyro + accelerometer +
  magnetometer).
  * Turning is smooth and precise.
  * **Absolute heading comes from the compass.** Errors of 5–15° or more are common near steel
    (lift towers, snow guns, cars, your ski poles' clamps), and the error isn't visible to the
    app. The app shows Android's own accuracy flag.
* **GNSS:** unconfirmed for the Wi-Fi Beam Pro in public specs. The v4 GPS diagnosis reports
  on the device whether it has a receiver and what it sees **[OPEN]**.
* **ARCore:** not confirmed. Google's supported-device list could not be reached from this
  environment, and no search result lists the Beam Pro. The app already calls
  `ArCoreApk.checkAvailability()` (Device check) **[OPEN]**.
  * Even if supported, ARCore gives smooth *relative* 6DoF motion, not *geographic* placement.
  * Geographic placement with ARCore needs Google's Geospatial/VPS localisation, which depends
    on Street View-based coverage. I could not verify that coverage reaches ski pistes, and
    fresh snow has little visual texture for tracking.

## 3. How far off a GPS + compass preview is (prototype numbers) [TESTED]

`GeoArPreview` (core) places each saved gate relative to you from your GPS position, the
Beam Pro's orientation and terrain heights. It computes the expected error: position error and
heading error, added in quadrature.

| Gate distance | GPS ±5 m, compass ±10° (typical phone) | GPS ±2 m, compass ±3° (very good) | RTK ±0.05 m, heading ±1° |
|---|---|---|---|
| 15 m | ~21° → ~5.7 m sideways | ~8° → **~2.2 m** | ~1° → 0.3 m |
| 30 m | **13.8° → 7.4 m sideways, ~400 px** on a 1920 px view | ~5° → 2.6 m | ~1° → 0.5 m |

* With normal phone sensors a pole can appear **at the neighbouring gate's position or
  beyond**. This is why the preview cannot be called world-locked.
* Even very good conditions give **metres** of error.

The screen will show an alignment label computed from these numbers:

* *Roughly aligned (sensor estimate)*;
* *Approximate: gates may be several metres off*;
* *Not aligned: GPS or compass too inaccurate here*.

## 4. The best honest preview on this hardware, and what would make it real

**What v5 can do** (a *sensor-placed preview*, like Pokémon GO with AR+ switched off):

1. Live back camera as background.
2. 3D red/blue poles drawn over it from saved lat/lon + terrain heights + your GPS + the
   rotation sensor. Turning is smooth. Positions refresh with each GPS fix.
3. Error made visible:
   * the alignment label above;
   * GPS accuracy and compass accuracy;
   * gates drawn with a soft error band when alignment is poor.
4. Two manual helpers that remove the largest errors **for the layout's internal shape**,
   while honestly not fixing absolute placement:
   * **"I'm standing at the start"** uses the chosen start point as your position instead of
     GPS, which removes GPS error if you really are there;
   * **◀ ▶ heading trim** to correct compass error by eye.
5. Stationary only: hidden above walking speed, as the camera planner already is.
6. The existing **camera planner** (gates placed by tapping the camera image, relative to where
   you stand) stays as it is.

**What real world anchoring would need** (none of it is in your current kit):

| Goal | Needs |
|---|---|
| Poles stay on the same real spot while you walk, on a handheld screen | An **ARCore-supported phone/tablet** (or confirmed ARCore on the Beam Pro), plus enough snow texture |
| Poles at **geographically correct** spots, to well under a metre | An **RTK GNSS receiver** (cm-level, e.g. a Bluetooth RTK rover with an NTRIP correction service) for position, plus an accurate heading (dual-antenna RTK or a visual alignment step). Or physical marker poles surveyed once |
| Poles anchored in the **glasses**, aligned with what you see through them | **6DoF glasses with cameras**: XREAL Air 2 Ultra (plane detection, anchors in the XREAL SDK), or XREAL One + Eye. Still combined with RTK for geographic placement |

## 5. Prototype built and tested

* `core/geo/CourseGenerator.kt`:
  * start + finish + gate count (or spacing) + course width → alternating red/blue gates on the
    start-finish line, swinging ±width/2;
  * lat/lon per gate; elevation from the DEM;
  * warnings (finish higher than start, too tight, no terrain).
* `core/cam/GeoArPreview.kt`: gate positions relative to the viewer, and the error model above.
* `CourseGeneratorTest`, three tests, all passing (92 core tests in total):
  * On the **real** terrain tile around the demo slope, start → finish 330 m at 255°, 12 gates,
    width 8 m, gave: *12 gates · 25 m apart · 8 m wide · 330 m long · drop 125 m (start
    2135 m, finish 2010 m)*.
  * Every gate is 4 m off the line on alternating sides, at the right spacing, with an
    elevation, and each lower than the previous.
  * Spacing mode, warnings and the error model are checked.
* Not built yet: any screen. The emulator can show a camera but cannot prove alignment,
  because its camera image ignores its virtual sensors. Alignment can only be judged on the
  Beam Pro, outdoors.

## 6. Proposed implementation (after your go-ahead)

1. **Tabs:** Home · Create Course · 3D Hill · Run History.
   * Live Run stays as the screen behind *Start run* on Home (recording, stats, HUD), so
     nothing is lost.
   * The v4 Course Setup editor remains as *Edit gates* inside Create Course.
2. **Create Course:**
   * the terrain view, with *Set start* and *Set finish* (tap the hill, or *use my GPS
     position*);
   * three large steppers: gates, spacing (linked), width;
   * **Generate**;
   * drag any gate; **Regenerate** (asks first if gates were moved);
   * Save.
   * Start and finish are stored with the course.
3. **3D Hill:** terrain, start/finish flags, gates, you, length, elevation change, presets.
   Replay of recorded runs stays.
4. **Camera preview** (from Create Course and 3D Hill): the sensor-placed preview in §4, with
   its labels. The tap-to-place camera planner is kept.
5. **Recording/statistics:** unchanged (already records GPS, time, Doppler or calculated
   speed, distance, elevation, descent with screen off). Course progress after the run in
   History.
6. Tests for each step, emulator walkthrough, APK v5.0.0.

Nothing in v5 will say "anchored", "world-locked" or "AR tracking" unless one of the upgrades
in §4 is present and actually tracking.
