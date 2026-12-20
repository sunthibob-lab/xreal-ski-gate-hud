# Alpine Factory Training mode (v6.3)

A training log, focus profiles and a virtual-course visualiser for indoor sessions on the
revolving ski slopes at **The Alpine Factory** (Arden Hills, Minnesota). Open it from Home:
**ALPINE FACTORY TRAINING**.

> **The facility prohibits electronic devices while skiing.** The facility's Terms and Conditions
> (footer of [thealpinefactory.com](https://thealpinefactory.com/), read 20 Dec 2026) say: *"The use of cellular phones,
> headphones or other electronic devices is prohibited while skiing or snowboarding on the
> slopes."* This mode is built only for **before or after** a session, in an area where staff
> allow devices. Nothing in it is meant to be used on the slope. Every screen shows this rule.

## What it does

| Area | What you get | Where the data comes from |
|---|---|---|
| Dashboard | Six actions, the planned session, recent sessions, totals, facility notes, equipment status | Your entries |
| Training focus | 7 profiles: Beginner fundamentals, Parallel turns, Short-radius turns, Long-radius turns, Carving practice, Slalom technique, General ski conditioning. Each has a description, objectives you can edit, a suggested session outline and dated instructor-feedback notes | Suggestions written for the app; **not coaching instructions**. Your instructor decides what is practised |
| Start a training log (prep) | Focus, virtual course, personal goals, notes, equipment and arrival checklist, instructor discussion. Saved as the planned session | Your entries |
| Log a session (after) | Date, focus, course, duration, repetitions, how it felt (1–5), what went well, what to improve, instructor feedback, notes, goal ratings | Your entries. Every number is optional, labelled *"Entered by you · not measured by the app"* |
| Previous sessions / Review / Progress | Session cards; goals met, feedback and "needs improvement" notes, goals to carry forward; charts of minutes, repetitions, rating and sessions per week | Only what you entered. Blank values are left out and counted ("1 session left blank, not shown") and are never filled in |
| Prepare a training course | Virtual course: gate count, spacing, course width, made-up slope pitch, gate width, red or blue first; 3D preview (orbit/pinch, 3 view presets); save, rename, delete; before/after review of plans and sessions that used it; editing gates in the existing 3D gate editor; AR preview | A **visualisation**. Labelled *"Visualisation · not the facility setup"* |
| AR / glasses | The existing AR Preview shows a virtual course on its made-up slope, and glasses calibration is available | Both sit behind a confirmation: off the slope and platforms, standing still, where staff allow devices. The AR preview also hides the gates when GPS shows movement, as before |

### What it does not do

- It **measures nothing** on the indoor slope: no speed, edge angle, turn radius, pitch, distance,
  or any other value. No sensor or GPS data is recorded in this mode.
- It does **not** claim that a virtual course can be set up on the real slope. Real revolving
  slopes are much shorter than most layouts you can draw. Staff decide the setup, speed and pitch.
- It does **not** connect to, read from, control or change any facility equipment (see below).
- It shows **no live overlay while skiing**.

### Equipment integration: none

I searched for a public data interface for the facility's slopes or for revolving-slope
manufacturers (speed, pitch or other telemetry). **None was found.** Coverage of these
machines describes speed and pitch that operators set, and a stop that the instructor controls.
None of it mentions a documented interface for third-party apps.

The app therefore has **no integration** (`AlpineFactory.INTEGRATION = NONE`). An integration
would be considered only if **all** of these are true: the facility permits it, the
manufacturer supports it, the interface is publicly documented, and the facility explicitly
authorises access. "Not found" does not prove that no interface exists.

## How it reuses existing parts

- **3D**: `GeoSceneBuilder` + `CanvasSceneView` (software renderer) draw the virtual course. Its
  ground is a plane: `IndoorCourse.ground` = `HillModel.slope`.
- **Gate editor**: `CourseSetupActivity` has an indoor mode (`EXTRA_INDOOR_FILE`). It loads no
  terrain, shows no GPS pin, saves to the indoor folder and never selects the course for Live Run.
- **AR Preview**: `ArPreviewActivity` has `EXTRA_INDOOR_COURSE`. It uses the made-up slope, offers no
  GPS viewpoint and is labelled "VIRTUAL INDOOR (not the facility setup)".
- **Charts**: `ProgressChartView` from Run History.
- **Storage**: virtual courses are GPX files tagged
  `hill = "Indoor visualization (virtual, not a facility setup)"`, stored in
  `files/indoor_courses`, separate from hill courses. The log is `files/indoor/training_log.json`.
  A damaged log file is renamed aside, never silently discarded.

## Facility facts used, with sources

Read on the facility's own site on 20 Dec 2026: [home page and Terms and Conditions](https://thealpinefactory.com/)
and [About Us](https://thealpinefactory.com/about). `/terms` and `/faq` do not exist (404); the
Terms are in the page footer.

| Fact | Source |
|---|---|
| "The use of cellular phones, headphones or other electronic devices is prohibited while skiing or snowboarding on the slopes." | Terms and Conditions |
| Signed release on file; photo ID for 18+; a parent or guardian signs under 18; everyone checks in at the front counter | Terms and Conditions |
| Lessons by appointment only; drop-ins not permitted (About) / walk-ins subject to availability (Terms) | About Us, Terms |
| Participants enter the slope area only when the lesson begins and the instructor directs them; spectators stay in the viewing area | Terms |
| Two revolving slopes, up to 3 people each; speed and pitch adjustable; mirror at the bottom; an instructor supervises and can adjust and stop the slopes | About Us |
| Leave skis, poles and boards at home (the facility's are tuned for the slopes); own boots allowed; helmets required (loaners available); athletic clothing, long sleeves, long pants, long socks; bring water | About Us, Terms |
| Certified (PSIA-AASI member school) instructors; race training among special programmes | About Us |
| Revolving slopes in general: operator-set speed and pitch, stop control | [OnTheSnow](https://www.onthesnow.co.uk/news/indoor-skiing-on-revolving-ski-slopes/), [Colorado Sun](https://coloradosun.com/2024/03/15/indoor-skiing-snobahn-thornton/), [Gazette](https://gazette.com/2024/02/16/how-one-colorado-company-is-revolutionizing-ski-and-snowboard-training-and-making-it-more-accessible/) |
| Background coverage | [Star Tribune](https://www.startribune.com/minnesota-skiers-defy-summer-heat-on-giant-indoor-treadmill-complete-with-fake-snow/436524843), [KARE 11](https://www.kare11.com/article/news/local/kare11-saturday/the-alpine-factory-takes-skiing-indoors/89-456248618), [Digital Trends](https://www.digitaltrends.com/outdoors/alpine-factory-indoor-ski/), [Press Publications](https://www.presspubs.com/shoreview/news/new-facility-brings-alpine-skiing-indoors/article_fb259520-ed76-11e6-82b3-ffd3bd97f858.html) |

### Where sources disagree

- **Arrival time:** About Us says *"Arrive about 10 minutes prior"*. The Terms *"strongly
  recommend"* arriving *"at least 15 minutes prior"*. The checklist shows both.
- **Walk-ins:** About Us says *"DROP-INS ARE NOT PERMITTED"*. The Terms say walk-in requests are
  *"subject to availability"*. The checklist says to book.
- The site lists no gloves requirement, so the checklist no longer includes gloves.

### Notes

- The site says nothing about any data interface, app or telemetry for the slopes.
- The arrival checklist is an editable reminder built from the pages above. It is **not** the
  facility's policy, and the rules can change. Check them when you book.

## Tested vs untested

**Tested (JVM / Robolectric, no device):**
- `IndoorTrainingTest` (core, 8 tests): profiles, edited objectives, JSON round trip, the planned
  session closing when it is logged, progress counting only entered values, virtual course spec
  and GPX round trip, limits and slope, no integration.
- `AlpineFactoryTest` (app, 9 tests):
  - Home entry; the dashboard rule text and all six actions;
  - edits to profile goals and feedback;
  - prep that saves the plan, with AR blocked until the stationary confirmation;
  - the session log storing blanks as blanks, rejecting invalid numbers and closing the plan;
  - history charts using only entered values;
  - the course designer saving apart from hill courses, with red and blue gates drawn in its 3D view;
  - the gate editor's indoor mode (no terrain, no Live Run selection);
  - AR Preview's indoor mode.
- Screenshots: `android/app/build/screenshots/af_*.png` (example entries made by the test).

**Untested:**
- Everything on a real phone, the Beam Pro and the XREAL glasses. That covers the touch
  gestures, the keyboard layout, the AR preview of virtual courses and calibration.
- Robolectric software rendering says nothing about how the glasses display it.
- The facility rules have not been confirmed with the facility itself.

## Screenshots (Robolectric software rendering, example entries)

![Dashboard](img/alpine_factory/af_dashboard_full.png)
![Virtual course designer](img/alpine_factory/af_course_designer.png)
![Progress](img/alpine_factory/af_history_progress_full.png)
![Session prep](img/alpine_factory/af_prep_full.png)
![Session log](img/alpine_factory/af_log_full.png)

These views come from a JVM test. They show the layout only, not how the screens look on the device or the glasses.
