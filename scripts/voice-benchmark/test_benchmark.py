# SPDX-License-Identifier: GPL-3.0-only
"""Offline checks with synthetic arrays only, no downloaded model needed."""
import base64
import hashlib
import io
import json
import tempfile
import unittest
import wave
from pathlib import Path

import numpy as np

from compare import db, mix, regions, rms, score, si_sdr
from engines import BLOCK, RATE, gtcrn_stream, pcm
from listen import ENGINES, SCENES, encode


class BenchmarkTest(unittest.TestCase):
    def setUp(self):
        self.x = np.random.default_rng(42).normal(0, 0.03, RATE * 3).astype(np.float32)
        self.x[:RATE // 2] = 0
        self.x[-RATE // 2:] = 0
        self.active, self.pauses = regions(self.x)

    def test_exact_input_levels_and_repeatability(self):
        for scene, target in [('fan', 5), ('typing', 0)]:
            noisy = mix(self.x, self.active, scene, 155)
            np.testing.assert_array_equal(noisy, mix(self.x, self.active, scene, 155))
            a = self.active
            self.assertAlmostEqual(target, db(rms(self.x[a]) / rms((noisy - self.x)[a])), places=4)
        self.assertFalse((self.active & self.pauses).any())
        self.assertFalse(self.x[self.pauses].any())

    def test_same_signal_scaled_does_not_improve_speech_score(self):
        noisy = mix(self.x, self.active, 'typing', 77)
        self.assertAlmostEqual(si_sdr(self.x, noisy), si_sdr(self.x, noisy * .25), places=5)
        metrics = score(self.x, noisy, .25 * noisy)
        self.assertEqual(0, metrics['speech_delta_db'])
        self.assertAlmostEqual(metrics['pause_reduction_db'], 12.04, places=2)
        self.assertAlmostEqual(metrics['stoi_delta'], 0, places=3)

    def test_latency_alignment_and_quiet_control(self):
        delayed = np.pad(self.x[:-320], (320, 0))
        result = score(self.x, self.x, delayed)
        self.assertEqual(20, result['lag_ms'])
        self.assertEqual(1, result['stoi'])
        self.assertIsNone(result['speech_delta_db'])
        self.assertIsNone(result['pause_reduction_db'])

    def test_loss_of_short_clean_speech_is_reported_after_alignment(self):
        reduced = self.x.copy()
        reduced[RATE:RATE + RATE // 10] *= .01
        result = score(self.x, self.x, np.pad(reduced[:-480], (480, 0)))
        self.assertEqual({'start_ms': 1000, 'change_db': -40}, result['weakest_clean_window'])

    def test_bad_output_fails_instead_of_winning_on_silence(self):
        for bad in [np.zeros_like(self.x), self.x[:-1], np.full_like(self.x, np.nan),
                    np.roll(self.x, RATE // 5), np.roll(self.x, -100)]:
            with self.assertRaises(ValueError):
                score(self.x, self.x, bad)

    def test_gtcrn_identity_fits_every_callback_boundary(self):
        x = self.x[10000:10000 + BLOCK * 101]
        out = gtcrn_stream(x, lambda spec: spec)
        self.assertEqual(len(x), len(out))
        np.testing.assert_allclose(out[:480], 0, atol=1e-6)
        np.testing.assert_allclose(out[480:], x[:-480], atol=1e-6)

    def test_future_audio_does_not_change_returned_frames(self):
        x = self.x.copy()
        changed = x.copy()
        changed[105 * BLOCK:] *= -1
        infer = lambda spec: spec * (.5 + np.abs(spec))
        np.testing.assert_array_equal(gtcrn_stream(x, infer)[:105 * BLOCK],
                                      gtcrn_stream(changed, infer)[:105 * BLOCK])

    def test_pcm_saturates_instead_of_wrapping(self):
        np.testing.assert_array_equal(pcm(np.array([-2., -1., 0., 1., 2.])),
                                      [-32768, -32768, 0, 32767, 32767])


class ListeningTest(unittest.TestCase):
    def test_only_matching_audio_is_embedded(self):
        with tempfile.TemporaryDirectory(dir=Path.cwd()) as work:
            path = Path(work) / 'probe.wav'
            data = pcm(np.linspace(-.25, .25, BLOCK)).tobytes()
            with wave.open(str(path), 'wb') as wav:
                wav.setparams((1, 2, RATE, 0, 'NONE', ''))
                wav.writeframes(data)
            digest = hashlib.sha256(data).hexdigest()
            with self.assertRaises(ValueError):
                encode(path, 'wrong-digest', 10)
            with self.assertRaises(ValueError):
                encode(path, digest, 20)
            url = encode(path, digest, 10)
            with wave.open(io.BytesIO(base64.b64decode(url.split(',')[1]))) as wav:
                self.assertEqual(data, wav.readframes(BLOCK))

    def test_reference_results_are_paired_and_complete(self):
        root = Path(__file__).resolve().parents[2]
        report = json.loads((root / 'docs/benchmarks/voice-m155.json').read_text())
        self.assertEqual((RATE, 3, 54), (report['rate'], report['repeats'], len(report['cases'])))
        for voice in ('slt', 'rms', 'ru'):
            for scene in SCENES:
                rows = [r for r in report['cases'] if r['voice'] == voice and r['scene'] == scene]
                self.assertCountEqual([r['engine'] for r in rows], ENGINES[1:])
                self.assertEqual(len({(r['input_sha256'], r['duration_ms']) for r in rows}), 1)
                for r in rows:
                    self.assertGreater(r['rtf'], 0)
                    self.assertTrue(0 <= r['lag_ms'] < 100)
                    self.assertTrue(-1 <= r['stoi'] <= 1)
                    self.assertEqual(r['weakest_clean_window'] is not None, scene == 'quiet')
                    self.assertEqual(r['pause_reduction_db'] is None, scene == 'quiet')
                    self.assertRegex(r['output_sha256'], r'^[0-9a-f]{64}$')


if __name__ == '__main__':
    unittest.main()
