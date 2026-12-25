# Device evidence

## 2026-12-25: camera spike (commit 'Add camera foreground service spike')

| Source | Device | Result |
|---|---|---|
| CI emulator | API 26, 34, 36 | Start, stop, notification stop, lock and resume, repeated restart passed |
| User report | OnePlus Nord 3 5G (CPH2491), OxygenOS 16.0.5 | "Working as intended" |

The user report was a single overall statement. Camera preemption and permission revocation are not recorded individually, so treat them as unverified. Rotation is not wired to the state machine.
