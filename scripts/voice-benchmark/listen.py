#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Build a self-contained listening page using only the verified Russian test fixtures."""
import argparse
import base64
import hashlib
import io
import json
import wave
from pathlib import Path

ENGINES = ('input', 'WebRTC16', 'WebRTC48', 'RNNoise', 'WebRTC48-RNNoise', 'GTCRN', 'DeepFilterNet3')
SCENES = ('fan', 'typing', 'quiet')


def encode(path, digest, duration):
    with wave.open(str(path), 'rb') as wav:
        if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth(), wav.getnframes()) != (
                16000, 1, 2, duration * 16):
            raise ValueError(f'Unexpected PCM format in {path.name}')
        pcm = wav.readframes(wav.getnframes())
    if hashlib.sha256(pcm).hexdigest() != digest:
        raise ValueError(f'Mismatched fixture {path.name}')
    # Rebuild a minimal WAV so that extra chunks are never embedded.
    buf = io.BytesIO()
    with wave.open(buf, 'wb') as wav:
        wav.setparams((1, 2, 16000, 0, 'NONE', ''))
        wav.writeframes(pcm)
    return 'data:audio/wav;base64,' + base64.b64encode(buf.getvalue()).decode('ascii')


def collect(work):
    rows = json.loads((work / 'results.json').read_text())['cases']
    data = {}
    for scene in SCENES:
        tested = [r for r in rows if r['voice'] == 'ru' and r['scene'] == scene]
        if (sorted(x['engine'] for x in tested) != sorted(ENGINES[1:]) or
                len({(x['duration_ms'], x['input_sha256']) for x in tested}) != 1):
            raise ValueError('Missing, duplicate or unpaired results')
        data[scene] = []
        for engine in ENGINES:
            row = tested[0] if engine == 'input' else next(x for x in tested if x['engine'] == engine)
            digest = row['input_sha256' if engine == 'input' else 'output_sha256']
            wav = encode(work / 'listen' / f'ru-{scene}-{engine}.wav', digest, row['duration_ms'])
            data[scene].append([wav, 0 if engine == 'input' else float(row['lag_ms'])])
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('work', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    template = Path(__file__).with_name('listen.html').read_text()
    payload = json.dumps(collect(args.work), allow_nan=False)
    args.output.write_text(template.replace('/*SAMPLES*/null', payload), encoding='utf-8')


if __name__ == '__main__':
    main()
