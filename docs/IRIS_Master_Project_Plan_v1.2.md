# IRIS: Master Project Plan

> **Source-of-truth notice (v1.2):** Engineering revisions R1--R11 and the v1.2 amendments below supersede conflicting earlier text, including original Sections 15 (phase order) and 18 (module layout). Use the revised two-module architecture and revised phase order. This is a design specification, not a tested implementation. **Version:** 1.2 \| **Status:** Proposed \| **Platform:** Android

## 1. Mission

Build an open-source, offline-first Android accessibility utility enabling hands-free phone interaction through front-camera eye tracking, optional head tracking, facial gestures and configurable dwell selection. No root, external hardware, mandatory cloud account or PC dependency.

## 2. Scope and non-goals

-   System-wide cursor, tapping, scrolling, navigation and reading profiles.
-   On-device processing; no camera recording or upload by default.
-   Not a medical device; no safety-critical use or guaranteed accessibility replacement.
-   Not a hidden surveillance application.
-   Initial scope: one active display, front camera, portrait-first; expand after validation.
-   Phone must be positioned safely; no operation while driving or in hazardous situations.

## 3. Core user experience

User installs APK, grants camera permission and explicitly enables accessibility service, positions phone, selects profile, completes calibration, validates gaze accuracy and starts tracking. A visible notification and cursor indicate active operation. User pauses or stops at any time. Tracking stops on screen lock, explicit stop, camera loss, unreliable confidence or applicable system restrictions. Recalibration is available after significant movement.

## 4. Interaction modes

  ---------------------------------------------------------------------------------------------------------
  Mode                         Behavior
  ---------------------------- ----------------------------------------------------------------------------
  Pure gaze                    Eye direction estimates cursor position; dwell confirms

  Hybrid (default prototype)   Eye features plus optional head pose; dwell or deliberate gesture confirms

  Directional                  Gaze zones trigger scrolling or discrete actions

  Head-assisted fallback       Head pose drives cursor when eye precision is insufficient
  ---------------------------------------------------------------------------------------------------------

Actions: cursor move, dwell tap, optional long press, edge scroll, directional swipe, Back, Home, pause/resume and emergency stop. No single blink click by default. Gesture thresholds require deliberate activation and debouncing. Natural glances must not immediately activate controls.

## 5. Profiles

  Profile     Behavior
  ----------- ----------------------------------------------
  Reading     Controlled vertical scrolling
  Manga       Discrete page swipes, configurable direction
  Social      Next/previous content where compatible
  Browsing    Cursor and dwell selection
  Media       Large-target controls
  Precision   Slower, stable cursor

Settings per profile: cursor speed, smoothing, dwell duration, activation zone, scroll speed, gesture mapping, confidence threshold and pause action. Default dwell 700--1000 ms; edge activation 500--800 ms, both experimental and adjustable.

## 6. Architecture

    CameraX ImageAnalysis
        ↓ latest frame / backpressure
    MediaPipe Face Landmarker
        ↓ landmarks, blendshapes, pose
    Feature extraction
        ↓ eye geometry + optional head pose
    Calibration and gaze regression
        ↓ normalized screen coordinates + confidence
    Temporal filtering and intent detection
        ↓ cursor / tap / swipe / global action
    AccessibilityService + accessibility overlay
        ↓ Android interaction

Separate modules for camera, vision, gaze, calibration, interaction, settings, diagnostics and Android services. Keep gesture execution behind an interface; prototype initially uses a safe in-app target screen. Use dependency injection where beneficial, not by default if it increases complexity.

## 7. Technology stack

-   Kotlin, Jetpack Compose, Material 3 / dynamic color.
-   CameraX ImageAnalysis, keep only latest frame.
-   MediaPipe Tasks Vision Face Landmarker (pinned compatible model and runtime).
-   Kotlin regression initially; evaluate ONNX Runtime or LiteRT only if justified.
-   DataStore for settings; Room only if structured profiles/history require it.
-   Android AccessibilityService with declared gesture capability.
-   TYPE_ACCESSIBILITY_OVERLAY for accessibility cursor when supported.
-   Foreground service for explicitly initiated tracking where permitted.
-   Gradle Kotlin DSL, version catalog, GitHub Actions.
-   JUnit, Android instrumentation tests, Compose UI tests, Macrobenchmark where useful.
-   Release APK signed with persistent release key; debug builds separately signed.

