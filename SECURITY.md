# Security policy

## Supported versions
The Community source alpha is experimental. Report issues against the current development commit; there is no supported production APK or guaranteed patch schedule.

## Report a vulnerability privately
Use GitHub Security > Report a vulnerability if private vulnerability reporting is enabled for this repository. If that option is unavailable, open a minimal issue asking the maintainer for a private reporting channel, without technical exploit details or personal data. Do not post credentials, service URLs, tokens, private keys, personal logs, camera or microphone content, private projects, or instructions to exploit a live service in public issues.

Provide a minimal reproduction using a test project or synthetic fixture, affected commit, expected and observed behavior, and impact. Do not access other accounts or installations or test a production Hub without authorization.

## Trust boundaries
The default Community build is offline-profile, without an owner Hub origin or Firebase configuration. Optional Connect requires an independently authorized compatible server. Server credentials must remain server-side; never put service-account keys or signing material into an app or source repository. Review token scopes, revocation, authentication, asset access and FCM registration separately.

No claim of complete security review or backend certification is made. Private reporting must be enabled by the repository owner in GitHub settings; this file does not enable it automatically.
