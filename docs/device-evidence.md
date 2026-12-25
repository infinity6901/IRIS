# Device evidence

## 2026-12-25: camera spike (commit 'Add camera foreground service spike')

| Source | Device | Result |
|---|---|---|
| CI emulator | API 26, 34, 36 | Start, stop, notification stop, lock and resume, repeated restart passed |
| User report | OnePlus Nord 3 5G (CPH2491), OxygenOS 16.0.5 | "Working as intended" |

The user report was a single overall statement. Camera preemption and permission revocation are not recorded individually, so treat them as unverified. Rotation is not wired to the state machine.

## 2026-12-25: minimum SDK raised to 28

MediaPipe `tasks-vision` 0.10.35 failed to load on the API 26 x86_64 emulator: `cannot locate symbol "aligned_alloc"`. Android provides that symbol from API 28. ARM libraries were not tested on API 26.