## 8. Android platform constraints

-   Verify camera foreground-service requirements, background-start restrictions and while-in-use camera permission behavior for each supported API level.
-   Accessibility service is enabled by user in system settings, not programmatically.
-   Declare canPerformGestures and use dispatchGesture for compatible touch interactions; global navigation via accessibility actions.
-   Some secure/system surfaces, OEM restrictions, lock screens and protected content may not accept gestures or overlays.
-   Test Android 15/16 and at least one lower supported API before defining minSdk. Suggested initial minSdk 26, subject to dependency and device testing.
-   Declare foreground service types and permissions as required by target SDK.
-   Camera cannot be silently started from background; start from visible UI.
-   System camera indicator remains visible.
-   Screen lock, permission revocation, service disconnect and process death require safe shutdown.
-   Handle display rotation, multi-window and overlay bounds explicitly.
-   Accessibility service and foreground camera service are separate lifecycle components; verify ownership and cleanup.
-   Google Play accessibility policy and disclosure requirements require separate compliance review before store publication.
-   Keep a visible in-app start/stop control and notification action. Avoid depending exclusively on a gaze gesture to stop.

## 9. Vision pipeline

1.  Acquire front camera frames through CameraX.
2.  Normalize rotation and mirror preview consistently.
3.  Run Face Landmarker in live stream mode; avoid queue buildup.
4.  Extract iris/eye corner positions, eye openness, face orientation and optional blendshapes.
5.  Normalize eye coordinates relative to eye geometry.
6.  Reject missing/low-quality landmarks, closed eyes and extreme head poses.
7.  Build feature vector with optional head pose.
8.  Map features to screen coordinates via calibration model.
9.  Apply adaptive smoothing and confidence estimation.
10. Detect fixation/dwell with movement tolerance.
11. Dispatch only after confidence and intent thresholds pass.

Use monotonic timestamps. Measure camera acquisition, inference and dispatch separately. Close ImageProxy reliably. Never retain camera frames by default.

## 10. Calibration and gaze mapping

### Quick calibration

Nine targets in 3×3 layout, multiple valid samples per target, stable head and phone position. Include center and edges. Hold each target long enough to capture stable samples.

### Precision calibration

25 targets in 5×5 layout. Longer setup but potentially better coverage. Allow user to repeat failed points.

### Model

-   Start with regularized linear or polynomial regression mapping features to normalized X/Y.
-   Fit on calibration samples; reserve validation targets or use appropriate cross-validation.
-   Compare pure-eye vs hybrid features using same protocol.
-   Report median and 90th-percentile error in pixels and approximate dp.
-   Use screen-specific profile metadata: dimensions, orientation and calibration date.
-   Do not claim sub-pixel or medical-grade accuracy.
-   Recalibrate on demand; suggest after substantial pose/device changes.
-   Adaptive recalibration is research-only until safe, measurable and opt-in.
-   Avoid storing raw images or personally identifying facial data.

### Filtering

-   Evaluate One Euro filter or EMA.
-   Separate cursor smoothing from fixation detection.
-   Add hysteresis around scroll zones.
-   Suspend rather than extrapolate indefinitely during face loss.
-   Limit cursor speed and prevent stale gesture dispatch.
-   Confirm gestures only once per dwell and require exit before reactivation.

## 11. Accessibility control layer

-   Cursor overlay with configurable size, opacity and color.
-   Dwell progress ring and optional haptic feedback.
-   Gesture dispatcher for taps and swipes.
-   Global Back/Home actions.
-   Optional accessibility-node snapping for larger targets, with no unnecessary content extraction.
-   Coordinate mapping through current display metrics and window insets.
-   Pause while sensitive/system surfaces are active where detectable.
-   Explicit stop notification, in-app stop and physical/system fallback.
-   Optional quick settings tile for pause/start only where lifecycle restrictions permit.
-   No persistent overlay without user-initiated tracking.

## 12. UX and visual design

