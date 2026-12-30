# See-through display test (XREAL Air 2 + Beam Pro)

Do this **first**, with the treadmill belt stopped: a black frame with one red and one blue
pole, checked on the real Air 2 and Beam Pro. If you cannot see the room clearly around the
poles, do not use the glasses on the belt.

> Stationary test. Stand or sit still, off the belt, somewhere safe.

**Status:**
* Built and checked in software (below).
* **Not yet run on an Air 2 / Beam Pro.** No XREAL hardware was available to the development
  environment, so the on-glasses results in §4 are yours to fill in.
* Until you've done that, nobody should claim this works on the glasses.

## 1. How the see-through works

The Air 2 is an **optical see-through** display. Each lens adds light from a micro-OLED panel on
top of the real world.
* A **black** pixel adds no light, so it shows the real world.
* There is no camera on the Air 2, and nothing needs to be "composited" with a video.
* The correct background is black with nothing behind the virtual objects.

| Claim | Source |
|---|---|
| Black = transparent | XREAL design guide: *"Whiter = occludes more … Black = Transparent"* |
| Air 2: rotation only (3DoF), no cameras | [XREAL Compatibility](https://docs.xreal.com/XREALDevices/Compatibility), [XREAL Glasses](https://docs.xreal.com/XREALDevices/XREAL%20Glasses) |

## 2. The two tests in the app

* **See-through test** (Treadmill screen, Settings or Glasses → *See-through test*): one red and
  one blue pole, Ø 27 mm × 1.80 m, 1 m apart, on pure black. The same image goes to both eyes,
  fixed to your view (no head tracking).
  * **Presentation display:** if Android gives the app the glasses as their own display, the
    poles go there. The Beam Pro shows *Closer / Farther / Which poles / Close* and the pixel
    self-check.
  * **Mirror mode:** otherwise the whole screen becomes the test frame. Tap: distance;
    long-press: which poles; Back: leave. The help line disappears after 5 s.
  * **Pixel self-check:** the frame is rendered to a bitmap and every pixel counted. *PASS* means
    every pixel that is not part of a pole is exactly (0,0,0). `SeeThroughTestScreenTest` does
    the same in CI.
  * Checked once on the Android emulator (2160 × 1080, mirror mode): the system bars hide and the
    device's own screenshot is 98.43 % pure black; all the non-black pixels are the two poles
    ([screenshot](img/see_through_native_emulator.png)). The emulator has no glasses, so this
    proves the output, not what the lenses show.
* **Transparency test** (Settings or Glasses → *Transparency test*): the same two poles with three
  rendering methods (OpenGL on black, a plain Android view on black, OpenGL with alpha 0). The
  treadmill view switches to another method only after you answered **Yes** to "room visible"
  and "both poles visible" for it. See [AR_HARDWARE.md](AR_HARDWARE.md).

## 3. Then check the treadmill view itself (belt still stopped)

Open the treadmill screen, put on the glasses and press **Start**. In mirror mode, use
**Full screen** first so only the black view and its numbers reach the glasses (the grey control
panel would glow). Check that:
* the room stays clearly visible around the gates and the numbers;
* both red and blue gates are visible;
* nothing covers the middle of your view for long (the nearest gate is removed 1.5 m before it
  reaches you).

Then answer the checklist on the Glasses page (it stores your answers as *reported by you*).

## 4. Checklist on the Air 2 + Beam Pro (fill in)

| # | Check | How | Result |
|---|---|---|---|
| 1 | Completely transparent background | Look at a lit room. No dark rectangle, grey haze, frame edge or glow anywhere in view. Switch to *none (blank frame)*: the glasses should look like plain tinted lenses | ☐ |
| 2 | Red pole visible | Round-looking tube, no box around it | ☐ |
| 3 | Blue pole visible | Same, 1 m to the right | ☐ |
| 4 | Real world visible around the poles | Room detail visible right up to the pole edges and between them | ☐ |
| 5 | Both eyes | Close the left eye, then the right: each eye sees both poles (flat, same image to both eyes, is expected) | ☐ |
| 6 | On the actual Air 2 and Beam Pro | Write the device names and the *Glasses* line from the self-check | ☐ |
| 7 | No opaque background or video | Pixel check PASS; hide the text and confirm nothing but the two poles is visible | ☐ |
| 8 | Treadmill view | §3 above, belt stopped | ☐ |

## 5. Tracking: what is and is not possible

* **Air 2: rotation only (3DoF)**, and this Android app does not read even that: there is no
  public Android API for the Air 2's motion sensor that this project found. The XREAL SDK is a
  Unity package.
* So in this app the gates are **fixed to the display**: they turn with your head, they do not
  stay on a spot in the room, and the app cannot tell where you are on the belt or whether you
  went round a gate. Nothing is judged.
* **Position tracking** (needed for "Beat Saber"-style hit detection) needs 6DoF glasses. XREAL
  lists the Air 2 Ultra as 6DoF. XREAL's pages disagree about the One series (6DoF in the
  compatibility table, 3DoF elsewhere), so check before buying. Whether the Beam Pro can host a
  6DoF session was not stated in the pages read.
* The Unity see-through scene that earlier versions documented was removed in v8.0 with the
  rest of the Unity project; it is still in the branch `archive/v7-gps-hill`.
