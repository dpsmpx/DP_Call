#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import tempfile
import unittest

spec=importlib.util.spec_from_file_location("resources",Path(__file__).with_name("verify-string-resources.py"))
resources=importlib.util.module_from_spec(spec);spec.loader.exec_module(resources)

class ResourceTests(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory();self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)
        for directory in ("values","values-ru"):
            (self.root/directory).mkdir()
        self.put("values","strings.xml",'<string name="app" translatable="false">DP</string><string name="one">One</string>')
        self.put("values-ru","strings.xml",'<string name="one">Один</string>')
    def put(self,directory,name,body):
        (self.root/directory/name).write_text("<resources>"+body+"</resources>",encoding="utf-8")
    def test_valid_parity(self):
        self.assertEqual((2,1),resources.validate(self.root))
    def test_duplicate_across_files(self):
        self.put("values","strings_other.xml",'<string name="one">One</string>')
        with self.assertRaises(ValueError):resources.validate(self.root)
    def test_missing_translation(self):
        self.put("values","strings_other.xml",'<string name="two">Two</string>')
        with self.assertRaises(ValueError):resources.validate(self.root)
    def test_extra_translation(self):
        self.put("values-ru","strings_other.xml",'<string name="app">DP</string>')
        with self.assertRaises(ValueError):resources.validate(self.root)
    def test_exact_split_preserves_styled_content(self):
        import shutil
        self.put("values","strings_other.xml",'<string name="two">A <b>B</b> %1$s</string>')
        self.put("values-ru","strings_other.xml",'<string name="two">А <b>Б</b> %1$s</string>')
        baseline=self.root/"baseline";shutil.copytree(self.root/"values",baseline/"values");shutil.copytree(self.root/"values-ru",baseline/"values-ru")
        self.put("values","strings_other.xml",'<string name="two">A <b>B</b> %1$s</string>')
        self.assertEqual((3,2),resources.validate(self.root,baseline))
        self.put("values","strings_other.xml",'<string name="two">A <b>B</b> %2$s</string>')
        with self.assertRaises(ValueError):resources.validate(self.root,baseline)
    def test_wrong_root_or_element(self):
        self.put("values","strings_other.xml",'<item name="one"/>')
        with self.assertRaises(ValueError):resources.validate(self.root)
    def test_unescaped_android_apostrophe(self):
        self.put("values","strings.xml",'<string name="app" translatable="false">DP</string><string name="one">User&apos;s name</string>')
        with self.assertRaisesRegex(ValueError,"unescaped Android apostrophe"):resources.validate(self.root)
    def test_escaped_android_apostrophe(self):
        self.put("values","strings.xml",r'<string name="app" translatable="false">DP</string><string name="one">User\'s name</string>')
        self.assertEqual((2,1),resources.validate(self.root))
    def test_android_double_quoted_text(self):
        self.put("values","strings.xml",'<string name="app" translatable="false">DP</string><string name="one">"User&apos;s name"</string>')
        self.assertEqual((2,1),resources.validate(self.root))
    def test_escaped_backslash_does_not_escape_apostrophe(self):
        self.put("values","strings.xml",r'<string name="app" translatable="false">DP</string><string name="one">User\\&apos;s name</string>')
        with self.assertRaisesRegex(ValueError,"unescaped Android apostrophe"):resources.validate(self.root)
    def test_escaped_quote_does_not_open_quote_scope(self):
        self.put("values","strings.xml",r'<string name="app" translatable="false">DP</string><string name="one">\"User&apos;s name</string>')
        with self.assertRaisesRegex(ValueError,"unescaped Android apostrophe"):resources.validate(self.root)

if __name__=="__main__":unittest.main()
