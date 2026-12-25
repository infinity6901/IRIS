# Device evidence

## 2026-12-25: camera spike (commit 'Add camera foreground service spike')

| Source | Device | Result |
|---|---|---|
| CI emulator | API 26, 34, 36 | Start, stop, notification stop, lock and resume, repeated restart passed |
| User report | OnePlus Nord 3 5G (CPH2491), OxygenOS 16.0.5 | "Working as intended" |

The user report was a single overall statement. Camera preemption and permission revocation are not recorded individually, so treat them as unverified. Rotation is not wired to the state machine.

## 2026-12-25: minimum SDK raised to 28

MediaPipe `tasks-vision` 0.10.35 failed to load on the API 26 x86_64 emulator: `cannot locate symbol "aligned_alloc"`. Android provides that symbol from API 28. ARM libraries were not tested on API 26.

## 2026-12-25: face diagnostics on OnePlus Nord 3 (user screenshots)

- 21 to 30 results per second. Processing median 41 to 76 ms, p95 74 to 187 ms. This excludes camera acquisition.
- Landmarks drew a face. Closed eyes (openness 0.10) and large head turns or tilts were reported as such.
- With the head turned 57 degrees the eye values were meaningless and were rejected.
- Not yet measured: how far the eye values move when only the eyes move.

## 2026-12-25: first eye calibration on OnePlus Nord 3 (user screenshot)

Movement from centre in eye widths: up 0.028, down 0.013, left 0.006, right 0.027. Within-step noise 0.001. It failed a fixed 0.02 minimum, which was a guess. A hint text below the centre target may also have pulled the eyes. Replaced by two-round validation, with blendshape and head signals added.

## 2026-12-25: two-round calibration on OnePlus Nord 3 (user screenshots)

None passed, over two eye and two head attempts. Head movement was large (up about 12 degrees) but cross-round accuracy was 0 to 55 percent for most directions, so the rounds disagreed or the check is too strict. Iris up and right reached 100 percent in one run; down was weak in every method. Cause not yet established.
