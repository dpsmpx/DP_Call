# SPDX-License-Identifier: GPL-3.0-only
"""Exercise the streaming Kotlin/JNI path on the M155 synthetic Russian clips."""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile
from pystoi import stoi


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('work', type=Path)
    parser.add_argument('weights', type=Path)
    parser.add_argument('--listen', type=Path)
    parser.add_argument('--sim-pipe', action='store_true', help='check the two-process SIM adapter on Linux')
    args = parser.parse_args()
    if args.listen:
        args.listen.mkdir(parents=True, exist_ok=True)
    inputs = {}
    for scene in ('quiet', 'fan', 'typing'):
        rate, samples = wavfile.read(args.work / 'listen' / f'ru-{scene}-input.wav')
        if rate != 16000 or samples.ndim != 1 or samples.dtype != np.int16:
            raise ValueError(scene)
        inputs[scene] = np.r_[samples[8000:36800], samples[46400:81600]].astype(float)
    cache = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle'))
    stdlib = next((cache / 'caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib').glob(
        '2.0.21/*/kotlin-stdlib-2.0.21.jar'))
    cp = os.pathsep.join(['app/build/tmp/kotlin-classes/debug',
                         'app/build/webrtc-java-patch/original/classes.jar',
                         'archive-core/build/libs/archive-core.jar', str(stdlib)])
    with tempfile.TemporaryDirectory(dir=args.work) as path:
        root = Path(path)
        for scene, original in inputs.items():
            for scale in (1, 2, 3):
                x = signal.resample_poly(original, scale, 1)
                np.clip(x.round(), -32768, 32767).astype('<i2').tofile(root / f'{scene}-{160 * scale}.in')
        if args.sim_pipe:
            subprocess.run(['gcc', '-std=gnu11', '-O2', '-Wall', '-Werror', '-DSIM_PIPE_TEST',
                            'native/sim/test_host_voice.c', '-ldl', '-o', str(root / 'sim-driver')], check=True)
        java = Path(os.environ['JAVA_HOME']) / 'bin'
        subprocess.run([str(java / 'javac'), '-cp', cp, '-d', path,
                        str(Path(__file__).with_name('StreamProbe.java'))], check=True)
        subprocess.run([str(java / 'java'), '-cp', cp + os.pathsep + path, 'StreamProbe',
                        path, str(args.weights)], check=True)
        for scene, original in inputs.items():
            for scale in (1, 2, 3):
                raw = np.fromfile(root / f'{scene}-{160 * scale}.out', '<i2').astype(float)
                out = signal.resample_poly(raw, 1, scale)
                lag = np.argmax(signal.correlate(out, original)) - len(original) + 1
                expected = {1: 340, 2: 330, 3: 320}[scale]
                if abs(lag - expected) > 2:
                    raise ValueError(f'{scene} unexpected delay of {lag} samples')
                adjusted = out[expected:expected + len(original)]
                before = stoi(inputs['quiet'], original, 16000)
                after = stoi(inputs['quiet'], adjusted, 16000)
                print(f'{scene} {16 * scale} kHz, lag={lag / 16:.3f} ms, STOI={before:.4f} -> {after:.4f}')
                if args.listen and scale == 1:
                    for label, audio in [('original', original), ('rnnoise', adjusted)]:
                        wavfile.write(args.listen / f'{scene}-{label}.wav', 16000, audio.astype('<i2'))

        for scene in ('fan', 'typing'):
            original = inputs[scene]
            out = np.fromfile(root / f'{scene}-sim.out', '<i2').astype(float)
            lag = np.argmax(signal.correlate(out, original)) - len(original) + 1
            if abs(lag - 340) > 2:
                raise ValueError(f'{scene} unexpected SIM delay of {lag} samples')
            adjusted = out[340:340 + len(original)]
            before = stoi(inputs['quiet'], original, 16000)
            after = stoi(inputs['quiet'], adjusted, 16000)
            print(f'SIM {scene} 16 kHz, lag={lag / 16:.3f} ms, STOI={before:.4f} -> {after:.4f}')
            if args.listen:
                wavfile.write(args.listen / f'{scene}-sim.wav', 16000, adjusted.astype('<i2'))


if __name__ == '__main__':
    main()