Material You, dark/light theme, dynamic color and readable contrast. Screens: - Onboarding: capability and limitation explanation. - Permissions: camera and accessibility with clear purpose. - Dashboard: start/stop, status, profile, calibration status. - Calibration: target animation, progress, retry and validation. - Profiles: interaction mode and per-profile controls. - Diagnostics: FPS, latency, tracking confidence, accuracy, thermal/battery indicators. - Privacy: local data, delete calibration, no cloud statement. - About: license, dependencies and acknowledgments.

Avoid tiny controls and hidden settings. Keep core tracking usable with large targets and clear feedback. Support TalkBack where feasible and avoid interfering with other accessibility tools.

## 13. Privacy, security and safety

-   No INTERNET permission in core build unless a documented requirement appears.
-   Bundle model or obtain it through a verified build process; never silently download at runtime in offline build.
-   No analytics, trackers or ads by default.
-   No frame recording, screenshots or uploads by default.
-   Store only calibration coefficients/settings locally.
-   Delete all profiles and local data from settings.
-   No accessibility text capture or event logging unless explicitly necessary and documented.
-   Minimal permissions; no unnecessary package visibility.
-   Verify model checksum and license before bundling.
-   Keep camera and accessibility lifecycle visible and user-controlled.
-   Pause on loss of tracking confidence, camera interruption or display change.
-   Never dispatch gestures from stale coordinates.
-   Document limitations and avoid claims of clinical suitability.
-   Test with diverse volunteers only with informed consent; no biometric dataset collection in core product.
-   Provide a manual emergency stop and clear exit instructions.
-   Review open-source licenses and third-party model redistribution terms.

## 14. Performance targets (hypotheses)

  Metric                   Target
  ------------------------ ---------------------------------------------------------
  Camera analysis          15--30 FPS
  Camera resolution        480p--720p initially
  Cursor updates           30--60 Hz where feasible
  End-to-end latency       \<150 ms
  RAM overhead             \<250 MB aspirational
  Dwell                    Adjustable, starting 700--1000 ms
  Edge scroll activation   Adjustable, starting 500--800 ms
  Accuracy                 Practical touch target acquisition, measured per device

These are targets, not guarantees. Benchmark on real hardware, including low/mid-range devices and modern Android. Record median and p95 latency, FPS, thermal behavior and battery drain per hour. Adapt inference rate and resolution to thermal conditions; never compromise safe stopping behavior.

## 15. Development roadmap

### Phase 0: Feasibility and repository foundation

-   Initialize repository, Gradle, Compose, lint and tests.
-   Pin dependencies, model version and checksum.
-   Verify foreground camera lifecycle and accessibility gesture support.
-   Test overlay, rotation, screen lock and permission revocation.
-   Document API/device matrix and distribution constraints. Exit: reproducible debug build and lifecycle spike.

### Phase 1: IRIS Lab

-   CameraX preview and analysis.
-   MediaPipe face/eye landmark visualization.
-   Feature extraction, head pose, FPS/latency diagnostics.
-   Safe in-app cursor and test targets. Exit: stable landmark tracking and measurable latency; no system gesture injection.

### Phase 2: Calibration and in-app gaze cursor

-   9-point calibration and optional 25-point.
-   Regression, validation, smoothing, confidence.
-   Target selection benchmark and profile persistence.
-   Compare eye-only and hybrid. Exit: quantified target accuracy and repeatability; publish limitations.

### Phase 3: System-wide accessibility cursor

-   Accessibility service and overlay.
-   Explicit camera start/stop and foreground notification.
-   Dwell click, Back/Home, safe pause.
-   Screen lock and interruption handling. Exit: reliable cross-app interaction on tested devices, with documented exclusions.

### Phase 4: Scrolling and profiles

-   Edge zones, discrete swipes, manga/reading profiles.
-   Per-profile settings and gesture remapping.
-   Compatibility matrix and false activation testing. Exit: comfortable sustained reading and browsing sessions.

### Phase 5: Precision and robustness

-   Head compensation, drift detection and adaptive smoothing.
-   Optional ML estimator if benchmarked improvement justifies it.
-   Thermal adaptation and battery-saving mode. Exit: measurable improvement over baseline without unsafe regressions.

### Phase 6: Release and documentation

