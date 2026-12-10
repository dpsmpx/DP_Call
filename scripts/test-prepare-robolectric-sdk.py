import importlib.util
import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile
spec=importlib.util.spec_from_file_location("prepare",Path(__file__).with_name("prepare-robolectric-sdk.py"))
m=importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class CacheTests(unittest.TestCase):
    def make(self,root,version,activity=True):
        temp=root/"fixture.jar"
        with zipfile.ZipFile(temp,"w") as z:
            z.writestr("android/app/Activity.class" if activity else "wrong",b"fixture")
        digest=hashlib.sha1(temp.read_bytes()).hexdigest()
        path=root/version/digest/f"android-all-instrumented-{version}.jar"
        path.parent.mkdir(parents=True,exist_ok=True)
        temp.rename(path)
        return path
    def test_exact_versions(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);target=root/"out"
            for v in m.VERSIONS:self.make(root,v)
            m.prepare(root,target)
            self.assertEqual(len(list(target.glob("*.jar"))),2)
    def test_corrupt_missing_and_wrong_layout(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            with self.assertRaises(ValueError):m.prepare(root,root/"out")
            path=self.make(root,m.VERSIONS[0]);path.write_bytes(b"corrupt")
            with self.assertRaises(ValueError):m.locate(root,m.VERSIONS[0])
            self.make(root,m.VERSIONS[1],False)
            with self.assertRaises(ValueError):m.locate(root,m.VERSIONS[1])

if __name__=="__main__":unittest.main()
