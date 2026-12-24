# IRIS v1.3 Amendment: Tracking State Machine

**Status:** Proposed. Not implemented or tested. Where this conflicts with R4 or v1.2 amendment A, this amendment applies. Timing values are starting hypotheses.

## 1. Action target

Each session has a target: `IN_APP` (sandbox) or `SYSTEM` (accessibility gestures). "Accessibility connected" is required only for `SYSTEM`. The target cannot change during a session.

## 2. States

| State | Camera | May dispatch |
|---|---|---|
| STOPPED | Off | No |
| STARTING | Opening | No |
| CALIBRATING | On | No |
| TRACKING | On | Yes |
| PAUSED_USER | On | No |
| PAUSED_CONFIDENCE | On | No |
| PAUSED_CAMERA_UNAVAILABLE | Interrupted, service retained | No |
| PAUSED_LOCKED | Off | No |
| RESUME_REQUIRED | Off, or on but unusable | No |
| STOPPING | Closing | No |

## 3. New events

`StartFailed`, `Unlocked`, `CalibrationRequested`, `CalibrationSucceeded`, `CalibrationCancelled` (includes failure), `CalibrationInvalid` (persistent drift), `GazeResumeHeld`.

## 4. Guards

- **stable:** `StableTracking` received in the current epoch, with no later `FaceLost`, `ConfidenceLow` or `CalibrationDrift`.
- **calibrated:** a valid profile matches the current display configuration.
- **ready:** stable, calibrated, camera valid, and accessibility connected if target is `SYSTEM`.

## 5. Global rules (checked first, in this order)

| Event | Applies to | Next state |
|---|---|---|
| ProcessShutdown | All | STOPPED |
| UserStop, PermissionRevoked, CameraFailure | All except STOPPED, STOPPING | STOPPING |
| AccessibilityDisconnected (`SYSTEM` only) | All except STOPPED, STOPPING | STOPPING |
| ScreenLocked | All except STOPPED, STOPPING | PAUSED_LOCKED; close camera and stop foreground service |

Events arriving together are processed one at a time. STOPPING is never overridden except by ProcessShutdown.

## 6. State transitions

Any state and event pair not covered in section 5 or below leaves the state unchanged. It may still update the stable flag.

| State | Event [guard] | Next state |
|---|---|---|
| STOPPED | UserStart [permission granted; accessibility connected if `SYSTEM`] | STARTING |
| STARTING | CameraAvailable [not calibrated] | CALIBRATING |
| STARTING | StableTracking [ready] | TRACKING |
| STARTING | StartFailed | STOPPING |
| STARTING | CameraPreempted, CameraClosed | RESUME_REQUIRED |
| STARTING | DisplayChanged | RESUME_REQUIRED |
| CALIBRATING | CalibrationSucceeded | PAUSED_USER |
| CALIBRATING | CalibrationCancelled, DisplayChanged | RESUME_REQUIRED |
| CALIBRATING | UserPause | RESUME_REQUIRED |
| CALIBRATING | CameraPreempted, CameraClosed | RESUME_REQUIRED |
| TRACKING | UserPause | PAUSED_USER |
| TRACKING | FaceLost, ConfidenceLow, CalibrationDrift | PAUSED_CONFIDENCE |
| PAUSED_USER, PAUSED_CONFIDENCE | UserResume or GazeResumeHeld [ready] | TRACKING |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE | CameraPreempted [service retained] | PAUSED_CAMERA_UNAVAILABLE |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE | CameraPreempted [not retained], CameraClosed | RESUME_REQUIRED |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE | DisplayChanged [calibrated] | PAUSED_CONFIDENCE |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE | DisplayChanged [not calibrated] | RESUME_REQUIRED |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE | CalibrationInvalid | RESUME_REQUIRED |
| TRACKING, PAUSED_USER, PAUSED_CONFIDENCE, RESUME_REQUIRED | CalibrationRequested [camera valid] | CALIBRATING |
| PAUSED_CAMERA_UNAVAILABLE | CameraAvailable [service retained] | PAUSED_CONFIDENCE |
| PAUSED_CAMERA_UNAVAILABLE | CameraClosed | RESUME_REQUIRED |
| PAUSED_LOCKED | Unlocked | RESUME_REQUIRED |
| RESUME_REQUIRED | UserResume or CalibrationRequested [camera off, visible activity] | STARTING |
| RESUME_REQUIRED | UserResume [camera valid, calibrated] | PAUSED_CONFIDENCE |
| STOPPING | CameraClosed (also reported if the camera never opened, or after a 2 s close timeout) | STOPPED |

## 7. Epochs

Increment the session epoch on every state change, camera or accessibility validity change, and display change. Reset the stable flag on each increment. Reject gaze frames, queued actions and overlay updates from older epochs. A new `StableTracking` is therefore needed after entering a paused state.

## 8. Gestures already dispatched

`dispatchGesture` has no direct cancel call. Invalidation reliably covers only actions not yet dispatched.

- Keep one gesture in flight and no queue of future strokes.
- Cap gesture duration at 600 ms initially, and verify long press works within it.
- Check state and epoch immediately before dispatching gestures and global actions.
- Do not send a dummy gesture to cancel another; it injects a touch of its own.
- Ignore completion callbacks from old epochs, apart from releasing the in-flight slot.

## 9. Hands-free recovery

| Situation | Recovery |
|---|---|
| User pause, low confidence, face loss | Gaze hold or touch |
| Camera returns with service retained | Gaze hold or touch |
| Screen lock, lost camera session, invalid calibration | Touch or helper in the app |
| Stop, permission loss, accessibility disconnect, process death | Touch or helper to start again |

`GazeResumeHeld` uses one large dedicated zone with a 2,000 ms hold. It arms only after stable tracking, and the gaze must first be outside the zone. It never fires other actions. Onboarding must state which situations need touch or a helper.

## 10. Phase 0 tests

- Table-driven JVM test of every state and event pair, including ignored pairs.
- Test both `IN_APP` and `SYSTEM` targets.
- Old-epoch actions are rejected after pause and resume.
- Stop or lock during an in-flight gesture: no later gesture is dispatched.
- Gaze resume does not fire from a glance or from a gaze already resting in the zone.
- Measure false resumes per hour while paused.
