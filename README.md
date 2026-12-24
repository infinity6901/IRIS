# IRIS

Offline-first Android accessibility utility for hands-free phone control with eye tracking.

**Status: early development.** The camera, eye tracking and accessibility service are not implemented yet. Not a medical device.

- `core-gaze/`: pure Kotlin tracking state machine, dispatch gate, directional calibration and dwell logic
- `app/`: Android app
- `docs/`: [master plan](docs/IRIS_Master_Project_Plan_v1.2.md) and [v1.3 state machine amendment](docs/IRIS_v1.3_Amendment.md)

## Build

CI builds every push. The debug APK is attached to each run as `iris-debug-apk`.

Locally, with JDK 17 and the Android SDK: `./gradlew :core-gaze:test :app:assembleDebug`

No license has been chosen yet.
