import base64
import io
import socket
from threading import Thread
from time import monotonic, sleep
import wave

import httpx
import pytest
import uvicorn

from kotoba_speech.server import app


@pytest.fixture(scope="module")
def client():
    # Binding once avoids races with the game or another test process.
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        server = uvicorn.Server(uvicorn.Config(app, log_level="error"))
        thread = Thread(target=server.run, kwargs={"sockets": [sock]}, daemon=True)
        thread.start()
        try:
            deadline = monotonic() + 10
            while not server.started and monotonic() < deadline:
                sleep(.01)
            assert server.started
            with httpx.Client(base_url=f"http://127.0.0.1:{sock.getsockname()[1]}", timeout=60) as http:
                yield http
        finally:
            server.should_exit = True
            thread.join(10)


def test_health_and_invalid_input(client):
    health = client.get("/health").json()
    assert health["models_ready"] and health["languages"] == ["ja", "en"]
    assert client.post("/evaluate", json=dict(audio_wav_b64="x", language="ja", expected_text="雨")).status_code == 422
    assert client.post("/record/stop").status_code == 409


@pytest.mark.parametrize("lang,text,kana,nucleus", [
    ("ja", "りんご", "りんご", 0), ("ja", "つるはし", "つるはし", 3),
    ("ja", "ダイヤモンド", "だいやもんど", 4), ("ja", "木", "き", 1),
    ("ja", "木です", "き", 1), ("en", "apple", "apple", -1),
])
def test_live_tts_asr_pitch(client, lang, text, kana, nucleus):
    speech = client.post("/tts", json=dict(language=lang, text=text, rate=175))
    assert speech.headers["content-type"] == "audio/wav"
    with wave.open(io.BytesIO(speech.content)) as wav:
        assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
    request = dict(language=lang, expected_text=kana, accent_nucleus=nucleus, strictness="lenient",
                   audio_wav_b64=base64.b64encode(speech.content).decode(), carrier_phrases=["きです"])
    response = client.post("/evaluate", json=request)
    response.raise_for_status()
    r = response.json()
    assert set(r) == {"passed", "tier", "total_score", "pronunciation_score", "pitch_score", "recognized_raw",
                      "recognized_kana", "matched_target", "mora_results", "f0_curve_normalized", "feedback_ko", "latency_ms"}
    assert r["passed"] and r["pronunciation_score"] == 1 and r["recognized_raw"]
    assert r["recognized_kana"] == ("きです" if text == "木です" else kana)
    assert len(r["f0_curve_normalized"]) == 24 and r["mora_results"]
    assert r["latency_ms"] > 0 and r["feedback_ko"]
    assert 0 <= r["pitch_score"] <= 1 and r["tier"] in {"good", "perfect"}


def test_sentences_and_wrong_target(client):
    for lang, text, target in [("ja", "りんごを食べる", "りんごをたべる"), ("en", "eat an apple", "eat an apple")]:
        speech = client.post("/tts", json=dict(text=text, language=lang))
        request = dict(language=lang, expected_text=target, mode="sentence", strictness="lenient",
                       audio_wav_b64=base64.b64encode(speech.content).decode())
        result = client.post("/evaluate", json=request).json()
        assert result["recognized_kana"] == target
        assert result["passed"] and result["pronunciation_score"] == 1
        request["expected_text"] = "くも" if lang == "ja" else "stone"
        other = client.post("/evaluate", json=request).json()
        assert other["recognized_raw"] == result["recognized_raw"]
        assert not other["passed"]


def test_recording_lifecycle(client, monkeypatch):
    from kotoba_speech import server
    from kotoba_speech.recorder import Recorder
    recorder = Recorder()
    monkeypatch.setattr(server, "recorder", recorder)

    class Input:
        def __init__(self, **kwargs):
            assert kwargs["samplerate"] == 16000 and kwargs["channels"] == 1

        def start(self):
            pass

    monkeypatch.setattr(server.sounddevice, "RawInputStream", Input)
    assert client.post("/record/start").json() == {"recording": True}
    assert client.post("/record/start").status_code == 409
    for _ in range(3):
        recorder.callback(bytes(640), 320, None, False)
    first = client.post("/record/stop").json()
    assert first["duration_ms"] == 60
    with wave.open(io.BytesIO(base64.b64decode(first["audio_wav_b64"]))) as src:
        assert src.getnframes() == 960
    for _ in range(25):
        recorder.callback(bytes(640), 320, None, False)
    assert client.post("/record/start").status_code == 200
    recorder.callback(bytes(640), 320, None, False)
    assert client.post("/record/stop").json()["duration_ms"] == 420


@pytest.mark.parametrize("text,kana,nucleus", [
    ("ダイヤモンド", "だいやもんど", 4), ("りんご", "りんご", 0), ("松明", "たいまつ", 1),
    ("パン", "ぱん", 1), ("ケーキ", "けーき", 1), ("エメラルド", "えめらるど", 3), ("ゾンビ", "ぞんび", 1),
    pytest.param("クッキー", "くっきー", 1, marks=pytest.mark.xfail(
        reason="Kyoko drops only ~1.6 st after ク and puts its big fall on キー, which fits クッキ\\ー better")),
])
def test_balanced_survival_words(client, text, kana, nucleus):
    wav = client.post("/tts", json=dict(language="ja", text=text)).content
    response = client.post("/evaluate", json=dict(language="ja", expected_text=text,
                           expected_kana=kana, accent_nucleus=nucleus,
                           audio_wav_b64=base64.b64encode(wav).decode()))
    response.raise_for_status()
    result = response.json()
    assert result["passed"] and result["pitch_score"] >= .55, result


@pytest.mark.parametrize("text,kana,right,wrong", [
    ("ダイヤモンド", "だいやもんど", 4, [1, 3]), ("松明", "たいまつ", 1, [0, 3]),
    ("エメラルド", "えめらるど", 3, [0, 1, 2]), ("ケーキ", "けーき", 1, [0]),
])
def test_wrong_accent_fails_balanced(client, text, kana, right, wrong):
    wav = base64.b64encode(client.post("/tts", json=dict(language="ja", text=text)).content).decode()
    def run(nucleus):
        return client.post("/evaluate", json=dict(language="ja", expected_text=text, expected_kana=kana,
                                                  accent_nucleus=nucleus, audio_wav_b64=wav)).json()
    assert run(right)["passed"]
    for nucleus in wrong:
        result = run(nucleus)
        assert not result["passed"] and result["pitch_score"] < .55, (nucleus, result)
