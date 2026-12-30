# XREAL Ski HUD — Version 8.0 (treadmill gates)

An Android app for **stationary use on a ski treadmill** (an indoor revolving slope). Virtual red
and blue slalom gates come towards you on the XREAL glasses, or on the phone screen, at a rhythm
you set. A helper can run the set from the phone or with a keyboard, gamepad or media remote.

> ⚠️ **Safety. Read this before using it on a belt.**
> * Use it **only where the treadmill's owner or the facility allows** glasses and phones on the
>   belt. Some indoor slopes prohibit electronic devices while skiing. The Alpine Factory's Terms
>   say: *"The use of cellular phones, headphones or other electronic devices is prohibited while
>   skiing or snowboarding on the slopes"* ([thealpinefactory.com](https://thealpinefactory.com/), footer, read 20 Dec 2026).
> * Have an **instructor or helper at the belt's stop control**, and know how to stop it yourself.
> * Run the **see-through test with the belt stopped** first. If you cannot see the room clearly
>   around the gates, do not wear the glasses on the belt. The open bug below says why.
> * The app **does not track you**. It cannot see your position, the belt, the room or other
>   people, and it does not judge whether you went round a gate.
> * Start slowly; take the glasses off if anything feels wrong.

## What changed in v8.4

Each pole now stands on a **dark hinge**: a short dark-grey block (14 cm tall, 11 cm wide) at the
base that stays upright, with the pole pivoting at its top when it is knocked, like a real
slalom hinge. The whole pole is still 1.8 m tall and drawn 7 cm thick. Dark grey shows only
faintly on see-through glasses (dark is close to transparent there); that is untested.

![Close-up: upright red, next (white cap) blue, knocked red, each on its hinge (software render)](docs/img/treadmill/pole_closeup.png)

## What changed in v8.3

**Slalom poles instead of GS gates.** Each gate is now a single round turning pole, 1.8 m tall
(about a real slalom pole), red on the left and blue on the right, alternating, at the gate
offset from the centre. The GS panel is gone, and with it the v8.2 panel flutter. The next
pole has a **white cap** on its top 22 cm (it still pulses slightly). The hit is the same: the
pole flashes in its own colour, knocks back on its base hinge (30–70°, per gate) and springs
upright, with the clack on its side. Poles are drawn 7 cm thick (real ones are about 3 cm) so a
pole 40 m away is still about 2 px wide; "round" is three thin square prisms turned 30° apart.
The finish gate keeps its two white poles and yellow banner.

![Slalom poles in the app; the red pole was just hit (canvas renderer on the build machine)](docs/img/treadmill/v8_treadmill_gate_hit_knock.png)

## What changed in v8.2

The hit animation was tuned: each gate now has its own knock strength (30–70°, fixed per gate, so
the same set always looks the same; not measured); the flash is brighter and lasts 0.4 s while
staying red or blue; and the panel flutters (its middle bobs up and down a few centimetres a few
times, settled within a second) as the pole swings. The spring-back is unchanged.

![Six gates in a row, each 0.1 s after its hit (software render)](docs/img/treadmill/knock_per_gate.png)

## What changed in v8.1

Gates now react as they are hit: a flash in the gate's colour, the inside pole knocking back and
springing upright, and a pole clack on the gate's side (details under *How treadmill gates work*).
It is simulated for every gate; nothing is detected.

![Gate hit, from 0.15 s before to 0.5 s after (software render)](docs/img/treadmill/knock_filmstrip.png)

## What changed in v8.0

At your request, v8.0 **deletes the GPS tracking and everything that placed gates on a hill**,
and turns the app into a treadmill tool.

**Removed:** GPS run recording and the recording service, Live Run, Run History and replay, the
Buck Hill lidar terrain and OpenStreetMap trail map (2D and 3D), the Course Creator and gate
editor, real-gate survey and alignment, the camera course planner, the AR Preview of hill
courses, the Unity viewer, the virtual indoor-course designer, and the old steering simulator.
The location, camera, network and notification permissions are gone too.

**Kept:** the glasses tools (see-through test, transparency test, calibration, diagnostics) and
the training log with focus profiles.

**New:** the treadmill gates screen, now the home screen.

**Getting the old version back.** v7.0.0 is preserved, unchanged, in the branch
[`archive/v7-gps-hill`](../../tree/archive/v7-gps-hill) (commit `89c1556`). A `v7.0.0` tag could not
be pushed from the development environment (the git server refused it with HTTP 403), so it is a
branch. Installing v8.0 over v7 leaves the v7 run and course files on the device, unused.

## Treadmill gates

