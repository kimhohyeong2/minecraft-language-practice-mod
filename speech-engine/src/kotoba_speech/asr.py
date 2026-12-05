from functools import lru_cache
from pathlib import Path
from threading import Lock

import numpy as np
import sherpa_onnx

ROOT = Path(__file__).resolve().parents[2]
MODEL = ROOT / "models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
_lock = Lock()


@lru_cache(maxsize=2)
def recognizer(language):
    return sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(MODEL / "model.int8.onnx"), tokens=str(MODEL / "tokens.txt"),
        language=language, use_itn=False, num_threads=3,
    )


# Silence padding (samples before, after) per decoding pass. SenseVoice is unstable on very short
# words (パン -> バ, ベッド -> レッド); decoding the same audio with different context gives a small
# N-best list that the scorer matches against the expected target and aliases.
PADDINGS = [(2400, 4800), (0, 0), (8000, 8000), (16000, 16000), (4800, 12000), (12000, 12000), (4000, 4000)]
SHORT_SECONDS = 3.0


def _decode(model, samples, padding):
    stream = model.create_stream()
    stream.accept_waveform(16000, np.pad(samples, padding))
    model.decode_stream(stream)
    return stream.result.text.strip()


def transcribe_all(samples, language):
    """Distinct hypotheses, primary decoding first. Longer audio gets a single pass."""
    if not len(samples) or np.max(np.abs(samples)) < 0.001:
        return [""]
    paddings = PADDINGS if len(samples) <= SHORT_SECONDS * 16000 else PADDINGS[:1]
    with _lock:
        model = recognizer(language)
        texts = [_decode(model, samples, padding) for padding in paddings]
    return list(dict.fromkeys(texts))


def transcribe(samples, language):
    return transcribe_all(samples, language)[0]
