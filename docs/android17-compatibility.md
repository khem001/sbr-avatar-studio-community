# Android 17 / HyperOS 4 qualification

Source baseline remains compile SDK 35, target SDK 35, min SDK 29. A separate proposed toolchain migration to compile SDK 37, AGP 9.2.0 and Gradle 9.4.1 could not be applied to the branch together with workflow updates. Do not claim migration complete. Private packaging must also support the upgraded tools before changing the baseline.

Android 17 memory limits may affect apps regardless of target. Existing Diagnostics now explicitly reads up to eight historical process exits (API 30+) on request; only classification/time/PSS are shown, not raw descriptions or traces. REASON_OTHER + MemoryLimiter:AnonSwap follows official Android 17.0/17.1 guidance. No background monitoring or upload. No new memory ceiling.

Device qualification pending: cold launch, orientation, keyboard, split windows, camera and face/body/hand tracking, game overlay, foreground voice, screen capture, FCM/queue/transfer with screen off, creation under memory pressure, save/export/preview. Existing foreground service starts unchanged. No APK, Site, permission or protocol changes.

References: https://developer.android.com/about/versions/17/behavior-changes-all
https://developer.android.com/about/versions/17/behavior-changes-17
https://developer.android.com/build/releases/agp-9-2-0-release-notes

## Runtime preparation, without SDK migration

MainActivity releases decoded catalog thumbnails when stopped, not on every focus change. Existing page state, favorites, catalog metadata and disk cache remain. In-flight thumbnail loads are invalidated by the existing epoch; visible cards reload on resume. LiveVoiceEngine checks AudioTrack play state before priming and during existing route validation; no automatic retry, additional polling, background-start privilege or permission change. A PLAYING state is necessary but does not prove audible output. Android 17 can also mute or deny audio depending on lifecycle and device policy; real headset, game and Discord testing remains necessary. The repository account reports admin permission, but a prior ref update including changed workflows failed; workflow-write authorization is not confirmed. Compile/target SDK remain 35 until the toolchain and CI can be migrated together.

## Native runtime dependency review

Pin MediaPipe Tasks Vision 0.10.32 (published Android Tasks release after the 16 KiB support changes) and ONNX Runtime Android 1.27.0. Retain the existing model files, tracking code, inference configuration, CameraX 1.4.2 and Firebase Messaging 24.1.2 for this batch. Do not migrate CameraX and FCM before reviewing SDK requirements and private Connect registration compatibility. These are bounded candidate upgrades, not a claim that every native library is aligned or that inference is faster. The existing APK verifier reports 64-bit ELF PT_LOAD alignment as a diagnostic, not a new internal build gate. The actual packaged APK must additionally be checked with zipalign -c -P 16 4 and tested on the device. Diagnostics displays actual kernel page size, Android API and target SDK. Compile and target remain 35; no APK generated.

References: https://github.com/google-ai-edge/mediapipe/issues/6165
https://github.com/google-ai-edge/mediapipe/issues/5978
https://github.com/microsoft/onnxruntime-extensions/issues/1093
https://developer.android.com/guide/practices/page-sizes
https://developer.android.com/jetpack/androidx/releases/camera
https://firebase.google.com/support/release-notes/android

## Toolchain migration attempt

Compile SDK 37, AGP 9.2.0, Gradle 9.4.1 and Build Tools 36.0.0; target 35 and min 29 unchanged. This supersedes earlier baseline notes only if the migration commit is on the branch. Private packaging must use matching tools. Compilation and lint must pass before packaging. No APK or deployment.

## SDK platform naming correction

The first API 37 CI failed before compilation: sdkmanager could not find `platforms;android-37`. Android SDK Platform 37.0 is published under `platforms;android-37.0`, as confirmed by the GitHub runner-images maintainers (https://github.com/actions/runner-images/issues/13859). Install that exact package in both workflows and explicitly use `compileSdk { version = release(37) { minorApiLevel = 0 } }`. No SDK directory aliases, fallback or suppressed checks. Target SDK 35 and min SDK 29 remain unchanged. Private packaging needs the same platform path. Full Android compilation and lint remain to be verified.

## AGP 9 generated assets correction

API 37.0 SDK installation passed in Community Android CI. Iki Creator CI still used Gradle 8.9; all three Android workflows now use 9.4.1 and explicitly install platform 37.0 when missing. AGP 9 rejects Provider objects passed to AndroidSourceSet. Generated assets now use variant.sources.assets.addGeneratedSourceDirectory, with an explicitly declared variant staging task wired to the existing model downloads and Iki preparation. Existing producer paths and optional private license inventory steps remain unchanged. Staging is build-time only and does not bundle duplicate asset directories. Community CI now also merges debug assets and verifies required files without assembling an APK. No compatibility override or disabled test. See https://developer.android.com/reference/tools/gradle-api/9.2/com/android/build/api/variant/SourceDirectories . Compilation, merge and lint are pending CI.

## Camera and push runtime qualification

Community Android CI and Iki Creator CI passed on the API 37.0 / AGP 9.2 / Gradle 9.4.1 baseline (0b938af). Update all three CameraX modules together from 1.4.2 to stable 1.5.3, which includes the 1.5.2 fix for unrecognized dynamic range profiles on Android 17 when binding use cases. Choose the smaller stable update instead of changing to the 1.6 camera backend in the same batch. Preserve existing resolution, RGBA image analysis, backpressure, tracking and lifecycle logic.

Update Firebase Messaging from 24.1.2 to 25.0.2, including the SharedPreferencesQueue ANR fix. This is a deliberately bounded interim version, not the newest Firebase release: 25.1 introduces FID registration and deprecates the existing token APIs. Keep the current token-based Hub registration, no new analytics, no change to auto-init policy, no new polling or permissions. Review an FID migration separately with server support, rather than change the Android contract while the Site is quota-limited. Community CI does not prove private FCM delivery. Verify registration, token refresh, job wake and retained installation on the signed personal APK before qualification. 

References: https://developer.android.com/jetpack/androidx/releases/camera (1.5.2/1.5.3); https://firebase.google.com/support/release-notes/android (25.0.2/25.1.0). Compile 37.0, target 35 and min 29 remain unchanged. No version code change, personal build, Site deployment or protocol migration.