-   Material You polish, onboarding and privacy screens.
-   Automated tests, reproducible CI, release signing and APK publication.
-   README, troubleshooting, accessibility disclosures and known limitations. Exit: installable versioned release, verified signatures, test report and release notes.

## 16. Quality gates and test matrix

-   Unit: coordinate normalization, mirroring, regression, filtering, dwell state machine, confidence and gesture debounce.
-   Instrumentation: camera lifecycle, accessibility service connection, notification stop, rotation, lock, process restart and permission revocation.
-   UI: onboarding, calibration retry, profile settings, start/stop.
-   Manual: bright/dim lighting, glasses, varied distance and head pose, portrait/landscape, stationary/slightly moving device, different OEMs.
-   Benchmark: acquisition time, target error, false clicks, missed actions, latency, FPS, battery drain and thermal throttling.
-   Safety: no gesture after stop, screen lock, face loss, camera failure or low confidence; emergency stop always documented.
-   Compatibility: Android versions and device model table; system apps and protected surfaces explicitly marked.
-   Pilot test with consenting volunteers before broad accessibility claims.
-   Release gates: no critical lifecycle/privacy issues, reproducible build, documented device matrix, passing automated tests and manual stop/lock tests.
-   Define quantitative pass thresholds after baseline measurements rather than inventing guaranteed accuracy.

## 17. CI/CD and distribution

-   PR workflow: Gradle build, unit tests, lint, dependency verification.
-   Main workflow: debug APK and test reports.
-   Tagged release: signed release APK, checksum, release notes and test summary.
-   Persistent keystore stored securely in GitHub Secrets; never regenerate release key per build.
-   Separate debug and release application IDs if needed.
-   Verify signature continuity and installation upgrade path.
-   Publish GitHub Releases first; assess F-Droid/IzzyOnDroid eligibility and model binary licensing separately.
-   Google Play publication is optional and blocked on policy review.
-   Document reproducible local build and model acquisition/bundling.

## 18. Repository layout

    IRIS/
      app/
      core/
        camera/
        vision/
        gaze/
        calibration/
        interaction/
        common/
      feature/
        dashboard/
        calibration/
        settings/
        profiles/
        diagnostics/
      service/
        accessibility/
        tracking/
        overlay/
      benchmark/
      docs/
      .github/workflows/

Module boundaries may be simplified for initial prototype to avoid premature complexity.

## 19. Risks and mitigations

  ----------------------------------------------------------------------------------------------
  Risk                             Mitigation
  -------------------------------- -------------------------------------------------------------
  Poor gaze accuracy               Calibrate, compare hybrid/head fallback, validate on device

  Lighting and glasses             Confidence gating and diverse tests

  Phone movement/drift             Recalibration, pose detection, pause

  Accidental clicks                Dwell, debounce, explicit confirmation and pause

  Camera background restrictions   Visible activity start, compliant foreground service

  OEM restrictions                 Device matrix and documented limitations

  Battery/heat                     Adaptive frame rate, thermal monitoring

  Model size/license               Pin, verify and review redistribution terms

  Accessibility policy             Minimal access, disclosure and compliance review

  Release key loss                 Secure backup and documented signing procedure

  Accessibility conflict           Test alongside TalkBack and provide alternative profiles

  Privacy perception               No cloud, minimal permissions and transparent status
  ----------------------------------------------------------------------------------------------

## 20. Initial backlog

1.  Create repository and architecture decision records.
2.  Pin Android Gradle plugin, Kotlin, Compose, CameraX and MediaPipe versions.
3.  Verify model packaging and licenses.
4.  Build camera preview and lifecycle.
5.  Implement face landmarks and diagnostic overlay.
6.  Extract normalized gaze features.
7.  Build in-app target test screen.
8.  Implement calibration collection and regression.
9.  Add filtering and confidence.
10. Compare pure eye and hybrid accuracy.
11. Implement accessibility gesture proof of concept.
12. Implement safe overlay and foreground tracking lifecycle.
13. Add dwell and scroll profiles.
14. Add CI, tests, release signing and documentation.

## 21. Acceptance criteria

