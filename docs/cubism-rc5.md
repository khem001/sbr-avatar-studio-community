# Cubism RC5: SDK dependency and acceptance
Official source: https://www.live2d.com/en/sdk/download/web/
Core manual: https://docs.live2d.com/en/cubism-sdk-manual/cubism-core/
Release terms: https://www.live2d.com/en/sdk/license/
The user/developer must review and accept the applicable agreements and obtain a legitimate Cubism SDK package. No Core binary is committed, fetched from unofficial mirrors, or included in RC5.
RC5 only checks model archive structure. It does not render, install, run motions or validate proprietary MOC3 internals.
Next integration: select the compatible official SDK/Framework versions; implement transparent WebGL renderer; use a local-only origin; clamp parameter values to actual model minimum/maximum; map head to ParamAngleX/Y/Z, eye closure to ParamEyeLOpen/ParamEyeROpen, gaze to ParamEyeBallX/Y, mouth to ParamMouthOpenY/ParamMouthForm; optional per-model brow and body parameters. Test model unloading and textures, memory and camera lifecycle, and actual Discord recipient screen capture.
Obtain model-specific permission before redistributing each sample; inspect individual sample terms. No need to purchase an API to run local tracking. Commercial publication or use as an expandable application may have separate licensing obligations.
