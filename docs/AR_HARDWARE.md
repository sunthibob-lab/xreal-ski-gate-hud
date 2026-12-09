# AR hardware validation

## OPEN BUG (v5.4.0, reported on a real Air 2 + Beam Pro): background not transparent

**Status: NOT FIXED. Not verified on hardware.** v5.4.1 adds a minimal test and changes that
remove one confirmed cause. The issue stays open until you see the room through the glasses.

**Report.** With the AR Preview open, the real surroundings were not visible through the Air 2.
A black background was seen instead.

**How the app sends frames to the glasses (v5.4.0).** Android shows the glasses in one of two
ways:
* as a separate *presentation display*, where the app draws its own window on it;
* as a mirror of the Beam Pro screen, which can be a 2D app window placed in the Beam Pro's
  spatial (NebulaOS) view.

The AR Preview draws with OpenGL ES 3 into a `GLSurfaceView`, an opaque RGB surface cleared to
(0,0,0,1). XREAL documents black as see-through on its displays: black pixels add no light.

**What was found in the code.**
1. **Confirmed defect: non-black UI was sent to the glasses.** With no separate display (mirror
   mode), the AR Preview opened with its navigation rail (#090B0D) and side panel (#161B21,
   with white text) on screen. Those pixels are not black, so on the glasses they glow as a
   grey rectangle over about 40 % of the picture. Only the 3D area was black.
   * Fixed in v5.4.1: in mirror mode, the AR Preview starts full screen, so only the 3D view is
     shown. The status line fades after 3 s; tap to show the controls.
2. **What a display cannot do.** The Air 2 combines the real view with the image additively.
   Displayed pixels cannot block real light. If the room is completely invisible, light is being
   blocked physically. Check these before anything else:
   * the snap-on **light shield** is attached;
   * a **dimming** setting is turned up (Air 2 Pro / models with electrochromic dimming);
   * the room is very dark.
3. **Not known without the hardware.**
   * Whether the Beam Pro's spatial view composites the app window or the GL `SurfaceView`
     layer onto something non-black.
   * Whether the micro-OLED shows a visible black level.

   The minimal test below separates these cases.
4. **Unity / XREAL SDK.** In the Unity viewer, the XREAL XR plugin renders stereo directly,
   with the camera cleared to black. v5.4.1 makes every Unity scene clear to (0,0,0,0) (black,
   alpha 0), as the existing Unity see-through test scene already did. That is the standard XR
   setting for a transparent background. It is still unbuilt and untested on hardware.

**Minimal transparency test** (AR Preview, Diagnostics or Settings → *Glasses transparency
test*). It shows one red and one blue 3D pole, 3 m ahead and 1 m apart, and nothing else. There
are three rendering methods:

| Method | What it changes |
|---|---|
| OpenGL, opaque black | Exactly the AR Preview's original method (GLES 3, cleared to (0,0,0,1)) |
| Plain Android view, black | No OpenGL and no SurfaceView: a normal view painted #000000 |
| OpenGL, transparent (alpha 0) | RGBA surface on top, cleared to (0,0,0,0), transparent window |

For each method:
* the app **reads back the frame it rendered** and reports the share of pure-black pixels and
  any dim non-black ("background clean" or "BACKGROUND NOT BLACK");
* you answer two questions: is the room visible around the poles, and are both poles visible.

A method can be selected for the AR Preview **only after you answered Yes to both**. Until
then, the AR Preview keeps the original method. The results appear on the Diagnostics page.

![transparency test frame](img/transparency_test_render.png)

*(Software render of the test frame. It shows what the app sends, not what the glasses show.)*

**How to read the results:**
* Frame clean, but no room visible with any method → light is blocked physically (shield,
  dimming, lighting) or the display path adds a background. That is outside this app's frames.
  Try the Unity viewer, which renders through the XREAL SDK.
* Room visible with one method only → use that method (the button appears after your Yes
  answers).
* Frame reported **not** clean → the app's frame is wrong. Send me the Diagnostics report.

---

## v5.4: what works, what is unverified, how to check it

**Status, stated plainly.** None of v5.4 has been run on a Beam Pro or on XREAL Air 2 glasses.
No physical device was available to the development environment. The Android emulator could
not start there either: the x86_64 image needs KVM hardware acceleration, and the build machine
has none. Everything below that says "tested" means unit tests, Robolectric tests or software
renders on a Linux build machine. The tools in this version are there so that **you** can
verify the glasses yourself, stationary and safely, and record what you saw.

