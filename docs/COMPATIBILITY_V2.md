# Version 2: technical compatibility report

Written **before** any V2 architectural change, as requested. It covers what the existing
hardware (XREAL Air 2 + XREAL Beam Pro, Android) can and cannot do for real-world ski tracking
and AR visualisation, and the design decisions that follow.

Evidence levels used below:

* **[SDK]**: read in the official XREAL SDK 3.1.0 package (`com.xreal.xr.tar.gz`, C# source)
* **[DOC]**: official XREAL developer docs, `docs.xreal.com` (version 3.1.0)
* **[ANDROID]**: Android framework API documentation (developer.android.com)
* **[3RD]**: third-party reviews and spec databases (not authoritative)
* **[RUNTIME]**: the app checks this on the device at runtime (*Device check* screen)

---

## 1. Existing repository (inspected)

| Part | What it is | V2 action |
|---|---|---|
| `android/core` | Pure Kotlin: `Course`, `RunSession` (simulated run with steering), `SimulatedMotionSource`, `SceneBuilder` (boxes and camera), `Mat4`, `HudFormat` | **Kept unchanged in behaviour.** Extended with geo, GPS tracking, recording, statistics, geo-course and replay modules |
| `android/app` | `MainActivity` (indoor simulation, steering, HUD, glasses via `Presentation`), `GateRenderer` (GLES 3.0 box renderer), `CourseGLView`, `HudBinder` | **Simulation kept as a mode.** Renderer generalised (rotated boxes, free camera, per-frame fog) so it can also draw geo courses |
| `unity/XrealSkiGates` | Unity + XREAL SDK 3.1.0 project: simulated course, 3DoF head tracking, Beam Pro virtual controller | Kept. A geo-course viewer is added, written for 3DoF head tracking (the only head tracking the Air 2 supports; compile-checked, never run on the glasses, see AR_HARDWARE.md) |
| `unity/ci` | .NET projects that compile-check the Unity C# and run the core tests | Extended to cover the new C# files |

---

## 2. Hardware and SDK findings

### 2.1 XREAL Air 2 glasses

| Capability | Air 2 | Source |
|---|---|---|
| Head tracking | **3DoF (rotation only)** | [DOC] *XREAL Devices → Compatibility*: "Head Tracking … XREAL Air/Air 2/Air 2 Pro: 3DoF" |
| Outward cameras | **None** | [DOC] same page: "XREAL Air, Air 2, and Air 2 Pro have no camera, hence no tracking features other than rotations." |
| Spatial anchors | **No** | [DOC] same table: "Spatial anchor: No" for Air/Air 2/Air 2 Pro, "Yes" only for Air 2 Ultra |
| Plane / image / hand tracking, depth mesh | **No** | [DOC] same table |
| GNSS / GPS | **None** | The glasses are a USB-C display with an IMU |
| Display | Optical see-through; **black is rendered transparent** | [DOC] *Design Guide → Displaying* |

**Consequences**

* **No 6DoF.** The app never claims to know where your head is in space, only which way it
  is turned (Unity/XREAL build).
* **No world-locked or anchored content.** Without cameras, gates cannot be pinned to real
  snow. Any gate "position" in the real world comes from GPS coordinates. That is metres off
  at best, so it is shown only as a **map/model view**, never as an overlay on the real scene.

### 2.2 XREAL SDK 3.1.0 APIs relevant to V2

| API | Exists | Works with Air 2 | Source |
|---|---|---|---|
| `XREALAnchorSubsystem` (AR Foundation `XRAnchorSubsystem`) | Yes | **No**: needs 6DoF tracking | [SDK] `Runtime/Scripts/Android/AR Features/XREALAnchorSubsystem.cs`; [DOC] *Spatial Anchor* (anchors are 6DoF poses saved from scanned feature points) |
| `XREALPlugin.StartRGBCameraDataCapture()` / `TryAcquireLatestImage()` | Yes | **No**: gated by `IsHMDFeatureSupported(XREAL_FEATURE_RGB_CAMERA)`, i.e. a camera **on the glasses** (One series + Eye, Air 2 Ultra) | [SDK] `Runtime/Scripts/XREALRGBCamera.cs`, `Camera Features/XREALCameraInitializer.cs` |
| `XREAL_FEATURE_PERCEPTION_HEAD_TRACKING_POSITION` | Yes | **No** (Air 2 reports rotation only) | [SDK] `XREALPlugin.cs` enum `XREALSupportedFeature` |
| `XREAL_FEATURE_PERCEPTION_HEAD_TRACKING_ROTATION` | Yes | **Yes** | [SDK] same enum; used by the existing `HeadPoseDriver` |
| Location / GPS | **No XREAL API** | n/a | [SDK] no location code in the package. Location comes from Android (`LocationManager`) or Unity `Input.location` |
| Native (non-Unity) Android API | **No** | n/a | [DOC] *Getting Started*: the SDK is a Unity XR plug-in only |

### 2.3 XREAL Beam Pro (the Android host)

| Capability | Finding | Source |
|---|---|---|
| OS | Android 14 (NebulaOS), Google Play edition available | [3RD] |
| SDK host | **Tested host for SDK 3.1.0** | [DOC] Release notes 3.1.0 |
| Sensors | Accelerometer, gyroscope, **compass (magnetometer)**, proximity, ambient light | [3RD] official product page as quoted by reviews and retailers |
| **GNSS (GPS)** | **Not confirmed.** The official sensor list does not mention GNSS. A spec database lists "GPS: No" for the Wi-Fi Beam Pro; another lists "GPS: Yes" with empty detail fields. I could not open the official spec page from the build environment. | [3RD], [RUNTIME] |
| Cellular | The standard Beam Pro is Wi-Fi only (a 5G variant exists in some markets) | [3RD] |
| Rear cameras | Two 50 MP cameras about 50 mm apart, for **stereo "spatial" photo and video capture** | [3RD] |
| Spatial-camera API | **None for tracking.** The XREAL SDK does not use the Beam Pro cameras for tracking, anchors or depth. Its camera APIs address the glasses' RGB camera (§2.2). The Beam Pro cameras are reachable only as normal Android cameras (`android.hardware.camera2`), which gives plain images of whatever the Beam Pro, held in the hand, points at. That is **not** the wearer's view, and SLAM/anchors are not available from them. | [SDK], [ANDROID] |

**Consequences**

1. **GPS may not exist on your Beam Pro.** The app does not assume it. At startup it checks
   `PackageManager.FEATURE_LOCATION_GPS` and `LocationManager.getAllProviders()` and shows the
   result on the **Device check** screen. Where there is no GNSS receiver, these are the
   supported options:
   * **Record on an Android phone that has GNSS**, carried in a pocket with the screen off.
     It's the same APK; Android 10+. Then copy the GPX run file to the Beam Pro and review it there.
   * **A Bluetooth GNSS receiver** (ski/hiking receivers, e.g. Garmin GLO 2 or Bad Elf). These
     feed Android's location stream through a companion "mock location" app. The app accepts
     these fixes, labels them **EXTERNAL**, and treats their reported accuracy like any other.
   * **Network location** (Wi-Fi). If it is the only provider, the app uses it but rates it
     **INSUFFICIENT**. It never derives speed from it.
2. **The Beam Pro compass can orient a stationary preview** (Android `TYPE_ROTATION_VECTOR`).
   This is the orientation of the Beam Pro, not of your head.
3. **There are no spatial anchors on this hardware combination.** The closest supported
   substitutes are (a) **geo-anchoring through GPS coordinates** in a map/model view, with the
   accuracy stated, and (b) in the Unity build, **3DoF head-tracked viewing** of the course
   model, aligned to north once with the compass.

---

## 3. Android location facts used

| Fact | Source |
|---|---|
| `Location.getSpeed()` / `hasSpeed()`; `getSpeedAccuracyMetersPerSecond()` (API 26+) | [ANDROID] `android.location.Location` |
| `getAccuracy()` is the 68% horizontal radius in metres | [ANDROID] same |
| `isMock()` (API 31+), `isFromMockProvider()` (API 18–30) | [ANDROID] same |
| `getElapsedRealtimeNanos()`: monotonic fix time | [ANDROID] same |
| `LocationManager.requestLocationUpdates(provider, minTimeMs, minDistanceM, listener, looper)` | [ANDROID] `android.location.LocationManager` |
| `registerGnssStatusCallback(GnssStatus.Callback, Handler)`; `GnssStatus.usedInFix(i)` | [ANDROID] same; `android.location.GnssStatus` |
| A foreground service of type `location` is needed to keep recording with the screen off. On API 34 it needs `FOREGROUND_SERVICE_LOCATION` plus a granted location permission | [ANDROID] *Foreground service types* |
| Runtime permissions: `ACCESS_FINE_LOCATION` (+ coarse), `POST_NOTIFICATIONS` (API 33+) | [ANDROID] |

**Accuracy reality:** consumer GNSS is typically 3–10 m horizontally under open sky, worse near
trees, cliffs and lift towers. Altitude error is typically 1.5–3× the horizontal error.
Doppler speed is usually good to a few tenths of a m/s at steady speed. This is fine for run
statistics, but **far too coarse to locate a slalom gate (gates are 3–5 m apart)**. So:

* Accuracy is shown at all times: GOOD ≤ 5 m, FAIR ≤ 15 m, **INSUFFICIENT** > 15 m, no fix, or a fix older than 5 s.
* Speed is shown only from fixes with accuracy ≤ 15 m. Otherwise it reads "--", with the reason.
* The app has **no navigation, no "next gate" guidance with GPS, and no obstacle warnings**.

---

## 4. Feature-by-feature verdict (Air 2 + Beam Pro)

| # | Requested feature | Works with current hardware? | Implementation |
|---|---|---|---|
| A1 | Actual GPS location | **Only if the Beam Pro has GNSS** (runtime check), or with an external Bluetooth GNSS receiver, or recorded on a phone | `LocationManager` GPS provider; providers and mock fixes are detected |
| A2 | GPS speed (km/h) | Same as A1 | Doppler speed (`Location.speed`) when present and accurate; otherwise position-derived over ≥ 2 s; **never simulated** |
| A3 | Distance travelled | Same as A1 | Accuracy-gated, jitter-filtered accumulation |
| A4 | Real elapsed time | **Yes** | Monotonic clock (`elapsedRealtimeNanos`), excluding pauses |
| A5 | GPS accuracy indicator | **Yes** (reports NO GNSS when absent) | Accuracy radius, fix age, satellites used/visible, source (GPS / NETWORK / EXTERNAL) |
| A6 | Run recording | Same as A1 | Foreground service; GPX 1.1 files with accuracy/speed extensions |
| A7 | Post-run statistics | **Yes** for any recorded or imported run | Duration, moving time, distance, max/avg speed, descent, accuracy summary |
| A8 | Route on a map | **Yes.** Needs internet for map tiles; the route draws anyway | OpenStreetMap via osmdroid; speed-coloured track and course gates |
| B1 | Real-time 3D red/blue gates | **Yes** | GLES 3.0 renderer (native); Unity renderer |
| B2 | Gate course configuration | **Yes** | Generate from a start point, bearing and spacing; or add gates at the current GPS position (averaged, stationary); import/export GPX |
| B3 | Gate positions from geographic coordinates | **Yes** (as data) | WGS84 lat/lon → local east/north metres |
| B4 | 3D visualisation of the course | **Yes** | Orbit overview, stationary look-around, post-run 3D replay |
| B5 | Head/camera orientation tracking | **Partly.** Air 2 3DoF head rotation only through the **Unity/XREAL build**. The native app uses the **Beam Pro's own** rotation sensor | No positional (6DoF) tracking anywhere |
| B6 | Spatial anchors | **No.** Not supported on Air 2 (no cameras), and the Beam Pro cameras are not exposed for tracking | Substitute: GPS geo-referencing in a model view, plus a one-time compass north alignment (Unity) |

## 5. What would need an upgrade

| Goal | Required hardware |
|---|---|
| Reliable GPS on the host | An Android phone with GNSS (most phones; dual-frequency L1/L5 phones are much better), or a Bluetooth GNSS receiver |
| 6DoF head tracking, spatial anchors, plane detection | **XREAL Air 2 Ultra** (supported by SDK 3.1.0 with Beam Pro; table above), or XREAL One / One Pro + **XREAL Eye** (6DoF since SDK 3.1.0, per the release notes) |
| Seeing the real scene through a camera | Glasses with an RGB camera (One series + Eye, Air 2 Ultra), using the SDK's RGB-camera API |
| Gate-level positioning (sub-metre) | RTK GNSS (centimetre-class receiver plus base station or correction service). Still **not** suitable for guiding a skier while moving |

## 6. Safety design decisions

* **No guidance through physical gates.** The geo course is a virtual model. The app never
  says "turn now", never shows a "next gate" cue from GPS, and never overlays gates on the
  real slope.
* **The live 3D course view locks while you move.** Above 5 km/h GPS speed it is hidden and
  replaced by "Stop to view the course".
* **Recording works with the screen off** (foreground service), so the phone or Beam Pro can
  stay in a pocket. The dashboard is for stationary checks: setup, lift queue, after the run.
* **Stationary testing mode.** Dashboard, accuracy indicator and look-around work standing
  still. The original indoor simulation remains.
* **Post-run visualisation mode.** Map, statistics and 3D replay of a recorded run.
* **GPS precision disclaimers** are shown wherever positions are drawn.
