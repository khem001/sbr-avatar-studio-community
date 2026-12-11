"""Temporary test data only; never included in Android assets or voice packs."""
import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path
from prepare import extract, verify_file

class ExtractTests(unittest.TestCase):
    def test_exact_member_and_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive, dest = root / "input.zip", root / "out.pth"
            data = b"x" * 100
            sha = hashlib.sha256(data).hexdigest()
            with zipfile.ZipFile(archive, "w") as z:
                z.writestr("folder/model.pth", data)
                z.writestr("../unwanted.txt", b"not extracted")
            with self.assertRaises(ValueError):
                extract(archive, "folder/model.pth", dest, "0" * 64)
            self.assertFalse(dest.exists())
            extract(archive, "folder/model.pth", dest, sha)
            self.assertEqual(dest.read_bytes(), data)
            self.assertEqual(sorted(p.name for p in root.iterdir()), ["input.zip", "out.pth"])
            with self.assertRaises(FileExistsError):
                extract(archive, "folder/model.pth", dest, sha)
            verify_file(dest)
    def test_missing_and_small_members(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive, dest = root / "input.zip", root / "out.pth"
            with zipfile.ZipFile(archive, "w") as z:
                z.writestr("tiny.pth", b"x")
            for member in ("tiny.pth", "missing.pth"):
                with self.assertRaises(ValueError):
                    extract(archive, member, dest, "0"*64)
            self.assertFalse(dest.exists())

if __name__ == "__main__":
    unittest.main()
