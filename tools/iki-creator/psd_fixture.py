"""Synthetic artwork using the same psd-tools writer as See-through; not AI output."""
import sys
from pathlib import Path
from PIL import Image
from psd_tools import PSDImage
out=Path(sys.argv[1])
psd=PSDImage.new(mode="RGBA",size=(128,128),depth=8)
for name,x,y,w,h in [("neck",54,88,20,20),("face",30,20,68,70),("eyewhite-r",38,45,16,10),("eyewhite-l",74,45,16,10),("mouth",56,70,16,8)]:
    # psd-tools 1.14.2 writes a separate user mask from RGBA alpha.
    psd.create_pixel_layer(Image.new("RGBA",(w,h),(200,100,60,128 if name=="mouth" else 255)),name=name,top=y,left=x,opacity=255)
psd.save(out)
