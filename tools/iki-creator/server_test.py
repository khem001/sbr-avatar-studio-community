import unittest
from server import role, prepare_layers, inference_command
from pathlib import Path
from tempfile import TemporaryDirectory
from PIL import Image
from psd_tools import PSDImage
import base64, io
class Roles(unittest.TestCase):
    def test_verified_labels(self):
        for source,expected in [("eyewhite-l","eye_L"),("eyewhite-r","eye_R"),("irides-l","iris_L"),("eyelash-r","lash_R"),("eyebrow-l","brow_L"),("front hair","hair_front"),("topwear","extra_body_topwear"),("neck","extra_body_neck"),("eyewear","extra_head_eyewear"),("ears-l","extra_ear_ears_L")]:
            self.assertEqual(role(source),expected)
    def test_fail_closed(self):
        for source in ["eyewhite","wings","undefined"]:
            with self.assertRaises(ValueError):role(source)
    def test_additional_aliases_and_lip_sets(self):
        for source,expected in [("Front   Hair","hair_front"),("hairfront","hair_front"),("eye white L","eye_L"),("irisR","iris_R")]:
            self.assertEqual(role(source),expected)
        with TemporaryDirectory() as tmp:
            p=Path(tmp)/"lips.psd"
            psd=PSDImage.new(mode="RGBA",size=(128,128),depth=8)
            for name,x,y,w,h in [("face",30,20,68,70),("eyewhite-r",38,45,16,10),("eyewhite-l",74,45,16,10),("mouth_inner",56,70,16,8),("lip_lower",56,74,16,4),("lip_upper",56,70,16,4)]:
                psd.create_pixel_layer(Image.new("RGBA",(w,h),(200,100,60,255)),name=name,top=y,left=x,opacity=255)
            psd.save(p)
            self.assertIn("mouth_inner.png",{l["name"] for l in prepare_layers(p)["layers"]})
            psd.create_pixel_layer(Image.new("RGBA",(16,8),(200,100,60,255)),name="mouth",top=70,left=56,opacity=255)
            psd.save(p)
            with self.assertRaisesRegex(ValueError,"mixed lip set"):prepare_layers(p)
    def test_gpu_profiles(self):
        for profile,script in [("slow","inference_psd_quantized.py"),("blockswap","inference_psd_blockswap.py"),("balanced","inference_psd.py")]:
            cmd,timeout=inference_command(Path("/repo"),"python",Path("in.png"),Path("out"),profile)
            self.assertTrue(cmd[1].endswith(script))
            self.assertIn("--tblr_split",cmd)
            self.assertGreaterEqual(timeout,1800)
            if profile=="slow":self.assertIn("nf4",cmd)
        with self.assertRaises(ValueError):inference_command(Path("/repo"),"python",Path("in"),Path("out"),"unknown")
    def test_actual_psd_roundtrip(self):
        with TemporaryDirectory() as tmp:
            p=Path(tmp)/"parts.psd"
            psd=PSDImage.new(mode="RGBA",size=(128,128),depth=8)
            for name,x,y,w,h in [("neck",54,88,20,20),("face",30,20,68,70),("eyewhite-r",38,45,16,10),("eyewhite-l",74,45,16,10),("mouth",56,70,16,8),("headwear",40,10,48,12),("beard",50,76,28,12),("topwear",30,96,68,28)]:
                psd.create_pixel_layer(Image.new("RGBA",(w,h),(200,100,60,255)),name=name,top=y,left=x,opacity=255)
            psd.save(p)
            result=prepare_layers(p)
            images={x["name"]:Image.open(io.BytesIO(base64.b64decode(x["png"]))) for x in result["layers"]}
            self.assertEqual(set(images),{"body.png","face.png","eye_R.png","eye_L.png","mouth.png","extra_head_headwear.png","extra_face_beard.png","extra_body_topwear.png"})
            self.assertEqual(images["body.png"].getchannel("A").getbbox(),(54,88,74,108))
            self.assertEqual(images["face.png"].getchannel("A").getbbox(),(30,20,98,90))
            self.assertEqual(images["extra_head_headwear.png"].getchannel("A").getbbox(),(40,10,88,22))
            self.assertEqual(images["extra_body_topwear.png"].getchannel("A").getbbox(),(30,96,98,124))
            self.assertEqual(images["eye_L.png"].size,(128,128))
            self.assertEqual(images["eye_L.png"].getchannel("A").getbbox(),(74,45,90,55))
if __name__=="__main__":unittest.main()
