# RC1 physical-device release checklist
Status: NOT RUN on device. Record Android/HyperOS version, build, pass/fail and observations; do not record or share camera frames without consent.

| ID | Test | Expected |
|---|---|---|
| 01 | Clean install; deny camera, grant overlay, start demo | Animation appears; no camera indicator |
| 02 | Start tracking without camera permission | Android permission prompt; no silent camera start |
| 03 | Grant camera; start tracking from Studio | Camera indicator, status and moving model |
| 04 | Blink, gaze, talk, tilt, neutral calibration | Matching facial movement, calibration succeeds or reports timeout |
| 05 | Move overlay, lock, unlock, touch-through | Position saved; underlying app usable when locked |
| 06 | Hide/show notification action | Visibility toggles without changing camera session |
| 07 | Stop via notification or Studio | Overlay removed, camera indicator disappears |
| 08 | Rotate portrait/landscape, switch apps repeatedly | No crash, overlay remains in bounds, calibration reset |
| 09 | Body and hands on/off; obstruct camera | Optional trackers behave; no persistent crash |
| 10 | Import exported template, textured SVG, invalid SVG/PNG | Valid files preview; invalid files rejected; backup and reimport |
| 11 | Discord full-screen share with camera off | Remote participant confirms avatar visible; record capture mode |
| 12 | Run Gaming 15 min and Discord 15 min | Record measured FPS, thermal symptoms, crashes; no unsupported performance claims |
| 13 | Revoke overlay/camera permissions, return to app | Explicit error or stop; no unauthorized restart |
| 14 | Deny notification permission | App controls still allow stop; no assumption notification actions visible |
| 15 | Copy diagnostics | Device and session status only; no face images or model names |

Release gate: successful CI for exact commit, all critical device checks pass, no high-severity bugs, appropriate release signing and distribution review. Cubism compatibility is out of scope and not claimed.

## V4.9.4 RC1 — upgrade and V2 acceptance
Source baseline 1fe1dda55004e11361224543c4af1560b00cd1ef: Community CI run 48274475902 succeeded; Direct Upload isolated fake-transport tests 24 checks passed. This does not verify personal APK, physical WebView, FCM, or a live transfer. This version-only change requires a new successful CI run before a private source pin review.

- Personal build: com.sbr.avatar.foundation, existing persistent signing key; verify current installed versionCode and certificate before installation. Community com.sbr.avatar.community is not a personal upgrade. Keep existing private build source lock unchanged until reviewed; no automatic dispatch or APK distribution.
- Before upgrade, export existing workspace backup and keep a separate verified copy. Check old project/library counts, existing selected model, recovery, Connect grant and installation identity after upgrade; do not uninstall/clear data to resolve a signature mismatch.
- V2: create project from PNG; test 2048 and 4096 textures, add/replace/delete, locked layers and masks, touch UV/keyforms, revision, explicit and automatic recovery, export readback, backup/restore. Confirm existing V1 archives and models still open. Confirm no originals overwritten.
- V2 runtime: publish reviewed complete model, select explicitly, test local texture interception with blockNetworkLoads, face tracking, Rig Lab, floating overlay and stream output. Compare actual FPS, app PSS, thermal state, recording output and cache cleanup. 15 FPS is initial cap in service, not a measured benchmark; stop on resource pressure. Test process death, rotation, stop and restart. Experimental V2 until device checks pass.
- Connect: preserve existing FCM and manual foreground session; test real wake, receipts, reconnect, revoke and idle traffic. Direct binary upload/download candidates remain dormant and are NOT release-ready network features until private Site contract review and end-to-end verification. No changes to live Site or plugin are required for local Creator tests.
- No physical QA or APK build performed by this commit. Do not label this candidate a stable release.