## 1. Test matrix

| Feature | Physically tested on Beam Pro + Air 2 | Emulator | What was tested |
|---|---|---|---|
| Black background is see-through | **No** | No (no KVM) | Software render of the exact `SceneFrame`: ≥ 95 % pure black pixels (`ArPreviewRenderTest`) |
| Red and blue gates visible | **No** | No | Software render: red and blue pixels present, ≥ 8 gates in view from the start of a Buck Hill course |
| No opaque background | **No** | No | GL clear colour is (0,0,0,1); no terrain, grid or sky is drawn in AR mode (unit test checks every box's colour) |
| Both-eye rendering (mirror / same image) | **No** | No | Not testable without glasses |
| Side-by-side stereo (optional) | **No** | No | Software render: two half-width views, eyes 63 mm apart, parallax matches the geometry to 2 px |
| Calibration: centre, eye offset, roll, size, distance | **No** | No | Software render: each adjustment moves the pixels by the predicted amount (`calibrationPatternAndItsAdjustmentsMoveThePixels`); Robolectric: buttons → saved prefs → AR Preview uses them |
| AR diagnostics page | **No** | No | Robolectric: report content and wording; nothing invented (`ArHardwareToolsTest`) |
| 3D course inspection | **No** | No | Robolectric: AR Preview → Course Creator inspection, gate stepping, camera presets |
| Unity viewer launcher | **No** | No | Robolectric: honest dialog when missing; GPX + eye height passed when installed |
| Unity viewer (separate app) | **No** | n/a | **Not built** (no Unity Editor available). C# compiled against the UnityEngine 2021.3 / 2022 module references and the Android JNI API; 21 core tests pass under `dotnet test` |
| Unity head tracking (3DoF) | **No** | n/a | Code reads `XRNode.Head` rotation through the XREAL XR plugin. Compile-checked only. **Never run** |

## 2. Android renderer vs Unity viewer vs XREAL SDK

| | Android AR Preview (this app) | Unity viewer (`unity/XrealSkiGates`, separate APK `com.skigatehud.xreal`) |
|---|---|---|
| How it reaches the glasses | Android `Presentation` on a separate display, or mirror mode (full screen) | XREAL SDK 3.1 XR plugin (stereo rendering by the SDK) |
| Head tracking | **None.** Android has no public API for the Air 2 IMU, so the gates turn with your head (head-relative) | Written to use the Air 2's 3DoF rotation (`UnityEngine.XR.InputDevices`, `XRNode.Head`). **Unverified** |
| World-locked gates | No | No. The Air 2 is 3DoF: no head position and no spatial anchors. North is aligned once, by compass, with a tap |
| Stereo | One image to both eyes. Optional side-by-side (glasses must be in their SBS mode; unverified) | Per-eye rendering by the XREAL plugin (as documented by XREAL; unverified here) |
| Terrain heights | Lidar terrain (USGS 2022 or MN DNR 2011); occlusion by the slope | **New in v5.4:** gate heights from the GPX `<ele>` (lidar ground written by this app), relative to an interpolated ground height at the viewer. No terrain mesh and no occlusion |
| Gate shape | GS gate: two poles and a panel per side | **New in v5.4:** same GS shape (was one full-width panel) |
| Course input | Saved courses | **New in v5.4:** "Open in Unity viewer (3DoF)" passes the course GPX and eye height in the launch intent. A file in `persistentDataPath` or the built-in sample still works |
| Performance | GLES 3.0, a few hundred boxes, draws on demand. The diagnostics page measures this device's fps | Not measured (never run) |
| Built and installable today | **Yes** (`dist/SkiGateHud-v5.4.0-*.apk`) | **No.** Must be built in the Unity Editor with the XREAL SDK tarball |

**Decision.** The Unity viewer is the only path that could turn the gates with your head, but it
cannot be built or run here, and merging Unity into this Android app (Unity as a Library) would
replace a working, tested renderer with an unverified one. So v5.4 keeps the two apps separate
and connects them:
* AR Preview → **Open in Unity viewer (3DoF)** starts the Unity app, if it is installed, with the
  current course.
* If it is not installed, the app says so and explains why. Nothing else depends on it.

Earlier documentation said the Unity build "supports head tracking". That was too strong. The
accurate statement is: the Unity build is *written to use* the XREAL XR head pose, compiles, and
has never been run on the glasses.

## 3. See-through check (do this first, standing still, off the slopes)

1. Connect the Air 2 to the Beam Pro. Open **AR Preview → Diagnostics**. The *Glasses / displays*
   section lists what Android reports: a second "presentation" display, or none (mirror mode).
   The app cannot tell you the glasses' model or firmware and does not try.
2. Tap **Show the test pattern** (the calibration screen). In mirror mode use **Full screen**.
3. Look through the glasses and answer the seven questions on the diagnostics page:
   * Is the real environment visible?
   * Are black areas fully transparent?
   * Is the red gate visible?
   * Are the blue gates visible (check in the AR Preview)?
   * Is there no opaque box?
   * Does each eye see the picture?
   * In SBS mode, does the cross fuse into one?

   The answers are saved with the time and display name, and shown as **"reported by you, not
   measured"**.
4. **Copy report** puts the whole page on the clipboard to share.

## 4. Calibration (stationary)

**AR Preview → Calibrate** (also under Settings) shows a pattern on black:
* a horizon line 400 m ahead at eye height;
* a centre cross 6 m ahead;
* one red 4 m GS gate at 5, 10 or 20 m;
* ground bars every 5 m.

![calibration pattern](img/ar_calibration_pattern_render.png)

| Step | Control | Effect (applied in `FrameProjection`, shared by the GL renderer and the tests) |
|---|---|---|
| Centre | ◀ ▶ ▲ ▼ (1 % steps) | Shifts the image in normalised device units |
| Left/right eye | Closer / Apart | SBS only: left image −offset, right image +offset |
| Horizon | ↺ ↻ (0.25°) | Rolls the camera's up vector about the view direction |
| Gate size | Smaller / Bigger (×0.02) | Magnification: field of view = 2·atan(tan(fov/2)/scale) |
| Gate distance | Nearer / Farther (0.5 m) | Moves the viewpoint back or forward along the view direction |

**Save** stores the values, **Undo changes** reverts unsaved edits, and **Reset** returns to the
defaults. The AR Preview applies the saved values and shows them in its panel.

Calibration is visual and by eye. It does not add tracking, and alignment is unverified on the
real hardware until you check it.

## 5. Positioning improvements in the AR Preview

* **Auto pitch.** The view now tilts toward the median elevation angle of the visible gates
  ahead, instead of a fixed −6°. "Face the course" re-applies it.
* **Occlusion.**
  * Gates whose pole tops are behind the slope are not drawn ("behind the slope").
  * New: gates whose base is behind a rise but whose tops are visible are drawn and marked
    "base behind a rise".
* **Perspective.** Each gate's apparent width in degrees is listed, including foreshortening
  when the gate is seen from the side. Gates face along the course direction.
* **Eye position.** The eye sits on the lidar ground at the viewpoint plus your eye height
  (Settings), moved by the calibration distance offset. The ground elevation used is published
  to the diagnostics page.
* **Labels.** The screen still says **HEAD-RELATIVE · NOT WORLD-LOCKED**. GPS viewpoints carry
  their ± accuracy.

## 6. 3D course inspection

**AR Preview → Inspect the course in 3D** opens the Course Creator's preview on the lidar terrain:
* views: Overview, Side view, From start, From finish, and Gate ◀ ▶ close-ups;
* each gate shows its number, colour, elevation, distance from the previous gate and height change;
* the course length and drop are in the summary;
* gates outside mapped OpenStreetMap runs get an amber ring and "⚠ off run" on the 3D view, and
  "⚠ OFF RUN" in the table;
* without run data the screen says the check was not done.

## 7. Honesty rules kept

* No hardware value is invented. Displays, USB devices, sensors, GPS and compass accuracy come
  from Android, and each line names its source.
* GPS is ± metres, never centimetres.
* Head-relative is never shown as world-locked.
* Black transparency is not assumed: it is listed as unverified until you answer the checklist.
* Spatial anchors are not claimed. Beam Pro camera access does not provide them, and this app
  does not use them.
