import base64
import binascii
import io
import time
import wave
from typing import Literal

import numpy as np
import sounddevice
from fastapi import FastAPI, HTTPException, Response
from pydantic import BaseModel, Field, model_validator

from . import asr, scorer
from .normalizer import morae, normalize
from .recorder import Recorder
from .tts import VoiceMissing, speak

app = FastAPI()
recorder = Recorder()
Language = Literal["ja", "en"]


class Evaluation(BaseModel):
    audio_wav_b64: str = Field(max_length=1_100_000)
    language: Language
    mode: Literal["word", "sentence"] = "word"
    target_id: str = ""
    expected_text: str = Field(min_length=1, max_length=300)
    expected_kana: str = ""
    expected_morae: list[str] = []
    accent_nucleus: int = Field(default=-1, ge=-1)
    expected_contour: list[Literal["L", "H"]] = []
    accepted_aliases: list[str] = []
    carrier_phrases: list[str] = []
    strictness: Literal["lenient", "balanced", "strict", "master"] = "balanced"
    phoneme_threshold: float | None = Field(default=None, ge=0, le=1)
    pitch_weight: float | None = Field(default=None, ge=0, le=1)
    stress_syllables: list[str] = []
    primary_stress_index: int | None = Field(default=None, ge=0)

    @model_validator(mode="after")
    def check_target(self):
        if self.language == "ja":
            units = morae(normalize(self.expected_kana or self.expected_text))
            if not units or (self.expected_morae and self.expected_morae != units):
                raise ValueError("Expected morae must match the target reading")
            if self.accent_nucleus > len(units) or (self.expected_contour and len(self.expected_contour) != len(units)):
                raise ValueError("Invalid target contour or nucleus")
        if self.primary_stress_index is not None and self.primary_stress_index >= len(self.stress_syllables):
            raise ValueError("Stress index exceeds number of syllables")
        return self


class Synthesis(BaseModel):
    language: Language
    text: str = Field(min_length=1, max_length=300)
    rate: int = Field(default=175, ge=60, le=450)


def read_wav(payload):
    try:
        data = base64.b64decode(payload, validate=True)
        with wave.open(io.BytesIO(data)) as src:
            if (src.getnchannels(), src.getsampwidth(), src.getframerate()) != (1, 2, 16000):
                raise ValueError
            frames = src.getnframes()
            if not 0 < frames <= 400000:
                raise ValueError
            pcm = src.readframes(frames)
            if len(pcm) != 2 * frames:
                raise ValueError
        return np.frombuffer(pcm, "<i2").astype(np.float32) / 32768
    except (binascii.Error, ValueError, EOFError, wave.Error) as exc:
        raise HTTPException(422, "Expected a 16 kHz mono PCM16 WAV of at most 25 seconds") from exc


@app.get("/health")
def health():
    ready = all((asr.MODEL / name).is_file() for name in ("model.int8.onnx", "tokens.txt"))
    return dict(ok=ready, version="0.1.0", asr_backend="sherpa-onnx", pitch_backend="praat-parselmouth",
                models_ready=ready, languages=["ja", "en"])


@app.post("/evaluate")
def evaluate(request: Evaluation):
    start = time.monotonic()
    samples = read_wav(request.audio_wav_b64)
    if not health()["models_ready"]:
        raise HTTPException(503, "Local ASR model is missing")
    raw = asr.transcribe_all(samples, request.language)
    result = scorer.evaluate(request, samples, raw)
    result["latency_ms"] = round((time.monotonic() - start) * 1000)
    return result


class Readings(BaseModel):
    texts: list[str] = Field(max_length=2000)


@app.post("/readings")
def readings(request: Readings):
    from . import normalizer, pitch
    result = []
    for text in request.texts:
        try:
            item = normalizer.reading(text[:100])
        except Exception:
            item = {"text": text, "kana": "", "morae": [], "accent_nucleus": -1}
        nucleus = item["accent_nucleus"]
        item["contour"] = pitch.contour(len(item["morae"]), nucleus) if nucleus >= 0 and item["morae"] else []
        result.append(item)
    return {"readings": result}


@app.post("/tts")
def tts(request: Synthesis):
    try:
        audio = speak(request.text, request.language, request.rate)
    except VoiceMissing as exc:
        raise HTTPException(status_code=501, detail=str(exc))
    return Response(audio, media_type="audio/wav")


@app.post("/record/start")
def record_start():
    try:
        recorder.start()
    except sounddevice.PortAudioError as exc:
        raise HTTPException(503, f"Microphone unavailable: {exc}") from exc
    except ValueError as exc:
        raise HTTPException(409, str(exc)) from exc
    return {"recording": True}


@app.post("/record/stop")
def record_stop():
    try:
        data, duration = recorder.stop()
    except ValueError as exc:
        raise HTTPException(409, str(exc)) from exc
    return dict(audio_wav_b64=base64.b64encode(data).decode(), duration_ms=duration)


if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="127.0.0.1", port=28765)
