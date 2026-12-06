# V4.2 Open Source Preparation (not a release)

Keep the original development repository private. A branch is not an isolated public repository: making the repository public exposes other branches/history. Use a separately created clean snapshot repository after review; do not rewrite or delete the private history.

## Build profiles
- Community default: gradle :app:assembleDebug; applicationId com.sbr.avatar.community; no Hub origin, Firebase off. Tracking, rigging, rendering and local engines remain in the same source.
- Community custom Hub: gradle :app:assembleDebug -PsbrHubOrigin=https://your-hub.example ; requires an independently compatible sbr-hub/1 backend. Optional FCM: add -PsbrFirebase=true and place your own Firebase Android client config in app/google-services.json for the community applicationId. No owner service or credentials are included.
- Personal: gradle :app:assembleDebug -PsbrPersonal=true -PsbrHubOrigin=https://your-private-hub.example -PsbrFirebase=true ; supply the original Firebase Android client config locally for com.sbr.avatar.foundation. Do not commit it or expose it to public CI. Existing private development branch remains the fallback. Installing over existing APK also requires matching signer.
- Without a configured origin, Connect fails closed at bootstrap, UI, credential, service and transport boundaries. FCM requires explicit configuration; optional polling retains its prior user consent. Custom servers must independently implement authentication, queue, push, scopes and revocation. No server is deployed by this change.

## Before any public visibility or clean export
1. Preserve existing private source and backup. Verify full Git history across branches/tags, prior PR diffs, release assets, Actions logs/artifacts, external docs and personal config. Rotate any exposed credential; deleting a tracked file at HEAD does not delete history.
2. Review current snapshot for credentials, tokens, device identifiers, owner-specific URLs, embedded personal data and rights. Verify owner Hub endpoints reject unauthenticated/unauthorized requests; review Firebase restrictions, server credentials, rules and push registration. Private Site sharing alone is not proof of API access control.
3. Confirm third-party/model/art rights; keep public APK upload disabled until exact notices and rights are verified. Do not export private project data.
4. Run targeted JVM/JS tests, Android lint and requested build for both profiles, then physical device tests. Verify no owner configuration or origin in community package and successful pairing/FCM on personal build. No CI/build is implied by this source commit.
5. Set protected default branch and manual-only CI; publish the clean snapshot only after owner approval. Do not expose the old private history.

## Clean source export (local, no CI or network)
From a clone of the reviewed preparation branch, run `python3 tests/test_public_source.py`, then `python3 tools/public_source.py --ref HEAD`. If the checks and independent manual review pass, run `python3 tools/public_source.py --ref HEAD --out ../sbr-avatar-community-source.zip`. The ZIP contains tracked regular files of that exact commit only, not Git history or local configuration. It refuses unexpected binary files, detected credential patterns, owner-specific hosted Hub addresses, or missing required safeguards. It is not a comprehensive secret scanner. Do not publish just because this check passes.

Extract into a new empty directory and initialize a new Git repository there with `git init -b main`, `git add .`, `git commit -m "Initial reviewed community source"`. Create a separate empty private GitHub repository for verification; connect that new directory to it and push the new main branch only. Verify the first commit has no parent, then approve public visibility separately. Do not push old branches, tags, artifacts or private history. No tool here creates a repository or changes visibility automatically.
