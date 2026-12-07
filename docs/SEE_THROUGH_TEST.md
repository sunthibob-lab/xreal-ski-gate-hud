# See-through display test (XREAL Air 2 + Beam Pro)

The first step before any more glasses features: **a transparent background with one red and
one blue 3D pole**, checked on the real Air 2 and Beam Pro.

> Stationary test. Stand or sit still, indoors or somewhere safe. Never wear it while skiing.
> Nothing here guides anyone through gates.

**Status:**
* Built and checked in software (below).
* **Not yet run on an Air 2 / Beam Pro.** I have no XREAL hardware, so the on-glasses results in
  §5 are yours to fill in.
* Until you've done that, nobody should claim this works on the glasses.

## 1. How the see-through works (and what was checked)

The Air 2 is an **optical see-through** display. Each lens adds light from a micro-OLED panel on
top of the real world.
* A **black** pixel adds no light, so it shows the real world.
* There is no camera on the Air 2, and nothing needs to be "composited" with a video.
* The correct background is black with nothing behind the virtual objects.

| Claim | Source |
|---|---|
| Black = transparent | XREAL design guide: *"Whiter = occludes more … Black = Transparent"* |
| Camera set-up | XREAL's own **`XR Interaction Setup.prefab`** (SDK 3.1.0, `com.xreal.xr/Runtime/Prefabs`) overrides the XR camera to `m_ClearFlags: 2` (**Solid Color**) and `m_BackGroundColor` **r 0, g 0, b 0**. The SDK's virtual-controller camera uses (0, 0, 0, **0**). The test scene uses Solid Color **(0, 0, 0, 0)**, so both the colour and the alpha are zero |
| Stereo | `XREALSettings.StereoRendering` (SDK 3.1.0): `SinglePassInstanced` (default) or `MultiPass`. The XREAL display subsystem renders one view per eye |
| Air 2 tracking | SDK enum `XREALDeviceType.XREAL_DEVICE_TYPE_AIR2`, category `XREAL_DEVICE_CATEGORY_VISION`. The README's earlier finding is **3DoF (rotation only)**. The test scene now **asks the glasses** with `XREALPlugin.IsHMDFeatureSupported(XREAL_FEATURE_PERCEPTION_HEAD_TRACKING_POSITION)` instead of assuming |

## 2. Two test paths, and what each can prove