![Treadmill screen while running](docs/img/treadmill/v8_treadmill_running.png)
![Gate hit in the app (canvas renderer on the build machine)](docs/img/treadmill/v8_treadmill_gate_hit_knock.png)
![Count-in](docs/img/treadmill/v8_treadmill_countdown.png)
![Full screen for mirror mode](docs/img/treadmill/v8_treadmill_fullscreen.png)

*Robolectric renders at Beam Pro size (914 × 411 dp) using the plain-canvas renderer, because the
JVM cannot draw OpenGL. These show what the app draws, not what the glasses show.*

**How it works**
* Gates are **single slalom poles** (1.8 m, round, since v8.3; on a dark hinge, since v8.4) alternating **red on the left,
  blue on the right**, and come straight at a fixed viewpoint (eye height 1.5 m). The next pole
  has a white cap. The first gate is always at least 12 m away at "go".
* **Time between gates** (0.6–3.0 s, 0.1 s steps) is the main setting. The virtual gates are 7 m
  apart, so the rhythm sets how fast they approach (1.2 s ≈ 21 km/h). That is **not your belt
  speed**; the app does not know the belt speed.
* **Gate offset:** narrow (±0.8 m), medium (±1.3 m) or wide (±1.8 m) from the centre.
* **Rhythm:** steady, or varied (each gap randomly 80–120 % of the setting, the same sequence every
  time).
* **Gates in the set:** 5–200. **Count-in:** 3–15 s, with a beep each second (gate sounds on/off
  in Settings).
* The HUD shows the time, the rhythm, "Gate 3/30", the time to the next gate, the colour and side
  of the next gate ("BLUE · RIGHT"), and the banner *TREADMILL · NO TRACKING · GATES ARE NOT
  JUDGED*. The gate counter is a count of gates that went past, not a score.
