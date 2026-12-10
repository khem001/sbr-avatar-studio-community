# Draft preview (4.9.5-rc.2)

Read-only draft.preview and draft.preview_suite use the existing validated draft renderer path. No dummy layers. Geometry, image, mask, parameter, resource and version constraints remain enforced. Final publish/export validation, full-model readiness and Creator Plan remain unchanged. The existing WebGL draft geometry budget is enabled only for the trusted Connect capture origin/path (in addition to the existing large draft preview); other runtime paths and all upper limits stay unchanged.

Connect must remain visible to render; permission, thermal, time and cache limits remain. Fixed local diagnostic categories only; queue wire error, PNG cache binding, Direct GET/PUT, receipt reconciliation, pairing and FCM unchanged. No new endpoint or permission.

Regression coverage: one-layer draft archive preview and suite, revision/hash immutability, denied publish and wrong-revision/permission cache reads (fixture capture adapter); browser WebGL one-layer actual draw and PNG capture. Physical Android and Direct PUT verification remain separate. No Community APK distribution.
