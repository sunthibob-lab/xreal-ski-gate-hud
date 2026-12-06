# Ski Gate HUD v3.0.0: assessment before the v4 improvements

I couldn't watch the walkthrough: no video reached this session. This report works from your
description of it, the source code, the Android 11 emulator, and documentation and data sources
I checked from here.

## 1. What works (real data)

| Feature | Status |
|---|---|
| GPS recording | Real `LocationManager` fixes. Runs record with the screen off (foreground service) and are saved as GPX |
| Speed, max, average, distance, run time | Real. Speed shows `--` without a usable fix. Average is distance ÷ run time |
| Elevation and descent | Real GPS altitude, always marked ≈ |
| Run History | Real recorded and imported runs; comparison, personal bests, chart. Demo runs are labelled SIMULATED and left out of bests |
| Course editor | Works: add, select, drag, delete, rotate, save, load. **But the "hill" is a flat tilted plane**, set by a slope number or fitted through gate GPS altitudes. It is not terrain |
| 3D course view, replay | Works, on the same flat grid |
| Camera planner | Live CameraX feed from the back camera. Indoors it shows your room: that is the real camera, not a bug. Gates are drawn on a ground model you set, aligned only while you turn |
| Glasses HUD | Corner overlay in mirror mode, or on a presentation display if Android offers one |

## 2. What is simulated or approximate (and labelled)

* **Indoor simulation (V1):** a fully simulated slalom. It's reachable from Home → More and is
  labelled, but it can look like "the ski hill". It will be renamed and kept out of the way.
* **Demo course and demo run:** sample coordinates and generated tracks, both labelled. The demo
  course's 2100 m start altitude is invented: real terrain data puts that spot at about 1307 m.
* **The flat hill plane** in Course Setup and the 3D view (see above).

## 3. The four problems in the recording, one at a time

1. **"GPS no signal".** The app shows *No signal* for three different situations, and it
   doesn't say which one applies:
   * (a) the device has no GNSS receiver. The Wi-Fi Beam Pro's GNSS is unconfirmed in public
     specs;
   * (b) the receiver sees no satellites, as is normal **indoors**;
   * (c) location is switched off in Android settings.
   The Home tile maps NO_RECEIVER, NO_FIX and STALE all to "No signal". **Fix:** a GPS diagnosis
   that names the cause, from permission precision, location setting, GNSS hardware feature,
   providers, satellites visible/used with signal strength, and time spent searching.
2. **"Approximate location".** Two real causes:
   * (a) Android 12+ lets you grant **Approximate** instead of **Precise** location. The Android
     `LocationManager` reference says that with coarse permission only *"the exact location will
     be obfuscated to a coarse level of accuracy"*. The app accepts either permission and never
     checks which one it has.
   * (b) The fix came from Wi-Fi/network positioning (±hundreds of metres).
   **Fix:** detect approximate-only permission and offer the *Precise* upgrade. Show the fix
   source and accuracy in words. A network fix may be shown as approximate location but is never
   used for speed or distance (already enforced).
   A related bug: the app listens to only **one** provider. If the device lists a `gps` provider
   that never delivers fixes, the app also ignores the network location the device could give.
3. **"Room camera view".** The camera planner shows the live back camera, so indoors you see the
   room. Expected and honest. **Fix:** label it *LIVE CAMERA* and say the planner is for use on
   the slope.
4. **"Indoor simulation".** See §2. It works as intended, but the naming and placement make it
   look like the main feature. **Fix:** rename it *Indoor demo (simulated)* and move it under
   Device / tools.

## 4. Real terrain: checked before choosing

* **Source:** the public **AWS Terrain Tiles** dataset in *Terrarium* PNG format,
  `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png`. No API key.
  * Format, from the tilezen/joerd docs: Web Mercator 256×256, elevation =
    `(R·256 + G + B/256) − 32768` metres.
  * I downloaded and decoded a real tile from here: z14 around the demo coordinates, 1284–2127 m,
    6.5 m per pixel at 47°N.
  * Real resolution depends on the source data, e.g. ~25–30 m EU-DEM in Europe, finer in some
    countries. The app will say so.
  * Attribution is required and will be shown.
* **Needs internet once** per area. Tiles are cached on the device, so the hill works offline
  afterwards. Without tiles, the app says *Terrain not loaded* and draws the old plane, labelled.
* **Not possible:** sub-metre terrain, snow surface, piste maps or lift data.

## 5. What will be implemented

1. **Real 3D ski hill:**
   * download and cache Terrarium tiles around the course or your position;
   * a lit terrain mesh with elevation contours and slope shading;
   * your GPS position and accuracy ring on the terrain;
   * rotate, zoom and preset views (overview, side, from the top, from the start gate).
2. **Course creation on the terrain:**
   * tap to place, ray-cast onto the real surface;
   * drag gates along the terrain;
   * numbered red/blue gates;
   * length, **elevation difference from terrain data** (labelled with its source) and gate
     count;
   * save and reload.
3. **Live Run:** adds **heading** (GPS course over ground, only while moving and when the
   receiver reports it), **GPS accuracy** and **connection status** (provider, satellites,
   precise/approximate). No value without a sensor reading.
4. **Glasses HUD:** simpler and bigger: speed, timer, course name, *Gate N/M ≈*, GPS dot.
   Nothing else.
5. **Polish:**
   * one palette: red, blue and green as both gate and status colours, plus neutral greys, with
     amber only for "limited";
   * a header bar, tighter spacing and larger touch targets;
   * race-style condensed numerals.
6. **GPS diagnosis** (§3) and the provider fix.

**Not claimed:** AR anchoring of gates to the real slope. The Air 2 has no cameras; the terrain
view is a model, positioned by GPS (± metres) and the DEM (± metres).

## Outcome (v4.0.0)

All of §5 is implemented; see the README's *Version 4.0* section. One change from the plan: the
demo course was **moved** onto a real ~20° slope chosen from the DEM, so its start altitude
(≈2136 m) is the DEM value; the old 2100 m was invented and the spot was in the valley. Terrain
was checked on the emulator from the on-device tile cache, because the emulator has no internet
route; live download was tested in JVM tests and from the development machine.
