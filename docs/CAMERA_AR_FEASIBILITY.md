# Camera-based AR course planning: what is possible on XREAL Air 2 + Beam Pro

This report was written **before** the camera prototype was built. It decides what the
prototype may claim. Each fact is tagged by how it was checked:

* **[SDK]**: read in the XREAL SDK 3.1.0 Unity package source (`com.xreal.xr`, C#).
* **[DOC]**: official XREAL developer documentation, `docs.xreal.com` (SDK 3.1.0 pages).
* **[JAR]**: read with `javap` in the actual library binaries the app is built with
  (CameraX 1.4.2, ARCore SDK 1.57.0).
* **[EMU]**: run on the Android 11 emulator in this repo's CI container.
* **[OPEN]**: not verifiable without your hardware. The app checks it on the device and
  shows the answer (see *Device check* and the camera screen's diagnostics).

## 1. Short answer

| Question | Answer |
|---|---|
| Can a third-party app read the Beam Pro's rear camera? | **Probably yes, through standard Android Camera2/CameraX** (the Beam Pro is a Google-Play Android 14 device). XREAL's SDK offers **no** API for it. Whether the camera stays available while the glasses are attached and the Beam Pro runs in its glasses mode is **[OPEN]**; the app reports the exact error if it is blocked |
| Does the XREAL SDK give camera images on Air 2? | **No.** Its RGB-camera API reads a camera **on the glasses**. Only the *Eye* accessory for XREAL One supports it. Air 2 has no camera **[DOC][SDK]** |
| Does Beam Pro camera access give spatial anchors? | **No.** A camera feed is pixels, not tracking. XREAL anchors need 6DoF glasses (Air 2 Ultra) **[DOC][SDK]** |
| Can gates stay aligned while the camera moves? | **Only for rotation, from a fixed standing spot**, using the Beam Pro's rotation sensor (implemented). Walking breaks alignment. Real 6DoF alignment would need ARCore on the Beam Pro, which is **[OPEN]**; the app asks ARCore on the device |
| Can I see it in the Air 2? | **Yes, as a flat screen**: the Beam Pro shows the app in the glasses the way it shows any Android app. The camera picture is a video in a window, **not** registered to the real slope you see through the lenses |

## 2. What was checked

### 2.1 XREAL SDK camera APIs [SDK][DOC]

* `XREALPlugin.StartRGBCameraDataCapture / TryAcquireLatestImage / TryGetRGBCameraDataPlane`
  (`Runtime/Scripts/XREALRGBCamera.cs`) read the **glasses'** RGB camera. Every user of them
  checks `XREALPlugin.IsHMDFeatureSupported(XREALSupportedFeature.XREAL_FEATURE_RGB_CAMERA)`.
  "HMD" is the glasses. If that check fails, video capture falls back to
  `NullDataFrameProvider` (virtual content only), as in `XREALVideoCapture.cs:238` and
  `FrameCaptureContext.cs:126`.
* docs.xreal.com, *Camera → Access RGB Camera*: "The RGB camera is a feature that allows you to
  access the RGB camera images from the XREAL glasses … Currently, only the RGB camera accessory
  Eye for the XREAL One series glasses supports this feature."
* docs.xreal.com, *XREAL Devices → Compatibility*: Air/Air 2/Air 2 Pro have 3DoF head tracking,
  with **No** for plane tracking, image tracking, hand tracking, depth mesh and spatial anchor.
  "XREAL Air, Air 2, and Air 2 Pro have no camera, hence no tracking features other than
  rotations." Their *First Person View* is "Application" only, meaning no real-world image.
* The SDK has **no** API for the Beam Pro's (host device's) own cameras.

### 2.2 Beam Pro rear cameras

* The hardware has two 50 MP rear cameras, used by XREAL's own camera app for 3D (stereo)
  photos and video. That is press and spec coverage, not developer documentation.
* XREAL publishes no developer API for the stereo pair or for a Beam Pro camera pipeline.
  For a third-party app, the cameras are whatever Android's `CameraManager` lists **[OPEN]**:
  one or two back cameras, or a logical multi-camera. The app's diagnostics list every camera
  id, its facing, focal length, sensor size and whether it is a `LOGICAL_MULTI_CAMERA`.
* **Camera access in glasses mode [OPEN].** Android lets any app with the `CAMERA` permission
  open a camera unless the camera is disabled by device policy
  (`DevicePolicyManager.getCameraDisabled`), in use by a higher-priority client, or blocked by
  the OS. An XREAL community thread reports camera access being refused on a phone while
  connected to the older Nreal Light glasses. I could not read that thread from here; the host
  is blocked. So the prototype does not assume access. It checks device policy, watches
  `CameraManager.AvailabilityCallback`, and shows CameraX's exact error on screen and in
  logcat (`SkiGateHud` tag).
* Using stereo depth from the two rear cameras would need simultaneous access to both physical
  cameras, plus calibration data XREAL does not publish. Not attempted.

### 2.3 Tracking options to keep gates aligned

| Method | Status on this hardware | Used? |
|---|---|---|
| XREAL spatial anchors / plane detection | Requires 6DoF glasses (Air 2 Ultra, or One + Eye) **[DOC]** | No |
| Air 2 head tracking (3DoF) | Measures where your **head** points, not where the **Beam Pro camera** points. They are separate devices with no calibrated link, so head rotation cannot stabilise a camera image | No |
| **Beam Pro rotation-vector sensor** (gyro + accelerometer + compass) | Available on standard Android. Tells which way the camera points. A virtual gate defined as a 3D point relative to the standing spot stays on the same pixel while the camera **only rotates** | **Yes** |
| ARCore 6DoF on the Beam Pro camera | ARCore works only on certified devices. Google's device list could not be fetched from this environment, and the Beam Pro is not confirmed. The app calls `ArCoreApk.checkAvailability()` **[JAR]** and shows `SUPPORTED_*` or `UNSUPPORTED_DEVICE_NOT_CAPABLE` on the device. Even if supported, fresh snow has few visual features, so tracking quality on a slope is uncertain | **Check only** |
| Own visual feature tracking (optical flow, e.g. OpenCV) | Could stabilise 2D drift, but needs depth or a ground model to place gates. Large dependency, unvalidated on snow | No (future) |
| GPS anchoring | ±3–15 m: far too coarse to pin a gate to a pixel at 5–40 m range | Stored only as a reference for where the plan was made |

### 2.4 Air 2 3DoF limits

* The Air 2 reports head **rotation** (yaw, pitch, roll) only. It cannot know if you step
  sideways or walk downhill, so world-locked content drifts as soon as you move.
* The Air 2 has no camera, so the glasses cannot see the slope. Nothing can be placed on, or
  occluded by, the real terrain from the glasses' side.
* The Air 2 is **optical see-through**: you see the real slope through the lenses. Showing the
  Beam Pro camera picture there means a second, offset view of the slope in a floating window.
  It is a preview screen, not AR registration. Making the overlay match the real view through
  the lenses would need the glasses' pose relative to the slope (6DoF plus a camera on the
  glasses).
