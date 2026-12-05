import json
from pathlib import Path

import numpy as np
import pytest

from kotoba_speech.normalizer import morae, normalize, phonemes
from kotoba_speech.pitch import contour, dependent, evaluate_pitch, neutralized
from kotoba_speech.scorer import evaluate, grade
from kotoba_speech.server import Evaluation


@pytest.mark.parametrize("written,reading", [
    ("木", "き"), ("気", "き"), ("黄", "き"), ("石", "いし"), ("医師", "いし"),
    ("林檎", "りんご"), ("ﾘﾝｺﾞ！", "りんご"), ("鶏肉", "とりにく"),
])
def test_readings(written, reading):
    assert normalize(written) == reading


def test_mora_and_phonemes():
    assert morae("しゃっきんてぃー") == ["しゃ", "っ", "き", "ん", "てぃ", "ー"]
    assert phonemes("りんご") == ["r", "i", "N", "g", "o"]
    assert phonemes("しゃっきんてぃー") == ["sh", "a", "Q", "k", "i", "N", "t", "i", ":"]
    assert phonemes("ほう") == phonemes("ほー")


def tones(levels, base=110):
    hz = np.repeat([base * 2 ** (x / 12) for x in levels], 3520)
    return np.sin(2 * np.pi * np.cumsum(hz) / 16000) * 0.5


@pytest.mark.parametrize("base", [110, 220])
@pytest.mark.parametrize("nucleus", [0, 1, 2])
def test_pitch_discrimination(base, nucleus):
    goal = contour(4, nucleus)
    sound = tones([3 if x == "H" else -3 for x in goal], base)
    score, rows, curve = evaluate_pitch(sound, list("つるはし"), goal)
    assert len(curve) == 24 and len(rows) == 4
    assert score > 0.93
    for other in {0, 1, 2} - {nucleus}:
        wrong = evaluate_pitch(sound, list("つるはし"), contour(4, other))[0]
        assert score - wrong > 0.24


def test_odaka_and_silence():
    assert contour(3, 3) == contour(3, 0)
    assert evaluate_pitch(np.zeros(16000), ["き"], ["H"]) == (0, [], [])


def test_stress_changes_score():
    signal = tones([3, -3])
    assert evaluate_pitch(signal, ["æ", "əl"], ["H", "L"], stress=True)[0] > 0.9
    assert evaluate_pitch(signal, ["æ", "əl"], ["L", "H"], stress=True)[0] < 0.3


@pytest.mark.parametrize("pron,pitch,passes", [
    (.7, .2, [True, False, False, False]), (.82, .56, [True, True, False, False]),
    (.89, .76, [True, True, True, False]), (.91, .81, [True, True, True, True]),
])
def test_presets(pron, pitch, passes):
    assert [grade(pron, pitch, p)[0] for p in ("lenient", "balanced", "strict", "master")] == passes


def test_custom_settings():
    assert grade(.72, .40, "master", threshold=.7, weight=0) == (True, "good", .72)
    assert grade(1, .90, "balanced", weight=.5) == (True, "perfect", .95)


@pytest.mark.parametrize("raw", ["林檎です", "リンゴを拾う", "りんご"])
def test_carriers(raw):
    req = Evaluation(audio_wav_b64="", language="ja", expected_text="りんご",
                     accent_nucleus=0, carrier_phrases=["りんごです", "りんごをひろう"])
    assert evaluate(req, tones([-2, 2, 2]), raw)["pronunciation_score"] == 1
    assert evaluate(req, tones([-2, 2, 2]), "すいか")["passed"] is False


def test_lexicon():
    path = Path(__file__).resolve().parents[2] / "data/lexicon_ja_en.json"
    data = json.loads(path.read_text())
    rows = data["entries"]
    assert data["version"] == 1
    assert len({r["id"] for r in rows}) == len(rows) >= 150
    for row in rows:
        ja, en = row["ja"], row["en"]
        assert row["ko"] and en["word"] and en["ipa"] and en["sentence"]["text"]
        assert 0 <= en["primary_stress_index"] < len(en["stress_syllables"])
        assert 0 <= ja["accent_nucleus"] <= len(ja["morae"])
        assert normalize(ja["kanji"]) == ja["kana"], row["id"]
        for part in [ja, ja["sentence"]]:
            assert part["morae"] == morae(part["kana"])
            assert set(part["contour"]) <= {"L", "H"}
            assert len(part["contour"]) == len(part["morae"])


def test_long_vowel_spelling_is_not_a_pronunciation_error():
    req = Evaluation(audio_wav_b64="", language="ja", expected_text="ほう",
                     strictness="master", pitch_weight=0)
    result = evaluate(req, tones([0, 0]), "ホー")
    assert result["pronunciation_score"] == 1 and result["passed"]


@pytest.mark.parametrize("actual", [0, 1, 2, 3, 4, 5])
def test_misplaced_nucleus_fails_balanced(actual):
    units = morae("だいやもんど")
    expected = contour(len(units), actual)
    samples = tones([3 if pitch == "H" else -3 for pitch in expected])
    for other in [0, 1, 2, 3, 4, 5]:
        if other and dependent(units, other - 1):
            continue  # no lexical accent sits on the ん of もん or the い of だい
        goal = contour(len(units), other)
        score = evaluate_pitch(samples, units, goal)[0]
        if other != actual and neutralized(units, actual, other):
            continue  # ダイヤモ\ンド vs ダイヤモン\ド: the fall runs through the dependent mora
        assert grade(1.0, score, "balanced")[0] == (actual == other), (actual, other, score)


def test_dependent_morae():
    units = morae("だいやもんどこうせき")
    assert [i for i in range(len(units)) if dependent(units, i)] == [1, 4, 7]
    assert neutralized(units, 4, 5) and neutralized(units, 7, 8) and not neutralized(units, 3, 4)


def test_noise_bursts_are_removed_before_scoring():
    # A devoiced first vowel lets the tracker report frication near the ceiling (e.g. 600 Hz for
    # the く of くら). That burst must not become the "high" first mora.
    sound = tones([-3, 3, 3, -3])
    burst = np.sin(2 * np.pi * 600 * np.arange(800) / 16000) * 0.5
    sound[:800] = burst
    good = evaluate_pitch(sound, list("つるはし"), contour(4, 3))[0]
    assert good >= .75
    assert evaluate_pitch(sound, list("つるはし"), contour(4, 1))[0] < .55


def test_unvoiced_geminate_has_no_measured_pitch():
    samples = tones([3, 0, -3, -3])
    samples[len(samples)//4:len(samples)//2] = 0
    score, rows, _ = evaluate_pitch(samples, morae("くっきー"), list("HLLL"))
    assert score >= .75 and rows[1]["measured_pitch"] == ""