-   Prototype runs on tested Android hardware without cloud dependency.
-   User can calibrate, validate and operate an in-app gaze cursor.
-   System controller only acts while explicitly active and confident.
-   Stop, lock, camera failure and face loss suspend actions safely.
-   User can scroll and navigate compatible apps hands-free.
-   Calibration and settings remain local and removable.
-   Release APK has persistent signing identity, reproducible build instructions and documented limitations.
-   Performance and accuracy claims are backed by recorded measurements.

## 22. Future extensions (not MVP)

-   Gaze keyboard with large-key layout.
-   Accessibility-node snapping and target magnification.
-   Optional switch or Bluetooth confirmation input.
-   Per-app profile switching with minimal accessibility event usage.
-   Landscape and foldable display calibration.
-   Optional local neural estimator and device-specific optimization.
-   Multilingual onboarding and accessibility documentation.
-   Community compatibility reports without collecting sensitive telemetry.

## 23. Decision record and open questions

-   Hybrid eye/head prototype chosen as default engineering hypothesis; pure eye remains comparison baseline.
-   Kotlin regression before neural model.
-   Portrait-first, one display initially.
-   Suggested minSdk 26, not finalized until dependency validation.
-   GitHub/FOSS distribution first; Play review later.
-   License selection and quantitative accuracy thresholds remain open pending dependency and baseline review.
-   No implementation or performance validation is claimed by this document.

------------------------------------------------------------------------

# IRIS v1.1 Engineering Revision

Status: frozen Phase 0 specification; design hypotheses; Android-version-specific behavior, camera preemption, overlay flags, and distribution eligibility require verification on real devices and against current platform documentation.

## R1. Dual-track Phase 2

Track A: precision gaze cursor, target acquisition and X/Y regression. Track B: directional zones, reading and manga navigation, discrete swipes. Both share CameraX, MediaPipe landmarks, feature extraction, calibration and confidence. Neither uses AccessibilityService in the initial sandbox. Promote the most reliable mode, not necessarily the most precise one.

## R2. Vertical gaze and feature model

Compare A eye-only, B full eye/head hybrid, C axis-specific hybrid (eye-dominant X, head-pitch-assisted Y). Treat C as a hypothesis, not a default. Include normalized iris coordinates, eye openness/geometry, head yaw/pitch/roll, inter-ocular distance proxy, face center, temporal stability and landmark quality. Measure horizontal MAE, vertical MAE, median and P90 radial error, regional heatmaps, acquisition time and post-movement drift. IOD is a relative scale proxy, not calibrated depth.

## R3. Calibration envelope

Record baseline head pose, relative inter-ocular distance, face center and acceptable variability. Stable: normal; mild deviation: reduce confidence; significant deviation: freeze and show re-center cue; persistent deviation: recalibrate. Face loss: suspend. Resume only after stable tracking and appropriate user confirmation. Thresholds are empirical. Compare fixed-mounted and handheld conditions separately.

## R4. Camera/foreground service state machine

States: STOPPED, STARTING, TRACKING, PAUSED_CONFIDENCE, PAUSED_CAMERA_UNAVAILABLE, PAUSED_LOCKED, RESUME_REQUIRED, STOPPING. Visible activity starts camera session after explicit action. Camera preemption, lock, permission loss, process death and OEM background restrictions invalidate session and pending gestures. Close camera, release frames, hide or neutralize cursor and retain notification only where permitted. Do not assume camera session can be reacquired from background. If permitted session is still alive, validate before resuming; otherwise require foreground activity and explicit resume. Quick Settings tile is an entry point, not proof of background restart permission. Test Android 14--16 and multiple OEMs; actual platform behavior may vary.

## R5. Overlay and gesture coordinate system

Use display-space coordinates as canonical representation. Explicitly map normalized model output through current display bounds, rotation, cutouts and insets. Overlay drawing and dispatchGesture coordinates are separate transformations with tests. Candidate flags FLAG_NOT_TOUCHABLE \| FLAG_NOT_FOCUSABLE \| FLAG_LAYOUT_IN_SCREEN \| FLAG_LAYOUT_NO_LIMITS are subject to API/OEM validation, not guaranteed fixes. Test status/navigation bars, gesture navigation, display cutouts, IME, portrait/landscape, density, and multi-window. Never rely on raw overlay bounds as dispatch coordinates. Serialize gestures with one in-flight operation, completion/cancellation callbacks, bounded queue or latest-intent replacement, expiry timestamps, priority for stop/pause and invalidation on state change. Never dispatch stale actions or overlap swipes/dwell taps.

