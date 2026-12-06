# XREAL Virtual Ski Gate HUD — v1.1 (interactive prototype)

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
| Status | **Built here. APKs in `dist/`.** 33 JVM tests pass, lint has 0 errors, verified running on an Android emulator | C# **compile-checked here** against Unity reference assemblies; core tests pass. **You build the APK on Windows.** |
| Head tracking | None: the course is fixed in the view | 3DoF via XREAL (`XRInputSubsystem` "XREAL Head Tracking"), course recentred to where you face |
| Glasses output | Uses Android's **Presentation API** when the glasses appear as a secondary display; otherwise renders on the device screen (see §2.4) | Stereo rendering through the XREAL display subsystem |
| Controls | Touch steering, on-screen buttons, keyboard, gamepad, BT remote | Beam Pro virtual-controller gestures and keyboard (no steering yet: follows the racing line) |

---

## 2. A — Native Android app (ready to install)

### 2.1 Install

APKs are in `dist/`:

* `SkiGateHud-v1.1.0-debug.apk`: debuggable build
* `SkiGateHud-v1.1.0-release.apk`: optimised build, **signed with the Android debug key**
  (prototype only; sign with your own key before sharing)

On the Beam Pro: *Settings → About → tap Build number 7× → Developer options → USB debugging*.
Then from the Windows PC (Android SDK Platform-Tools installed):

```bash
adb install -r dist\SkiGateHud-v1.1.0-release.apk
```

You can also copy the APK to the Beam Pro and open it in the file manager (allow *Install unknown apps*).

### 2.2 Use (indoors, stationary)

1. Launch **Ski Gate HUD**. Read the safety notice and confirm **"I understand: stationary use"**.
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
| `android` Gradle build: debug + release APK | ✅ builds (AGP 8.13.2, Kotlin 2.1.21, compileSdk 35, minSdk 29) |
| Android Lint | ✅ 0 errors (benign warnings: targetSdk 34 on purpose, fixed landscape) |
| Core unit tests (course, run state machine, speed ramp, pause, finish, formatting, steering) | ✅ 20/20 |
| Projection tests (next gate on-screen and ≥ 8% of frame height, camera follows line) + preview renders | ✅ 3/3 |
| Core steering tests (clear/miss judging, smooth carving, piste edge, steering ignored while paused, a manually steered run clears ≥ 22/24, auto-steer clears all) | ✅ included above |
| Robolectric smoke tests on the real activity and layouts (safety lock, start/pause/reset, speed, course switch, keyboard, touch steering, keyboard steering, auto-pause on background) | ✅ 8/8, plus layout screenshot |
| **Real APK on an Android 11 emulator** (x86_64, 2160×1080, SwiftShader GLES 3) | ✅ launches, safety lock works, live GL render; checked through the state log: START, touch steering (`steer=1.00`, skier carved to the piste edge and missed the gates), PAUSE (time held at 17.0 s while speed eased to 0), RESUME (continued from 14.1 s), RESET (keyboard `R`), course switch to ADVANCED (24 gates, 45 km/h), SPEED −/+ (target 45 → 40), AUTO STEER (24/24 cleared, twice), finish |
| Unity core EditMode tests, run with NUnit under .NET 8 at C# 9 | ✅ 8/8 (incl. touchpad tap/swipe recogniser) |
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

## 6. Known limitations (V1)

* Simulation only. No GPS, no sensors, no real gates or terrain, by design (§ Safety).
* Native app: no head tracking. The view is fixed to the screen or glasses.
* Unity project: steering, clear/miss judging and auto-steer are only in the native app so far.
  The Unity version still follows the racing line (gate proportions were updated to match).
* The course is generated from a fixed seed, so the same layout repeats for each level.
* Release APK is signed with the debug key.

## 7. Repository layout

```
android/                 Native app (Gradle): core/ (pure Kotlin) + app/ (Android)
dist/                    Prebuilt APKs (debug + release)
docs/images/             Previews and screenshots
unity/XrealSkiGates/     Unity project (Assets/SkiGates/{Core,Runtime,Editor,Tests}, Packages/manifest.json)
unity/XREAL-SDK/         Put com.xreal.xr.tar.gz here (not committed)
unity/ci/                .NET projects: run Unity core tests and compile-check C# without Unity
```
