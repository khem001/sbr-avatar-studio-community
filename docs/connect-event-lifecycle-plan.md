# Connect event lifecycle — pre-integration gate
Observed on RC4: HUB_FGS_TIMEOUT and HUB_FCM_NO_SESSION. Android 15 dataSync foreground service budget is six hours per 24 hours; do not bypass it or change FGS type merely to evade it.
Sources: https://developer.android.com/develop/background-work/services/fgs/timeout and https://firebase.google.com/docs/cloud-messaging/android-message-priority .
Current HubQueueService already stops polling an empty queue, but keeps the foreground service resident. Separate durable owner-enabled state from active drain before changing that contract. Use event-triggered scheduled work for normal FCM and eligible expedited work for high-priority user-visible messages; no periodic job, no unlimited FGS and no silent escalation of message priority.
Required gates:
- Preserve all paired credentials, read/create/publish/diagnostics grants, explicit disable and revocation. Never treat a wake hint as authorization.
- Single execution ownership spanning all local editors, backup, playback and remote mutations. Existing running flag guards these paths; migrate atomically with the lifecycle rather than simply stopping service on empty.
- Preserve durable replay journal, direct-transfer reconciliation and expiry-bound hold; never resend ambiguous writes. Keep diagnostic cursor binding/expiry and monitor revision semantics across idle transitions or explicitly reject stale cursors.
- On authenticated empty queue stop active work; coalesce only real wakes; finite failure recovery with network constraints. FCM registration refresh on token changes, no periodic health check.
- Test normal/high-priority delivery, force-stop/reopen, Doze, process death, network loss, owner stop/revoke during execution, simultaneous local edit, receipt uncertainty, monitor and expired diagnostic cursors on real Android. Do not change production Hub or declare delivery verified based on CI.
This file documents the pending migration, not an implementation or approval to deploy.
