# V4.0.0 RC1 — device readiness, not device certification
Base: V3.9.4. Diagnostic JSONL crash-tail recovery before append (bounded backward scan, preserve unrecognizable tail); count rejected queue writes atomically, retain opt-in, 1 MiB/day, seven days. JVM simulates 8 days at 120-second sample cadence, 10,080 retained records and interrupted writes. No camera/image/audio content collected. Not an elapsed-time device endurance test.

## Device test protocol (Xiaomi Pad 7 Pro, physical device required)
Record Android version, app version, model, orientation, refresh rate, selected render FPS, tracking rate, adaptive toggles, other apps, charging state and ambient conditions. Enable local diagnostics voluntarily, export at the end. Keep adaptive quality disabled for baseline unless user elects otherwise.
1. Cold launch and import: V2 and V14 (320 synthetic layers); compare preview and hashes; reject duplicates; verify old model remains.
2. Benchmark: existing 24/64/128/198/262/320 fixtures, same mode and settings, compare measured output, draw CPU P95 and PSS. PSS is app process only, not total GPU/WebView memory.
3. Tracking: 15 min head/eye/mouth, calibration while still and moving, occlude camera 5/30/120 s, return, hold exact visible pose and resume. Check no invalid geometry, stuck face or unexpected reset.
4. Overlay: 20 rotation cycles, 20 hide/show and lock/unlock cycles; switch game/Discord, verify touch-through and portrait/landscape placement. Verify screen share on actual Discord client; Android may omit overlays for app-only capture.
5. Gaming endurance: 30 min then 60 min with representative game, record game FPS separately, tracking FPS, renderer FPS, CPU, PSS trend, thermal status. Compare baseline game alone with matched scene/settings; avoid claiming thermal thresholds or FPS until measured. Stop on critical thermal condition or user request.
6. Recording: silent/mic/AI, 10 s and configured duration, stop via UI/notification and projection revocation; verify playable MP4, track duration and A/V alignment. Confirm previous successful file remains on failure. Exercise low storage safely without filling the device.
7. Repeat session start/stop 10 times; capture post-stop PSS after a fixed cooldown, inspect trend rather than a single sample. Check resource cleanup and no unexpected running mic/camera.
8. Export local diagnostics, verify JSONL parsing and record_count; check absence of personal content. Turn off if desired.

## Release gates
CI JS/JVM/WebGL/MeshPack/Android lint pass; real device test results attached; no crashes or stuck sessions in test matrix; document observed FPS/PSS/thermal, not invented thresholds. Hub V14 Site source and real export remain separate blocked gate. No APK build on push. User must explicitly request APK before device testing. RC1 is source-only readiness, not a stable release.
