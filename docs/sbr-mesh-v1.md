# SBR Mesh v1 format
Data-only UTF-8 JSON: {"version":1,"layers":[{"kind":"body","x":48,"y":169,"w":164,"h":161,"png":"data:image/png;base64,..."}]}.
Each layer requires its own transparent PNG. List order is back to front. Required kinds: body, face, eyeL, eyeR, mouth. Optional: hairBack, neck, irisL, irisR, browL, browR, hairFront, accessory.
Rectangles lie inside 260 × 330 logical stage. Eye and iris centers should coincide vertically; mouth texture is open and scales vertically. Head pivot is (130,155). Body pivot (130,285). Each layer subdivides into 4x4 cells. No external links, scripts, custom shaders, custom topology or hand rig yet. Limits: 24 layers, 2048 px per texture side, 2 MB per PNG, 8 million decoded pixels and 3 MB compressed PNG bytes combined, 4 MB JSON. User declaration and saved SHA-256 required.
Technical test character uses generated local canvas textures. This is not the final illustration. GPU/Android compatibility requires physical-device verification.
