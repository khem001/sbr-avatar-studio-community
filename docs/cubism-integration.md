# Cubism integration boundary (not implemented)
Official Android SDK platform reference: https://docs.live2d.com/en/cubism-sdk-manual/platform/
SDK download and terms: https://www.live2d.com/en/sdk/download/native/
Core distribution: https://docs.live2d.com/en/cubism-sdk-manual/cubism-core/
Release license: https://www.live2d.com/en/sdk/license/

Cubism Core is proprietary and must be obtained through the official SDK package with applicable agreements. Do not add unofficial Core downloads or commit SDK binaries until the terms have been reviewed. Keep SVG fallback and isolate the renderer. Candidate implementation: Cubism Native OpenGL ES renderer in a transparent Android surface; verify alpha composition and screen capture on physical devices. Model import must resolve only files within the selected model bundle and reject unsafe paths. 
Proposed tracking mapping (requires checking each model's parameter IDs/ranges):
- head yaw/pitch/roll -> ParamAngleX/Y/Z
- blink L/R -> ParamEyeLOpen/ParamEyeROpen (invert blink score)
- gaze -> ParamEyeBallX/Y
- jaw and smile -> ParamMouthOpenY/ParamMouthForm
- brow and body parameters are optional, use model-specific bounds
- hands require custom parameters and rigging, no universal mapping.
Acceptance: render licensed sample, validate orientation and transparent overlay, compare actual Discord recipient capture, check native cleanup and heat. Do not label SVG files as .moc3 compatibility.
