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
