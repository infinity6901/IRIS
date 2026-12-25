# IRIS

Offline-first Android accessibility utility for hands-free phone control with eye tracking.

**Status: early development.** The app runs the front camera in a foreground service and shows face and eye diagnostics. It has a five-point directional calibration and an in-app reading test. An optional accessibility service can swipe in other apps for reading and paging. The gaze cursor is not implemented yet. Not a medical device.

- `core-gaze/`: pure Kotlin tracking state machine, session controller, dispatch gate, directional calibration and dwell logic
- `app/`: Android app
- `docs/`: [master plan](docs/IRIS_Master_Project_Plan_v1.2.md) and [v1.3 state machine amendment](docs/IRIS_v1.3_Amendment.md)

## Build

CI builds every push. The debug APK is attached to each run as `iris-debug-apk`.

Locally, with JDK 17 and the Android SDK: `./gradlew :core-gaze:test :app:assembleDebug`

## Third-party model

The build downloads [MediaPipe Face Landmarker](https://huggingface.co/litert-community/MediaPipe-FaceLandmarker) (`face_landmarker.task`, listed as Apache 2.0) and checks its SHA-256.

No license has been chosen yet for IRIS itself.
