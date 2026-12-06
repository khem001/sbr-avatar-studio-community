# SBR Avatar Studio — Development and Quota Policy
Community source candidate. The owner's private development policy remains in the private repository; this file contains the public contribution/build rules.

- Read the current commit and relevant source before editing. Preserve other contributors' work. Use focused commits, tests and documentation; no replacement of existing working engines without reason.
- Local-first. Do not send private source, credentials, user assets or voice/image data to external services. No automatic paid API, VPS, Codespaces, deployment, cache/storage increase or larger runner.
- CI is workflow_dispatch only, standard Linux runner, cache disabled, 20-minute timeout. Run targeted local tests before asking for approved full CI. Do not disable or skip a failing test to achieve green status.
- build_apk defaults false. Community CI may compile and verify a debug APK only when explicitly requested. Do not upload an APK, model, report or other artifact before approval and exact rights review. Do not run personal builds on public CI.
- Default community build has no Hub origin and no Firebase configuration. A custom Hub must be independently configured, authenticated and protocol-compatible. Personal configuration belongs outside Git. No token logging or server private keys in app source.
- Keep the existing personal application ID and the distinct community application ID; preserve Android Keystore binding, user permissions, revocation, bounded resource limits, local-first rendering, and explicit microphone/camera consent.
- Before publishing any source snapshot, run the public-source guard and review the entire source, licensing, history exposure, actual server authorization and package contents. Export a clean snapshot rather than exposing private history. The guard is not a comprehensive secret scanner or release certification.
- Preserve all upstream copyright and license notices. Only contribute material you have rights to license. No unreviewed model weights or user data in the repository. Public APK distribution is blocked pending exact dependency/model/art rights and device QA.
- Report the commit SHA, local test status, Android CI status, physical device status and APK status separately. If a tool or environment is unavailable, state that instead of claiming success. No automatic publication, billing or background work.
- Use manual tests from the existing workflow; all existing mesh/rig/renderer/Hub/voice test coverage must remain. Preserve current performance budgets and do not reduce tracking/rendering quality to save cloud compute.

## V4.3 Open Core architecture
- This Community repository is the single source of truth for every non-private feature, shared protocol and bug fix. Review and test changes here before personal integration. Private builds consume an exact reviewed commit, not a moving branch; configuration stays outside this repository. Do not copy private branches or configuration back into Community.
- Community CI is offline-profile only (no configured Hub/Firebase). Private integration runs only in the separate private repository or a local owner-controlled environment. A successful general CI run is not proof of private FCM or device interoperability.
- ChatGPT-first authoring: preserve local pixel, mesh, rig, physics and rendering tools. Retire optional image inference only after equivalent tested workflows and migration for existing projects; keep real-time tracking. Voice inference remains separate from image AI and must not be removed as a side effect.

## Source-alpha publication
- Keep private contact details out of files and Git author/committer metadata. Check every reachable commit, not only HEAD. Email privacy settings do not retroactively modify commits. If old metadata remains, keep the affected repository private and prepare a clean publication repository with verified metadata; a force-push alone does not guarantee old objects are inaccessible.
- Source publication is separate from APK distribution. Require owner approval for included source/art rights and the publication boundary. Do not claim security certification or completed device testing. Follow SECURITY.md for vulnerability reporting; do not put credentials or exploit details in public issues.
