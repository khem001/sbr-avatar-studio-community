import unittest
from server import role, prepare_layers
from pathlib import Path
from tempfile import TemporaryDirectory
from PIL import Image
from psd_tools import PSDImage
import base64, io
class Roles(unittest.TestCase):
    def test_verified_labels(self):
        for source,expected in [("eyewhite-l","eye_L"),("eyewhite-r","eye_R"),("irides-l","iris_L"),("eyelash-r","lash_R"),("eyebrow-l","brow_L"),("front hair","hair_front"),("topwear","body"),("neck","face")]:
            self.assertEqual(role(source),expected)
    def test_fail_closed(self):
        for source in ["eyewhite","eyewear","wings","undefined"]:
            with self.assertRaises(ValueError):role(source)
    def test_actual_psd_roundtrip(self):
        with TemporaryDirectory() as tmp:
            p=Path(tmp)/"parts.psd"
            psd=PSDImage.new(mode="RGBA",size=(128,128),depth=8)
            for name,x,y,w,h in [("face",30,20,68,70),("eyewhite-r",38,45,16,10),("eyewhite-l",74,45,16,10),("mouth",56,70,16,8)]:
                psd.create_pixel_layer(Image.new("RGBA",(w,h),(200,100,60,255)),name=name,top=y,left=x,opacity=255)
            psd.save(p)
            result=prepare_layers(p)
            images={x["name"]:Image.open(io.BytesIO(base64.b64decode(x["png"]))) for x in result["layers"]}
            self.assertEqual(set(images),{"face.png","eye_R.png","eye_L.png","mouth.png"})
            self.assertEqual(images["eye_L.png"].size,(128,128))
            self.assertEqual(images["eye_L.png"].getchannel("A").getbbox(),(74,45,90,55))
if __name__=="__main__":unittest.main()
