# SPDX-License-Identifier: GPL-3.0-only
"""Host adapters. One independent, untrimmed stream per invocation."""
import ctypes
import math
import re
import subprocess
import tempfile
import time
from pathlib import Path

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly

RATE = 16000
BLOCK = RATE // 100


def pcm(samples):
    return np.clip(np.rint(samples * 32768), -32768, 32767).astype('<i2')


def native_adapter(lib, *symbols, factor=3):
    stages = []
    vector = np.ctypeslib.ndpointer(np.float32, ndim=1, flags='C_CONTIGUOUS')
    for symbol in symbols:
        fn = getattr(lib, symbol)
        fn.argtypes = [vector, vector, ctypes.c_size_t]
        fn.restype = ctypes.c_int
        stages.append(fn)

    def run(x):
        source = resample_poly(x, factor, 1).astype(np.float32) if factor != 1 else x
        started = time.perf_counter()
        for fn in stages:
            out = np.empty_like(source)
            status = fn(source, out, len(source))
            if status:
                raise RuntimeError(f'{fn.__name__} failed with {status}')
            source = out
        elapsed = time.perf_counter() - started
        return (resample_poly(source, 1, factor) if factor != 1 else source), elapsed

    return run


def gtcrn_stream(x, infer):
    """Causal overlap-add. Bridge 160 sample callbacks and 256 sample hops."""
    hop = 256
    reserve = hop - math.gcd(hop, BLOCK)
    window = np.sqrt(np.hanning(2 * hop + 1)[:-1]).astype(np.float32)
    previous = np.zeros(hop, np.float32)
    tail = np.zeros_like(previous)
    # The output FIFO starts with the maximum deficit at any callback boundary.
    fifo = np.zeros(len(x) + reserve, np.float32)
    written = reserve
    consumed = 0
    for end in range(BLOCK, len(x) + 1, BLOCK):
        while consumed + hop <= end:
            current = x[consumed:consumed + hop]
            spectrum = np.fft.rfft(np.concatenate((previous, current)) * window)
            enhanced = np.fft.irfft(infer(spectrum)) * window
            fifo[written:written + hop] = enhanced[:hop] + tail
            previous = current
            tail = enhanced[hop:]
            consumed += hop
            written += hop
        if written < end:
            raise RuntimeError('GTCRN output underrun')
    return fifo[:len(x)]


def gtcrn_adapter(path):
    import onnxruntime as rt
    options = rt.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    session = rt.InferenceSession(str(path), options, providers=['CPUExecutionProvider'])

    def run(x):
        state = {i.name: np.zeros(i.shape, np.float32) for i in session.get_inputs()[1:]}

        def infer(spectrum):
            mix = np.stack((spectrum.real, spectrum.imag), axis=-1).astype(np.float32)
            outputs = session.run(None, dict(state, mix=mix[None, :, None, :]))
            for name, value in zip(state, outputs[1:], strict=True):
                state[name] = value
            y = outputs[0][0, :, 0, :]
            return y[:, 0] + 1j * y[:, 1]

        started = time.perf_counter()
        out = gtcrn_stream(x, infer)
        return out, time.perf_counter() - started

    return run


def deepfilter_adapter(executable, work):
    def run(x):
        with tempfile.TemporaryDirectory(dir=work) as folder:
            source = Path(folder) / 'test.wav'
            target = Path(folder) / 'out'
            wavfile.write(source, 48000, pcm(resample_poly(x, 3, 1)))
            # Leave delay compensation disabled. Use only the bundled DFN3 model.
            result = subprocess.run([executable, '-v', '-o', target, source], check=True,
                                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                    text=True, timeout=90)
            timing = re.search(r'RTF: ([0-9.]+)', result.stdout)
            if 'model type deepfilternet3 lookahead 2' not in result.stdout or not timing:
                raise RuntimeError('Unexpected DeepFilterNet model or CLI output')
            sr, out = wavfile.read(target / source.name)
            if sr != 48000 or out.dtype != np.int16 or out.ndim != 1:
                raise ValueError('Expected 48 kHz mono PCM16')
            return resample_poly(out.astype(np.float32) / 32768, 1, 3), float(timing[1]) * len(x) / RATE
    return run


def load_engines(work):
    lib = ctypes.CDLL(str(work / 'filters.so'))
    return {
        'WebRTC16': native_adapter(lib, 'webrtc_ns16', factor=1),
        'WebRTC48': native_adapter(lib, 'webrtc_ns'),
        'RNNoise': native_adapter(lib, 'rnnoise_ns'),
        'WebRTC48-RNNoise': native_adapter(lib, 'webrtc_ns', 'rnnoise_ns'),
        'GTCRN': gtcrn_adapter(work / 'gtcrn.onnx'),
        'DeepFilterNet3': deepfilter_adapter(work / 'deep-filter', work),
    }