* The native app doesn't read the Air 2 IMU. That needs the XREAL SDK (the Unity project).
  Adding head tracking would only move the floating window; it would not make gates line up
  with the real slope.

### 2.5 Display path to the glasses

Same finding as in README §2.4. The app makes no XREAL calls. The Beam Pro shows the app in the
glasses as a virtual screen, and the prototype has a **GLASSES VIEW** (full-screen camera +
gates, no editing controls) for that. Whether the Beam Pro also hands apps a separate
presentation display, which would allow "editor on the Beam Pro, preview in the glasses" at the
same time, is **[OPEN]** and listed on the Device check screen.

## 3. What the prototype does (and claims)

**Camera course planner** (home → *CAMERA PLANNER*), for use while standing still:

1. Opens the **back camera** through CameraX (`ProcessCameraProvider`, `Preview`, `PreviewView`
   **[JAR]**). The full sensor field of view is kept by asking for a 4:3 stream.
2. Works out the displayed field of view from Camera2 characteristics
   (`LENS_INFO_AVAILABLE_FOCAL_LENGTHS`, `SENSOR_INFO_PHYSICAL_SIZE` via `Camera2CameraInfo`),
   with a manual FOV trim for calibration.
3. **Tap the picture to add a gate** (red/blue alternate). The tap becomes a viewing ray using
   the camera direction from the rotation sensor. The ray is intersected with a **ground model**
   you set: camera height above the snow, slope angle, and downhill direction ("downhill = where
   I point"). The gate is then a 3D point (metres east/north of you).
4. **Select / drag to move**, delete, recolour, **reorder** (up/down), clear.
5. Gates (two poles and a panel, numbered) are drawn **over the live picture** each frame by
   projecting their 3D corners with the current camera direction. Turning the camera keeps
   them in place; a ◀ ▶ trim corrects compass error.
6. **GLASSES VIEW**: camera + gates full screen for the Air 2 virtual screen.
7. **Save / load** layouts (`.camcourse` text files). Each layout includes the ground model,
   the gates and, if available, the GPS position where it was planned.
8. Diagnostics: camera ids and properties, preview resolution, device-policy camera block,
   camera-availability callbacks, ARCore availability, rotation-sensor status.
9. Same safety rule as the 3D view: the overlay is **hidden above 5 km/h** of live GPS speed.

It **does not** claim:

* that gates are anchored to the physical world;
* tracking when you walk (translation is not measured; gates slide if you move);
* distances accurate to anything beyond the ground model you entered. A wrong camera height
  or slope makes gates appear nearer or farther than intended.

## 4. Upgrade paths, if you want real anchoring

| Goal | Needs |
|---|---|
| Gates locked to the slope while you walk, on the Beam Pro screen | ARCore support on the Beam Pro (check the Device check line), or a phone that ARCore supports, plus enough texture on the snow |
| Gates locked to the slope **in the glasses** | 6DoF glasses with cameras (XREAL Air 2 Ultra, or XREAL One + Eye) and the XREAL SDK's plane detection and anchors |
| Gates at real surveyed positions | Survey each gate with an RTK GNSS receiver (cm-level), then place them in the geo course (V2) |

## 5. Proof-of-concept results (after building)

Run in this repo's container, on an Android 11 emulator with its synthetic back camera
**[EMU]**:

* CameraX opened the back camera from a normal third-party app with the `CAMERA` permission
  (`state=LIVE`, 4:3 stream). Camera2 characteristics were readable: `f=3.30 mm`,
  `sensor 3.20×2.40 mm`, which gives a 52°×40° lens FOV.
* Taps became gates at the expected ground distances (12.6–30.0 m with a 1.6 m camera height).
  Changing the emulated device tilt from −5° to −14° moved every gate on screen by the
  expected amount.
* ARCore on the emulator image: `UNKNOWN_ERROR` (no Google Play Services for AR), shown as
  "could not determine".
* **Not provable on the emulator:** that gates stay on the same real-world spot as you turn,
  because the emulator's camera picture ignores its virtual sensors; and anything about the
  Beam Pro's camera policy in glasses mode. Both need the Beam Pro. The app's Device check and
  the planner's status line report them.