| | **A. Unity + XREAL SDK** (`unity/XrealSkiGates`) | **B. Native app** (Home → *Glasses see-through test*) |
|---|---|---|
| Background | Camera clears to (0,0,0,0); no skybox, no fog, no video, no camera texture | Pure black view; system bars hidden (mirror mode) |
| Poles | Real 3D meshes: 24-sided tube, Ø 27 mm × 1.80 m, lit with the built-in Standard shader so they look round | Shaded drawing of a round tube, sized for its distance (assumes the frame fills the Air 2's published 46° diagonal view) |
| Both eyes | **True stereo**: a separate view per eye from the XREAL display subsystem. Poles have real depth | **Same image to both eyes** (Android 2D). No depth |
| Head tracking | **3DoF**: turn your head and the poles stay where they are | **None**: the poles are fixed to your view |
| Anchored to the room? | **No.** Rotation only; walking moves the poles with you | **No** |
| Self-check on screen | Yes (see §3) | Pixel count of the rendered frame |

**Path A** is the real test for this request (both eyes, perspective, depth). **Path B** checks
that the plain-Android output the current app uses (Live Run's glasses HUD) is really black.

## 3. Path A: Unity test scene

1. Set up the project as in the README §3:
   * Unity 2022.3;
   * `com.xreal.xr.tar.gz` 3.1.0 in `unity/XREAL-SDK/`;
   * menu *Ski Gates → 1. Configure Android Player Settings*;
   * tick XREAL in XR Plug-in Management, then *Project Validation → Fix All*;
   * *Initial Tracking Type* **MODE_3DOF**.
2. Menu **Ski Gates → 0. Create See-Through Test Scene (start here)**.
   * This writes `Assets/SkiGates/Scenes/SeeThroughTest.unity` and puts it **first** in Build
     Settings.
   * The scene contains exactly: a black camera with `HeadPoseDriver`, one directional light, and
     the `SeeThroughTestApp` object (two poles and the self-check text).
3. Menu **Ski Gates → 3. Build APK**. Or from the command line:
   `-executeMethod SkiGates.EditorTools.SkiGatesSetup.BatchBuildSeeThroughTest`
4. Install on the Beam Pro, connect the Air 2, and start the app (from MyGlasses / Nebula, as
   in README §3).
5. On the glasses, the poles float 5 m ahead, centred at eye level, 1 m apart. A small text block
   sits below them:

```
SEE-THROUGH TEST  ·  stand still  ·  not for use while skiing
OK   Background: solid colour RGBA(0,0,0,0)
OK   Scene content: only the 2 poles and this text; no camera feed, video or backdrop
OK   XR display: <device>, display running
OK   Provider: reports a see-through (non-opaque) display     <- XRDisplaySubsystem.displayOpaque
OK   Stereo: two eye views, SinglePassInstanced, 1 pass(es), eye separation 63.0 mm
OK   Head tracking: 3DoF rotation from the glasses. Position is NOT tracked; the poles are not anchored to the room
     Glasses: XREAL_DEVICE_TYPE_AIR2, tracking MODE_3DOF, NO position tracking (3DoF): ...
Poles: Ø27 mm × 1.80 m, 1.0 m apart, 5 m ahead (red + blue); each ≈ 0.31° wide ≈ 15 px
```

(That is the expected output, written out by hand, not a capture from hardware.)

* Every value comes from a real API at run time:
  * `XRSettings`;
  * `XRDisplaySubsystem.running` / `displayOpaque` / `GetRenderPassCount()`;
  * `Camera.stereoEnabled`;
  * the distance between the left and right `Camera.GetStereoViewMatrix` eye positions;
  * `XREALPlugin.GetDeviceType` / `GetTrackingType` / `IsHMDFeatureSupported`;
  * a scan of every active renderer that the XR camera draws.
* Anything unexpected shows as **FAIL** or **??**, never a made-up OK.
* The same line goes to the log once, a few seconds after start:
  `adb logcat -s Unity | grep "SEE-THROUGH"`.

**Controls** (Beam Pro virtual controller, or a keyboard):

| Input | Action |
|---|---|
| Tap touchpad (Space) | Hide / show the text, to see the poles alone |
| Swipe up / down (↑ ↓) | Distance 3 / 5 / 8 / 12 m |
| Swipe left / right (C) | Which poles: both → red → blue → **none (blank frame)** |
| App button (R / H) | Recenter straight ahead |

## 4. Path B: native app test

* **Home → tools row → *Glasses see-through test***.
* **Presentation display:** if Android hands the app the glasses as their own display, the poles
  go there. The Beam Pro shows *Closer / Farther / Which poles / Close* and the pixel self-check.
* **Mirror mode:** otherwise the whole screen becomes the test frame:
  * tap: distance;
  * long-press: which poles;
  * Back: leave.
  * The help line disappears after 5 s.
* **Pixel self-check:** the frame is rendered to a bitmap and every pixel counted. *PASS* means
  every pixel that is not part of a pole is exactly (0,0,0).
  * Unit test `SeeThroughTestScreenTest` does the same in CI and samples the corners, the gap
    between the poles and the pole colours.
* Checked on the Android emulator (2160 × 1080, mirror mode): the system bars hide, and the
  device's own screenshot is 98.43 % pure black. All the non-black pixels are the two poles
  ([screenshot](img/see_through_native_emulator.png)). The emulator has no glasses, so this proves
  the output, not what the lenses show.
* **Live Run:** when the glasses are a presentation display, Live Run now puts the black glasses
  HUD there **automatically** on opening, so the glasses never show the opaque dashboard.
  * In mirror mode it still needs the *Glasses HUD* button, because the glasses then show
    whatever the Beam Pro screen shows.

## 5. Checklist on the Air 2 + Beam Pro (fill in)

| # | Check | How | Path A | Path B |
|---|---|---|---|---|
| 1 | Completely transparent background | Look at a lit room. No dark rectangle, grey haze, frame edge or glow anywhere in view. Switch to *none (blank frame)*: the glasses should look like plain tinted lenses | ☐ | ☐ |
| 2 | One floating red 3D pole | Round-looking tube, lighter on one side, no box around it | ☐ | ☐ |
| 3 | One floating blue 3D pole | Same, 1 m to the right | ☐ | ☐ |
| 4 | Real world visible around the poles | Room detail visible right up to the pole edges and between them | ☐ | ☐ |
| 5 | Correct in both eyes | Close the left eye, then the right: each eye sees both poles. With both open there is **one** pole each, not doubled. A: poles appear at a distance and get thinner when moved farther (swipe). B: expected flat (same image both eyes) | ☐ | ☐ (flat expected) |
| 6 | On the actual Air 2 and Beam Pro | Write the device names and the *Glasses* line from the self-check | ☐ | ☐ |
| 7 | No opaque background or video | Self-check *Background* and *Scene content* show OK (A), pixel check PASS (B). Hide the text (tap) and confirm nothing but the two poles is visible | ☐ | ☐ |

If anything appears in **only one eye** in path A:
* switch *XREAL → Stereo Rendering Mode* to **MultiPass** and rebuild;
* single-pass instancing needs shaders that support it, and the built-in Standard and text
  shaders used here should.

Report which mode fixed it.

## 6. Tracking and anchoring: what is genuinely possible

* **Air 2: rotation only (3DoF).**
  * The test scene keeps the poles still while you turn your head. It cannot keep them on a real
    spot when you move.
  * The Air 2 has no cameras, so the SDK's anchors, planes and meshing (AR Foundation samples)
    don't apply to it.
  * The self-check asks the SDK directly; if it ever reports position tracking as supported,
    tell me and we'll revisit.
* **Beam Pro cameras** are ordinary Android cameras.
  * They are not linked to the glasses' head pose by any XREAL API.
  * Camera access does **not** give spatial anchors (README, camera planner section).
* **GPS** (± several metres, heading ±10° or worse) cannot pin a virtual gate to a real spot.
  * The Hill Map uses it only to show where you are on the map, labelled with its accuracy.
* **Genuine world anchoring** needs 6DoF glasses: Air 2 Ultra (`XREAL_DEVICE_TYPE_AIR2_ULTRA`), or
  the One series with the Eye camera. Even then:
  * anchors hold to what the cameras can see nearby;
  * they don't make a GPS-placed ski course line up with the slope.

## 7. Next, only after §5 passes

1. Load a saved Buck Hill course into the glasses view: gates as red/blue pole pairs with
   numbers. This is a **stationary, 3DoF preview** placed relative to a chosen viewpoint (the
   start, the finish or your GPS fix), with north set by a one-time alignment. Labelled as
   **not anchored**.
2. Minimal glasses HUD: speed, run timer, GPS status, course name. The detailed dashboard stays
   on the Beam Pro.
