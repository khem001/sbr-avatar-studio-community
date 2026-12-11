# Public release review — preparation only

## Observed source and history
The previous private history includes tracked Firebase client configuration; removing it from the latest tree does not remove prior copies. The preparation snapshot contains text source, documentation and SVGs rather than bundled AI model weights or APKs. A clean export is required. A filename inventory and selected content checks are not a complete history/secret audit. Review branches, tags, PR diffs, logs, GitHub settings and any original credentials independently.

## Firebase / private Hub
The existing owner integration uses Firebase Messaging only in the Android dependency list, with explicit token registration and wake messages, not a Firestore database client. Check actual Google Cloud API key restrictions, enabled services, project IAM, service account keys, FCM HTTP v1 permissions and backend credential storage. Firebase client API keys are not equivalent to server secrets. Review database/storage rules only if those services are enabled. Do not enable App Check or change live rules without compatibility testing.
- https://firebase.google.com/docs/projects/api-keys
- https://firebase.google.com/support/guides/security-checklist
- https://firebase.google.com/docs/cloud-messaging/server-environment
Private workspace sharing alone does not certify every API route. Owner-side review must verify that missing/invalid authentication is rejected, installation tokens cannot access other devices, scope and revocation are enforced, and push registration cannot cross installations. No live authorization or Firebase console configuration is certified by this source review.

## Dependency / rights inventory
| Item | Evidence and limit |
| --- | --- |
| MediaPipe Tasks Vision 0.10.21 | Upstream project code Apache-2.0; exact Android AAR and transitive notices still need review. https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE |
| Face Landmarker float16/1 | Official model downloaded at build time; exact complete bundle rights and notices still need review. https://discuss.ai.google.dev/t/mediapipe-face-landmarker-license-coverage-and-third-party-hosting-clarification/197824 |
| Pose Landmarker Lite float16/1 | Maintainer confirms the distinct Full bundle under Apache-2.0 at https://github.com/google-ai-edge/mediapipe/issues/6306 ; this is not evidence for the exact Lite bundle. Verify the exact asset separately. |
| Hand Landmarker float16/1 | Verify exact model-card license, metadata and redistribution terms. |
| ONNX Runtime Android 1.20.0 | Upstream MIT; exact AAR notices and transitive components must be inventoried. https://github.com/microsoft/onnxruntime/blob/main/LICENSE |
| CameraX 1.4.2 / Lifecycle 2.8.7 | Existing component notice identifies Apache-2.0; verify exact resolved dependencies. |
| Firebase Messaging 24.1.2 | Verify exact resolved package and notices. |
| Retired Test Bot A/B | Geometric SVG fixtures removed from the runtime package; earlier starter character art remains excluded. |
| User-imported image/voice weights | Not bundled in source; no permission to redistribute user data is implied. |

The community source can be evaluated separately from binary distribution. Build-time model downloads do not establish rights to redistribute APKs containing those files. Public APK upload remains blocked. Record exact dependency hashes, model hashes, provenance, notices, and approval before any distribution. Source publication also requires review of all included files and rights.

## V4.3.2 alpha publication gates
- Reviewed source snapshots are distinct from release binaries. No public APK or model weights are approved by this milestone.
- A clean source tree is insufficient if Git author or committer metadata reveals private contact details. Review all reachable commits and refs, PRs, artifacts and releases. Do not publish the repository until the owner accepts metadata exposure or a fresh clean publication repository is verified. A new privacy setting does not rewrite existing commits; unreachable objects may persist after history rewriting.
- Owner must confirm rights to the included project source and procedural starter art. Preserve notices and review third-party assets separately. The exact runtime/model redistribution audit is still pending.
- Enable private vulnerability reporting where available. Review live backend authorization separately; no owner backend change is part of this source milestone.
- Community CI tests main pushes automatically, guarded by the designated public repository ID and visibility, with no artifact upload. APK assembly remains manually requested and never published. Android build, device QA and personal integration remain unverified and must not be represented as passed.

The earlier starter SVGs and their later geometric replacements are excluded from the current runtime package. A previously selected retired ID falls back through the existing library selection guard. Source publication is separate from APK redistribution; binary rights review and Android validation remain pending.