## R6. Simplified modules

Start with :app (Android UI, camera, services, integration) and :core-gaze (pure Kotlin/JVM geometry, regression, filtering, dwell and directional state machines). Optional third :test-fixtures only if justified. Split Android modules after demonstrated build/ownership pressure. Keep JVM unit tests independent of Android. Benchmark on-device in app/instrumentation.

## R7. Directional v0.1

Prioritize reading and manga when 2D precision is insufficient. Define upper/lower/left/right zones in normalized display coordinates, configurable activation delay, exit hysteresis, cooldown and one action per activation. Discrete swipes first; continuous scrolling only after testing. Manga page direction configurable. In-app reader simulation first, then system-wide only after service validation. Do not require precise taps for basic reading.

## R8. Distribution and dependencies

GitHub Releases with reproducible dependency/model verification and persistent signing key. Evaluate IzzyOnDroid eligibility separately. Do not assume official F-Droid main-repo acceptance with MediaPipe prebuilt native libraries or model binaries; check current policy and reproducibility requirements. Document source, checksums, licenses and exact build path. FOSS licensing and redistribution must be verified rather than inferred from repository availability.

## R9. Benchmark protocol and decision gates

Compare eye-only, full hybrid, axis-specific hybrid, and directional modes on same users/devices where feasible. Separate fixed mount vs handheld, lighting, viewing distance, glasses, and device resolution. Measure X/Y MAE, P90, target acquisition time, false actions/session, directional precision/recall, latency, tracking loss rate, recalibration frequency, fatigue ratings, thermal and battery behavior. Pre-register target sizes, trial counts and stopping criteria before pilot. Use held-out validation and avoid calibration data leakage. Gate A: safe lifecycle and no stale actions. Gate B: directional intent reliably usable in repeated sessions. Gate C: cursor precision acceptable for defined target sizes, not an arbitrary pixel claim. Gate D: system-wide promotion only after lifecycle and coordinate validation. If Gate B passes and Gate C fails, ship directional-first v0.1 after system integration; retain cursor as experimental.

## R10. Revised phase order

0: repo, dependency verification, camera lifecycle spike, overlay coordinate spike and gesture serialization test. 1: IRIS Lab camera, landmarks, diagnostics, confidence and safe in-app interaction. 2: calibration, precision cursor and directional reading in parallel; benchmark and select. 3: system-wide directional control first if validated; cursor remains optional/experimental until precision gate. 4: robust profiles, scrolling, gestures, compatibility and handheld drift. 5: precision improvements, optional ML only if measured benefit. 6: release, signing, privacy, documentation and distribution review. No release claims without device-level evidence.

## R11. Open decisions

Minimum SDK remains provisional. Exact confidence, drift and dwell thresholds require measurements. Axis-specific weighting must be learned or compared empirically. Continuous camera background behavior and overlay flags need official documentation plus device tests. Distribution channel eligibility and license choice remain open. Accessibility features are not medical claims.

------------------------------------------------------------------------

# v1.2 Phase 0 freeze amendments

## A. Single process-scoped tracking state owner

Introduce `TrackingSessionController` as the sole authoritative owner of tracking session state, implemented as a process-scoped singleton (e.g. application-scoped dependency) in the initial single-process architecture. It exposes `StateFlow<TrackingState>` for observation and serialized event handling for state changes. Camera foreground service, AccessibilityService, overlay and UI are observers or command producers; none independently owns or overrides tracking state.

### Ownership

-   `TrackingSessionController`: session state, session generation/epoch, validity, pause/stop transitions, interaction eligibility, cancellation/invalidation commands.
-   Camera FGS: owns camera resource binding and reports session availability, preemption, permission loss, screen lock and failures.
-   AccessibilityService: reports connection/disconnection and dispatches gestures only when authorized by current controller state and current session epoch.
-   Overlay: renders current state/gaze; clears or hides immediately on invalidation and must not own lifecycle decisions.
-   UI: submits explicit start, pause, resume and stop commands; displays authoritative state.

