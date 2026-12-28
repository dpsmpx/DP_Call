#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Offline, synthetic-only comparison. Never reads contacts, calls or a microphone."""
import argparse
import hashlib
import json
import statistics
import subprocess
from pathlib import Path

import numpy as np
from pystoi import stoi
from scipy import signal
from scipy.io import wavfile

from engines import BLOCK, RATE, load_engines, pcm


def rms(x):
    return np.sqrt(np.mean(np.square(x, dtype=np.float64)))


def db(ratio):
    return 20 * np.log10(max(1e-8, ratio))


def speech(voice):
    def say(english, russian):
        if voice == 'ru':
            wav = subprocess.run(['espeak-ng', '-v', 'ru', '-s', '150', '--stdout', russian],
                                 stdout=subprocess.PIPE, check=True, timeout=30).stdout
            source = ['-i', 'pipe:0']
        else:
            wav = None
            source = ['-f', 'lavfi', '-i', f'flite=text={english}:voice={voice}']
        result = subprocess.run([
            'ffmpeg', '-v', 'error', *source, '-ar', str(RATE), '-ac', '1', '-f', 's16le', '-',
        ], input=wav, stdout=subprocess.PIPE, check=True, timeout=30)
        return np.frombuffer(result.stdout, '<i2').astype(np.float32) / 32768

    pause = np.zeros(3 * RATE // 4, np.float32)
    clean = np.concatenate((pause, say('Do not call before seven', 'Не звони раньше семи.'),
                            pause, say('Room number twenty five', 'Номер комнаты двадцать пять.'), pause))
    clean = np.pad(clean, (0, -len(clean) % BLOCK))
    return clean * (0.50 / np.max(np.abs(clean)))


def regions(clean):
    frames = clean.reshape(-1, BLOCK)
    power = np.mean(frames ** 2, axis=1)
    active = power > np.max(power) * 1e-4
    # Keep quiet syllables in speech. Exclude 150 ms around words from background.
    pauses = ~signal.convolve(active.astype(int), np.ones(31, int), mode='same').astype(bool)
    pauses[:25] = False
    pauses[-15:] = False
    if not active.any() or not pauses.any():
        raise ValueError('Need both voice and pauses')
    return np.repeat(active, BLOCK), np.repeat(pauses, BLOCK)


def mix(clean, active, scenario, seed):
    if scenario == 'quiet':
        return clean.copy()
    rng = np.random.default_rng(seed)
    t = np.arange(len(clean)) / RATE
    noise = rng.normal(size=len(t))
    if scenario == 'fan':
        noise = signal.sosfilt(signal.butter(2, 900, fs=RATE, output='sos'), noise)
        noise += 0.18 * np.sin(2 * np.pi * 120 * t)
        snr = 5
    elif scenario == 'typing':
        burst = np.exp(-np.arange(960) / 160)
        for start in rng.integers(0, len(t) - len(burst), size=int(6 * len(t) / RATE)):
            noise[start:start + len(burst)] *= 1 + 8 * burst
        snr = 0
    else:
        raise ValueError(scenario)
    noise *= rms(clean[active]) / (rms(noise[active]) * 10 ** (snr / 20))
    return (clean + noise).astype(np.float32)


def si_sdr(clean, out):
    ref = clean.astype(np.float64) - np.mean(clean, dtype=np.float64)
    estimate = out.astype(np.float64) - np.mean(out, dtype=np.float64)
    wanted = ref * (np.dot(estimate, ref) / np.dot(ref, ref))
    return db(rms(wanted) / max(1e-12, rms(estimate - wanted)))


def weakest_window(ref, aligned):
    """Worst 100 ms RMS change where reference RMS is within 25 dB of its peak window."""
    size = RATE // 10
    n = len(ref) // size * size
    def energy(x):
        return np.mean(np.square(x[:n].reshape(-1, size), dtype=np.float64), axis=1)
    original, output = energy(ref), energy(aligned)
    valid = original >= np.max(original) * 10 ** -2.5
    ratio = np.full_like(original, np.inf)
    np.divide(output, original, out=ratio, where=valid)
    i = int(np.argmin(ratio))
    return {'start_ms': i * 100, 'change_db': round(db(np.sqrt(ratio[i])), 2)}


def score(clean, noisy, out):
    for x in (clean, noisy, out):
        if x.shape != clean.shape or x.ndim != 1 or len(x) % BLOCK or not np.isfinite(x).all():
            raise ValueError('Invalid audio shape, duration or values')
    active, pauses = regions(clean)
    cap = RATE // 10
    corr = signal.correlate(out.astype(float), clean.astype(float), method='fft')
    peak = int(np.argmax(corr)) - len(clean) + 1
    if not 0 <= peak < cap or rms(out) < 1e-8:
        raise ValueError('Missing or unaligned speech')
    # Fixed evaluation window for every engine, including the unprocessed input.
    aligned = out[peak:len(out) - cap + peak]
    ref, source = clean[:-cap], noisy[:-cap]
    a, p = active[:-cap], pauses[:-cap]
    estimate = aligned[a]
    if rms(estimate) < 1e-8:
        raise ValueError('No speech in active region')
    sdr = si_sdr(ref[a], estimate)
    quiet = np.array_equal(noisy, clean)
    intelligibility = float(stoi(ref, aligned, RATE))
    return {
        'stoi': round(intelligibility, 4),
        'stoi_delta': None if quiet else round(intelligibility - stoi(ref, source, RATE), 4),
        'lag_ms': 1000 * peak / RATE,
        'speech_si_sdr_db': round(sdr, 2),
        'speech_delta_db': None if quiet else round(sdr - si_sdr(ref[a], source[a]), 2),
        'speech_gain_db': round(db(rms(estimate) / rms(ref[a])), 2),
        'pause_reduction_db': None if quiet else round(db(rms(source[p]) / max(rms(aligned[p]), 1e-8)), 2),
        'weakest_clean_window': weakest_window(ref, aligned) if quiet else None,
        'overload_samples': int(np.sum(np.abs(out) >= 1)),
    }


def compare(work, repeat, listen):
    engines = load_engines(work)
    results = []
    for index, voice in enumerate(('slt', 'rms', 'ru')):
        reference = speech(voice)
        active, _ = regions(reference)
        for scenario in ('quiet', 'fan', 'typing'):
            x = mix(reference, active, scenario, 155 + index)
            # Same PCM16 input for every engine, including the 16 kHz path.
            scale = min(1., 0.8 / np.max(np.abs(x)))
            clean = pcm(reference * scale).astype(np.float32) / 32768
            noisy = pcm(x * scale).astype(np.float32) / 32768
            prefix = f'{voice}-{scenario}'
            if listen:
                wavfile.write(listen / f'{prefix}-input.wav', RATE, pcm(noisy))
            for name, engine in engines.items():
                timings = []
                first = None
                for _ in range(repeat):
                    out, seconds = engine(noisy)
                    if seconds <= 0 or not np.isfinite(seconds):
                        raise ValueError('Invalid engine time')
                    timings.append(seconds * RATE / len(noisy))
                    if out.shape != noisy.shape or not np.isfinite(out).all():
                        raise ValueError(f'{name} produced invalid audio')
                    if first is None:
                        first = out
                    elif not np.allclose(out, first, atol=1e-5, rtol=0):
                        raise ValueError(f'{name} did not reset its state')
                row = dict(engine=name, voice=voice, scene=scenario,
                           input_sha256=hashlib.sha256(pcm(noisy).tobytes()).hexdigest(),
                           output_sha256=hashlib.sha256(pcm(first).tobytes()).hexdigest(),
                           duration_ms=len(noisy) * 1000 // RATE,
                           rtf=round(statistics.median(timings), 5), **score(clean, noisy, first))
                results.append(row)
                print(prefix, name, row['lag_ms'], row['speech_delta_db'],
                      row['pause_reduction_db'], row['rtf'], flush=True)
                if listen:
                    wavfile.write(listen / f'{prefix}-{name}.wav', RATE, pcm(first))
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('work', type=Path, help='directory prepared by prepare.sh')
    parser.add_argument('--repeat', type=int, default=3, choices=range(1, 11))
    parser.add_argument('--listen', action='store_true', help='save generated WAVs locally')
    args = parser.parse_args()
    work = args.work.resolve(strict=True)
    listen = work / 'listen' if args.listen else None
    if listen:
        listen.mkdir(exist_ok=True)
    rows = compare(work, args.repeat, listen)
    report = {'rate': RATE, 'repeats': args.repeat, 'cases': rows}
    (work / 'results.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n')


if __name__ == '__main__':
    main()