* **Gate hit (v8.1, simulated):** every gate is "hit" on a line **5 m in front of you**, where
  you can still see it (a gate level with you would be beside you, outside the glasses' view).
  At that moment the gate counter goes up, the gate **flashes in its own colour** (brighter red
  or blue, full for 0.06 s then fading, 0.4 s in all), its **inside pole knocks back** on a hinge
  at its base (away from you and a little outward, 30–70° depending on the gate) and **springs
  upright** with a damped wobble that settles within about a second, and a **pole clack** plays, louder in the
  ear on the gate's side (red/left, blue/right). The app cannot see you, so this is the same
  animation for every gate, not a detected hit. "Haptic light" here means a light flash only:
  no vibration (the Air 2 has no vibration motor).
* The clack is generated in code (`core/.../ClackSound.kt`, sample in [docs/audio/gate_clack.wav](docs/audio/gate_clack.wav): a short click, two plastic
  resonances and a low knock, about 120 ms); there are no recorded sound files. The gate sounds
  switch in Settings turns the clack and the count-in beeps on or off together.
* A gate disappears 1.5 m before it reaches you (its knocked pole a little later), so it never
  fills the view.
* **Start / Pause / Stop** on the screen. Keys: Space, Enter, gamepad A or media play/pause start
  and pause; R, gamepad B or media stop end the set; ↑ / ↓ change the rhythm between sets.
  Settings are locked while a set runs.
* Leaving the screen pauses the set; it never runs in the background.

**On the glasses**
* If Android offers the glasses as a separate (presentation) display, the gates and HUD go there
  automatically and the phone stays the controller.
* Otherwise the glasses mirror the phone screen. Tap **Full screen (mirror mode)** so only the
  black view and its numbers reach the glasses; tap the view to get the controls back.
* The saved glasses calibration and the side-by-side 3D option apply to the treadmill view. The
  rendering method chosen in the transparency test (only after your Yes answers) is used too.

## Tracking: what the glasses can and cannot do

You asked about Beat Saber-style position tracking. With the XREAL Air 2 that is not possible:
* XREAL lists the Air/Air 2/Air 2 Pro as **3DoF** (head rotation only, no cameras) ([Compatibility](https://docs.xreal.com/XREALDevices/Compatibility), [XREAL Glasses](https://docs.xreal.com/XREALDevices/XREAL%20Glasses)).
* The **Air 2 Ultra** is listed as 6DoF (two grayscale cameras). XREAL's own pages disagree about
  the One series: 6DoF in the compatibility table, 3DoF elsewhere.
* XREAL's SDK is a **Unity** SDK ([Getting Started](https://docs.xreal.com/Getting%20Started%20with%20XREAL%20SDK)); no native Android API was documented. This
  Android app therefore uses **no tracking at all**: the gates are fixed to the display and turn
  with your head. You chose "no tracking for now"; tracking can be added later with 6DoF
  hardware. Whether the Beam Pro can host a 6DoF session was not stated in the pages read.

## OPEN BUG: background not transparent on the Air 2 (not fixed, not verified)

In v5.4.0 a user saw a black background, not the room, through a real Air 2. That has **not**
been verified as fixed on hardware. The renderer still clears to pure black, which XREAL documents
as see-through, but the display path in mirror mode or the Beam Pro's spatial view may add a
background. Use the see-through and transparency tests with the belt stopped. Details:
[docs/AR_HARDWARE.md](docs/AR_HARDWARE.md), [docs/SEE_THROUGH_TEST.md](docs/SEE_THROUGH_TEST.md).

## Other screens

* **Training log** (bottom bar): focus profiles, session prep, the session log, history and
  progress charts. It stores only what you type, and has its own Alpine Factory facility notes.
  See [docs/ALPINE_FACTORY.md](docs/ALPINE_FACTORY.md).
* **Glasses** (bottom bar): diagnostics, calibration, see-through and transparency tests.
* **Settings:** gate sounds, side-by-side 3D, eye height for the calibration pattern, glasses tools,
  limits.

## Install

`dist/SkiGateHud-v8.4.0-release.apk` (or `-debug`). The release APK is signed with the Android
debug key (prototype only; sign with your own key before sharing). Android 10 (API 29) or newer.

On the Beam Pro: *Settings → About → tap Build number 7× → Developer options → USB debugging*,
then:

```bash
adb install -r dist/SkiGateHud-v8.4.0-release.apk
```

Or copy the APK to the device and open it in the file manager (allow *Install unknown apps*).
The first launch of the treadmill screen shows the safety notice; the controls stay locked until
you tap **I understand**. On-device log: `adb logcat -s SkiGateHud`.

## Tested and untested

**Tested on the build machine (no phone, Beam Pro or glasses):**
* Core unit tests, 34: slalom poles (a single round 1.8 m rod per gate, thin, at the gate's
  offset, on a wider dark hinge that stays upright; white cap only on the next pole; no
  panels); gate hit (pole tips away and outward, pivoting at the top of the hinge, peaks at the gate's own 30–70° about 0.1 s after the hit,
  swings past upright once and settles within 1 s; knock strengths use the whole range and
  differ between neighbours; flash stays red or blue even at full brightness and is over in
  0.4 s; the hit and
  the gate count happen 5 m in front of the eye; the clack is 120 ms, decays, has no click at the
  end and is louder on the gate's side); gate layout and alternation; gates reaching the viewer exactly one interval
  apart after the lead-in; varied rhythm within ±20 % and repeatable; settings clamped; count-in,
  pause, resume, stop, finish; next side and time to the next gate; projection (first gate on
  screen and large enough for every offset and interval, viewer never moves, only a few gates
  drawn); calibration maths; see-through spec; training log.
* App Robolectric tests, 19: the safety notice locks the controls; three gates pass at 1.1 s and
  the HUD shows them, with one clack per gate on the right side; no clack when gate sounds are
  off; the hit captured from the app's own view; settings locked during a set, remembered and clamped; keys; leaving pauses;
  full screen; training log flows; calibration and side-by-side reach the treadmill frames;
  diagnostics report only what Android and the app report; transparency-test method switch.
* Lint: 0 errors. Debug and release APKs built and verified with `apksigner`.

**Not tested:**
* **Anything on a real phone, the Beam Pro or XREAL glasses.** No hardware was available. That
  includes the glasses presentation display, mirror mode on the glasses, frame rate, touch, keys
  from a real remote, the beep and the clack (how loud it is, whether the left/right pan comes
  through the glasses' speakers, any delay), and whether the background is see-through (open bug above).
* The JVM screenshots use the canvas renderer, not OpenGL.
* Use on a real treadmill.

## Repository layout

* `android/core`: plain Kotlin. Treadmill model (`Treadmill.kt`), gates (`Course.kt`), the 3D scene
  (`Scene.kt`), HUD text, calibration, see-through spec, transparency test, training log. Unit
  tests and a CPU preview renderer in `src/test`.
* `android/app`: the Android app. `TreadmillActivity` (home), `GateRenderer` (OpenGL ES 3),
  `GlassesPresentation`, glasses tools in `glasses/`, training log in `indoor/`.
* `docs/`: glasses hardware notes, see-through test, training log.
* `dist/`: APKs.

Build: `cd android && ./gradlew :core:test :app:testDebugUnitTest :app:lintDebug assembleDebug assembleRelease`.

## Sources

* [XREAL Compatibility](https://docs.xreal.com/XREALDevices/Compatibility)
* [Getting Started with XREAL SDK](https://docs.xreal.com/Getting%20Started%20with%20XREAL%20SDK)
* [XREAL Glasses](https://docs.xreal.com/XREALDevices/XREAL%20Glasses)
* [The Alpine Factory (Terms and Conditions in the footer)](https://thealpinefactory.com/)
