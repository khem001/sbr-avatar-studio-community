# Textured SBR SVG model
1. Export the SVG template in Models. Retain its 260 x 330 viewBox and named groups. Use an SVG editor to replace artwork within each group with transparent PNG layers.
2. Embed PNG as an image data URI, never a file path or web URL. Example structure:
```xml
<g id="eyeL"><image x="-17" y="-12" width="34" height="24" href="data:image/png;base64,REPLACE_WITH_ACTUAL_PNG_BASE64"/></g>
```
3. The head group uses the template coordinates; eye groups are local around (0,0), positioned by the renderer. Mouth group should contain an open mouth centered at (130,148). Optional arms/forearms/hands must follow template pivots and local coordinates; optional sideHair follows head movement. Preserve the original group hierarchy.
4. Import the file, select it, preview in Studio, test expressions and restart the overlay. Use backup model to export the saved copy.
Limits: 5 MiB SVG, 32 static PNGs, 2048 x 2048 each, 2 MiB PNG each, 8 million total pixels and 3 MiB total decoded PNG bytes. Export stripped SVG without editor-specific attributes, external references, animation, compressed metadata or scripts. This format transforms layers and does not automatically rig a single illustration.
Physical-device checklist: import vector and PNG-layer models, verify transparency, blink and mouth movement, backup/reimport, reject invalid images, rotate screen, share entire screen in Discord and confirm recipient sees overlay. 
