# Open Core V4.3 — architecture

Community is the canonical source for UI, creator, pixel operations, mesh/rig/physics, tracking, rendering, stream, voice and generic Connect protocol. Fix shared defects here; private integration should not maintain a divergent copy of application engines.

## Build boundary
| Profile | Package | Hub | Firebase |
| --- | --- | --- | --- |
| Community CI | com.sbr.avatar.community | absent | disabled |
| Contributor local | com.sbr.avatar.community | independently configured | optional, own project |
| Owner personal | com.sbr.avatar.foundation | owner supplied locally | optional, own project |

The default build and CI do not carry an owner origin or Google services client JSON. Community CI rejects personal/configured profiles. A private adapter consumes an explicitly reviewed immutable Community commit and adds only owner configuration in an isolated local build directory. Never use a moving branch as a private build dependency. Never expose installation tokens, service-account credentials, signing material, private config, or personal APK in public workflows. Service credentials belong on the backend, not in any APK.

Before promoting a core commit: targeted tests; successful Community CI for the exact commit (automatic tests/lint; explicitly requested internal APK build when needed); review source changes and dependency rights; then private integration and physical-device QA. A private build requires separate explicit approval. Shared fixes return to Community first; do not reverse-sync private files.

Existing personal app data and signer must be preserved. A package-name match alone does not guarantee an APK can update an installed debug build. Preserve the legacy private branch as fallback. No public APK distribution or live backend changes are authorized by this architecture milestone.
