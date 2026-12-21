# Android 17 / HyperOS 4 qualification

Source baseline remains compile SDK 35, target SDK 35, min SDK 29. A separate proposed toolchain migration to compile SDK 37, AGP 9.2.0 and Gradle 9.4.1 could not be applied to the branch together with workflow updates. Do not claim migration complete. Private packaging must also support the upgraded tools before changing the baseline.

Android 17 memory limits may affect apps regardless of target. Existing Diagnostics now explicitly reads up to eight historical process exits (API 30+) on request; only classification/time/PSS are shown, not raw descriptions or traces. REASON_OTHER + MemoryLimiter:AnonSwap follows official Android 17.0/17.1 guidance. No background monitoring or upload. No new memory ceiling.

Device qualification pending: cold launch, orientation, keyboard, split windows, camera and face/body/hand tracking, game overlay, foreground voice, screen capture, FCM/queue/transfer with screen off, creation under memory pressure, save/export/preview. Existing foreground service starts unchanged. No APK, Site, permission or protocol changes.

References: https://developer.android.com/about/versions/17/behavior-changes-all
https://developer.android.com/about/versions/17/behavior-changes-17
https://developer.android.com/build/releases/agp-9-2-0-release-notes

## Runtime preparation, without SDK migration

MainActivity releases decoded catalog thumbnails when stopped, not on every focus change. Existing page state, favorites, catalog metadata and disk cache remain. In-flight thumbnail loads are invalidated by the existing epoch; visible cards reload on resume. LiveVoiceEngine checks AudioTrack play state before priming and during existing route validation; no automatic retry, additional polling, background-start privilege or permission change. A PLAYING state is necessary but does not prove audible output. Android 17 can also mute or deny audio depending on lifecycle and device policy; real headset, game and Discord testing remains necessary. The repository account reports admin permission, but a prior ref update including changed workflows failed; workflow-write authorization is not confirmed. Compile/target SDK remain 35 until the toolchain and CI can be migrated together.