### Event contract

    TrackingEvent:
      UserStart / UserPause / UserResume / UserStop
      AccessibilityConnected / AccessibilityDisconnected
      CameraAvailable / CameraPreempted / CameraClosed / CameraFailure
      PermissionRevoked / ScreenLocked / DisplayChanged
      FaceLost / ConfidenceLow / CalibrationDrift / StableTracking
      ProcessShutdown

All events are serialized through one controller actor or mutex-protected reducer. A session epoch increments whenever camera or accessibility validity changes. Gaze frames, pending gestures and overlay updates carry epoch/timestamp; mismatched or stale events are rejected.

### Cross-service safety invariants

1.  Accessibility disconnected: invalidate session epoch and pending gestures immediately, clear overlay, request camera stop and stop FGS promptly; no background restart.
2.  Camera preempted/closed: transition to non-dispatching state immediately, invalidate pending gestures and clear overlay on next available UI frame; stop camera FGS when session cannot remain valid or resume is not permitted.
3.  Screen lock, permission revocation or user stop: same invalidation path; stop camera and FGS as applicable.
4.  Gesture dispatch requires controller state TRACKING, camera session valid, accessibility connected, fresh gaze, matching epoch and no conflicting in-flight gesture.
5.  Overlay observes controller state and latest epoch; it never draws stale gaze after invalidation. UI rendering is scheduled on main thread; no literal same-frame guarantee across independently scheduled services.
6.  Controller does not retain camera frames; camera remains owned by camera service.
7.  Process death resets state to STOPPED; no silent automatic restart.
8.  If accessibility is disabled while camera service is active, service destruction/disconnection must notify controller; test OEM timing and fail closed. If callback is delayed, independent session validity checks and explicit stop still apply.
9.  If services are later moved into separate processes, replace singleton/StateFlow assumptions with explicit IPC and retain one authoritative owner. Initial architecture is single-process only.

### Phase 0 verification

-   Disable AccessibilityService while camera FGS is running; verify overlay cleared, pending gesture invalidated, camera closed and FGS stopped.
-   Preempt camera with another app; verify dispatch blocked and overlay clears on next UI frame.
-   Lock screen, revoke permission, kill process and stop via notification.
-   Race test simultaneous stop, camera failure and accessibility disconnect.
-   Verify stale gaze/gesture events from previous epoch are rejected.
-   Record event-to-overlay-clear and event-to-camera-stop latency on device.

## B. Five-point directional calibration

Track B (directional/reading/manga) gains a lightweight calibration profile: - Center neutral. - Up. - Down. - Left. - Right.

Collect multiple stable samples per point, record baseline head pose, relative IOD and face center. Fit directional centroids/thresholds and confidence boundaries, not full 2D regression. Use held-out or repeated trials to validate neutral false activations and direction classification. Hysteresis, cooldown and confidence gating remain mandatory.

### Calibration selection

  Profile               Points Purpose
  ------------------- -------- ----------------------------------------------
  Directional quick          5 Neutral + four directions; fast re-centering
  Cursor quick               9 Basic 2D mapping
  Cursor precision          25 Dense spatial mapping

Five-point calibration is not assumed sufficient for precise cursor mode. Repeat after grip/pose shift or when confidence falls outside calibration envelope. Directional recalibration should be easy to launch from visible UI; Quick Settings/notification entry points remain subject to Android background-start restrictions.

### Phase 2 acceptance

Compare 5-point directional vs 9/25-point cursor calibration for setup time, re-centering frequency, false activation, directional success, fatigue and completion time. Promote directional-first if it passes task-level safety and reliability gates even when 2D cursor precision remains inadequate.

## C. Freeze scope and implementation order

1.  Create `:app` and `:core-gaze`.
2.  Implement pure Kotlin state machine and directional tests.
3.  Implement process-scoped TrackingSessionController with epoch invalidation.
4.  Build camera lifecycle spike and service-disconnect tests.
5.  Build safe in-app five-point calibration and directional sandbox.
6.  Validate overlay/dispatch coordinate transformations before system-wide control.
7.  Record Phase 0 evidence and unresolved OEM/API behavior before Phase 1 promotion.

No measured performance or platform compatibility is claimed by this document.
