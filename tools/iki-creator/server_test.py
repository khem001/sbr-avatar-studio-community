import unittest
from server import role
class Roles(unittest.TestCase):
    def test_verified_labels(self):
        for source,expected in [("eyewhite-l","eye_L"),("eyewhite-r","eye_R"),("irides-l","iris_L"),("eyelash-r","lash_R"),("eyebrow-l","brow_L"),("front hair","hair_front"),("topwear","body"),("neck","face")]:
            self.assertEqual(role(source),expected)
    def test_fail_closed(self):
        for source in ["eyewhite","eyewear","wings","undefined"]:
            with self.assertRaises(ValueError):role(source)
if __name__=="__main__":unittest.main()
