import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch
import tempfile

spec = importlib.util.spec_from_file_location("score", Path(__file__).with_name("score-asr.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class ScoreTests(unittest.TestCase):
    def test_russian_normalization(self):
        self.assertEqual("привет ёлка 42", m.normalize("ПРИВЕТ, Е\u0308лка! 42"))
        self.assertEqual(0, m.score("Привет!", "привет")["wer"]["edit_errors"])
        self.assertEqual(1, m.score("ёлка", "елка")["cer"]["edit_errors"])
    def test_substitute_insert_delete(self):
        self.assertEqual(1, m.score("один два", "один три")["wer"]["edit_errors"])
        self.assertEqual(1, m.score("один два", "один")["wer"]["edit_errors"])
        self.assertEqual(1, m.score("один", "один два")["wer"]["edit_errors"])
    def test_cer_excludes_spaces(self):
        s = m.score("а б", "аб")
        self.assertEqual(0, s["cer"]["edit_errors"])
        self.assertEqual(2, s["wer"]["edit_errors"])
    def test_empty_reference_rate_undefined(self):
        s = m.score("", "тест")
        self.assertIsNone(s["wer"]["rate"])
        self.assertEqual(4, s["cer"]["edit_errors"])
        self.assertIsNone(m.score("", "")["cer"]["rate"])
    def test_wer_can_exceed_one(self):
        self.assertEqual(2.0, m.score("а", "б в")["wer"]["rate"])
    def test_exact_common_edges_and_budget(self):
        self.assertEqual(3, m.distance("kitten", "sitting"))
        with patch.object(m, "MAX_CELLS", 4):
            self.assertEqual(1, m.distance("abcXdef", "abcYdef"))
            with self.assertRaises(ValueError):
                m.distance("abc", "xyz")
    def test_input_limit_and_bom(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d)/"text.txt"
            p.write_bytes(b"\xef\xbb\xbfabc")
            self.assertEqual("abc", m.read_text(p))
            with patch.object(m, "MAX_BYTES", 2):
                with self.assertRaises(ValueError):
                    m.read_text(p)
    def test_output_contains_no_private_text(self):
        self.assertNotIn("секрет", str(m.score("секрет", "другой")))

if __name__ == "__main__":
    unittest.main()
