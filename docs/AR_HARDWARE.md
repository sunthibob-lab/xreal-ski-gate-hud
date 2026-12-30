# Glasses hardware validation (v8.0, treadmill gates)

## OPEN BUG (reported on a real Air 2 + Beam Pro in v5.4.0): background not transparent

**Status: NOT FIXED. Not verified on hardware.** The tools below exist so it can be checked. The
issue stays open until you see the room through the glasses with the treadmill view running.

**Report.** With the old AR Preview open, the real surroundings were not visible through the
Air 2. A black background was seen instead.

**How the app sends frames to the glasses.** Android shows the glasses in one of two ways:
* as a separate *presentation display*, where the app draws its own window on it (the treadmill
  gates then go there and the phone stays the controller);
* as a mirror of the Beam Pro screen, which can be a 2D app window placed in the Beam Pro's
  spatial view.

The treadmill view draws with OpenGL ES 3 into a `GLSurfaceView` cleared to (0,0,0,1) unless you
picked another method in the transparency test. XREAL documents black as see-through: black
pixels add no light.

**What is known.**
1. **Non-black UI sent to the glasses glows.** In mirror mode the glasses show the whole phone
   screen, including the grey control panel and the bottom bar. Use **Full screen (mirror
   mode)** on the treadmill screen: only the black view and its numbers remain. Tap the view to
   get the controls back; keys keep working.
2. **What a display cannot do.** The Air 2 adds light; it cannot block real light. If the room is
   completely invisible, light is being blocked physically. Check the snap-on **light shield**,
   any **dimming** setting, and the room lighting first.
3. **Not known without the hardware:** whether the Beam Pro's spatial view composites the app
   window or the GL layer onto something non-black, and whether the micro-OLED shows a visible
   black level.

**Minimal transparency test** (Settings or Glasses → *Transparency test*): one red and one blue
pole, 3 m ahead and 1 m apart, nothing else, with three rendering methods:

| Method | What it changes |
|---|---|
| OpenGL, opaque black | The treadmill view's default (GLES 3, cleared to (0,0,0,1)) |
| Plain Android view, black | No OpenGL and no SurfaceView: a normal view painted #000000 |
| OpenGL, transparent (alpha 0) | RGBA surface on top, cleared to (0,0,0,0), transparent window |

For each method the app reads back the frame it rendered and reports the share of pure-black
pixels; you answer whether the room and both poles are visible. A method is used by the
treadmill view **only after you answered Yes to both**.

![transparency test frame](img/transparency_test_render.png)

*(Software render of the test frame. It shows what the app sends, not what the glasses show.)*

How to read the results:
* Frame clean, but no room visible with any method → light is blocked physically or the display
  path adds a background. That is outside this app's frames.
* Room visible with one method only → use that method (the button appears after your answers).
* Frame reported **not** clean → the app's frame is wrong. Send the Glasses diagnostics report.

## 1. Test matrix

Nothing in v8.0 has been run on a Beam Pro or XREAL glasses: no device was available to the
development environment. "Tested" below means JVM unit tests, Robolectric tests or software
renders on a Linux build machine.

| Feature | On Beam Pro + Air 2 | What was tested |
|---|---|---|
| Gates arrive at the set rhythm | **No** | Core: gate *n* reaches the viewer at lead-in + *n*·interval (within one 60 Hz frame); varied rhythm stays within ±20 %; count-in, pause, stop, finish. Robolectric: three gates pass at 1.1 s on the screen, HUD shows 3/30 |
| Gates on screen and big enough | **No** | Projection test: the first gate is on screen and ≥ 8 % of the frame height for every offset and interval |
| Black background | **No** | Software render: background pure black; see the open bug above |
| Glasses presentation display | **No** | Not tested: Robolectric offers no presentation display here. Code path unchanged from the earlier indoor demo |
| Calibration and side-by-side applied to the treadmill view | **No** | Unit test: the saved calibration and the SBS eye distance reach every treadmill frame |
| Rendering method from the transparency test | **No** | Robolectric: after your Yes answers the treadmill view uses the canvas method |
| Keys (keyboard, gamepad, media remote) | **No** | Robolectric: ↑ changes the rhythm, Space starts, R stops |
| Beep on gates and count-in | **No** | Not tested (Android `ToneGenerator`; may be silent on some devices) |

## 2. Diagnostics

**Glasses** (bottom bar) shows what Android reports about displays and USB devices, what the
treadmill view is doing (output display, frames drawn, set status), and the tracking facts:
no head tracking, no position tracking, gates not judged. The app cannot read the glasses'
model, firmware or motion sensors and says so. **Copy report** puts the page on the clipboard.

## 3. Calibration (belt stopped)

**Glasses → Show the test pattern** (also under Settings) shows a pattern on black: a horizon
line, a centre cross, one red gate at 5, 10 or 20 m, and ground bars every 5 m.

![calibration pattern](img/ar_calibration_pattern_render.png)

| Step | Control | Effect (applied in `FrameProjection`, shared by the GL renderer and the tests) |
|---|---|---|
| Centre | ◀ ▶ ▲ ▼ (1 % steps) | Shifts the image in normalised device units |
| Left/right eye | Closer / Apart | SBS only: left image −offset, right image +offset |
| Horizon | ↺ ↻ (0.25°) | Rolls the camera's up vector about the view direction |
| Gate size | Smaller / Bigger (×0.02) | Magnification: field of view = 2·atan(tan(fov/2)/scale) |
| Gate distance | Nearer / Farther (0.5 m) | Moves the viewpoint back or forward along the view direction |

**Save** stores the values; the treadmill view uses them from the next frame. Calibration is by
eye. It does not add tracking.

## 4. Removed in v8.0

The AR Preview of hill courses, the Unity viewer and its 3DoF head tracking, GPS viewpoints and
the 3D course inspection were removed with the GPS and hill features. They are in the branch
`archive/v7-gps-hill`.

## Sources

* [XREAL Compatibility](https://docs.xreal.com/XREALDevices/Compatibility)
* [Getting Started with XREAL SDK](https://docs.xreal.com/Getting%20Started%20with%20XREAL%20SDK)
* [XREAL Glasses](https://docs.xreal.com/XREALDevices/XREAL%20Glasses)
