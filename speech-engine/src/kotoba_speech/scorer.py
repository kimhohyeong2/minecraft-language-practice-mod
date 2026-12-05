import json
import os
import re
import unicodedata
from functools import lru_cache
from pathlib import Path

import cmudict

from .normalizer import morae, normalize, phonemes
from .pitch import contour, evaluate_pitch

PRESETS = {
    "lenient": (0.65, 0.0, 0.0), "balanced": (0.78, 0.35, 0.55),
    "strict": (0.88, 0.45, 0.75), "master": (0.90, 0.50, 0.80),
}


def similarity(left, right):
    if not left or not right:
        return 0.0
    prev = list(range(len(right) + 1))
    for i, a in enumerate(left, 1):
        row = [i]
        for j, b in enumerate(right, 1):
            row.append(min(row[-1] + 1, prev[j] + 1, prev[j-1] + (a != b)))
        prev = row
    return 1 - prev[-1] / max(len(left), len(right))


@lru_cache(maxsize=1)
def dictionary():
    return cmudict.dict()


@lru_cache(maxsize=1)
def lexicon():
    """Project lexicon (accent variants, English stress). $KOTOBA_LEXICON overrides the path; a missing
    file only disables those extras instead of failing every request."""
    path = Path(os.environ.get("KOTOBA_LEXICON") or Path(__file__).resolve().parents[3] / "data/lexicon_ja_en.json")
    try:
        return {entry["id"]: entry for entry in json.loads(path.read_text(encoding="utf-8"))["entries"]}
    except (OSError, ValueError, KeyError):
        return {}


def english(text):
    return " ".join(re.findall(r"[a-z0-9]+(?:'[a-z]+)?", unicodedata.normalize("NFKC", text).lower().replace("’", "'")))


def english_phones(text):
    phones, syllables, stresses = [], [], []
    for word in text.split():
        readings = dictionary().get(word)
        if readings:
            for phone in readings[0]:
                phones.append(phone.rstrip("012"))
                if phone[-1].isdigit():
                    syllables.append(phone[:-1])
                    stresses.append("H" if phone[-1] == "1" else "L")
        else:
            phones.extend(word)
            syllables.append(word)
            stresses.append("H")
    return phones, syllables, stresses


def grade(pron, pitch, preset, threshold=None, weight=None):
    minimum, default_weight, pitch_min = PRESETS[preset]
    weight = default_weight if weight is None else weight
    minimum = minimum if threshold is None else threshold
    total = (1 - weight) * pron + weight * pitch
    passed = pron > 0 and pron >= minimum and (weight == 0 or pitch >= pitch_min)
    tier = "perfect" if passed and total >= 0.85 and pitch >= 0.85 else "good" if passed else "fail"
    return bool(passed), tier, round(total, 4)


DIGITS = dict(zip("0123456789", ["ぜろ", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう"]))


def asr_variants(raw, ja):
    """Readings of an ASR string worth comparing with the target.

    SenseVoice writes the /wa/ and /e/ particles as は/へ, echoes the last kana after a kanji word
    (羽ね, 亀メ, 斧の) and writes numbers as digits (8 = はち).
    """
    if not ja:
        return [english(raw)]
    text = unicodedata.normalize("NFKC", raw)
    if re.fullmatch(r"\d", text.strip()):
        text = DIGITS[text.strip()]
    spoken = normalize(text)
    variants = [spoken]
    from .normalizer import tagger
    nodes = [node for node in tagger()(text) if node.surface.strip()]
    if len(nodes) >= 2:
        last, before = nodes[-1].surface, nodes[-2]
        reading = normalize(before.surface)
        if (len(normalize(last)) == 1 and not re.fullmatch(r"[ぁ-ゖァ-ヺー]+", before.surface)
                and reading.endswith(normalize(last))):
            variants.append(normalize("".join(n.surface for n in nodes[:-1])))
    for form in list(variants):
        if "は" in form or "へ" in form:
            variants.append(form.replace("は", "わ").replace("へ", "え"))
    return list(dict.fromkeys(filter(None, variants))) or [spoken]


def evaluate(req, samples, raw):
    """raw: one ASR string, or several hypotheses (primary first) from asr.transcribe_all."""
    ja = req.language == "ja"
    norm = normalize if ja else english
    hypotheses = [raw] if isinstance(raw, str) else list(raw) or [""]
    target = norm((req.expected_kana or req.expected_text) if ja else req.expected_text)
    candidates = list(dict.fromkeys(filter(None, [target, *map(norm, req.accepted_aliases)])))
    carriers = set(map(norm, req.carrier_phrases))

    def score(candidate, stripped):
        if ja:
            phone_score = similarity(phonemes(candidate), phonemes(stripped))
            if phone_score == 1:
                return 1.0
            return (0.7 * phone_score +
                    0.3 * similarity(morae(candidate), morae(stripped)))
        return (0.8 * similarity(english_phones(candidate)[0], english_phones(stripped)[0]) +
                0.2 * similarity(candidate.split(), stripped.split()))

    def analyse(text):
        spoken = norm(text)
        fraction, stripped = 1.0, spoken
        if ja and req.mode == "word" and spoken in carriers:
            for candidate in sorted(candidates, key=len, reverse=True):
                if spoken.startswith(candidate):
                    stripped = candidate
                    fraction = len(morae(candidate)) / len(morae(spoken))
                    break
        options = [(score(c, form), c, form) for form in ([stripped] if stripped != spoken else
                   asr_variants(text, ja)) for c in candidates]
        best_score, best, form = max(options, key=lambda o: o[0], default=(0.0, target, stripped))
        return best_score, best, spoken, fraction

    analyses = [(analyse(text), text) for text in hypotheses]
    (pron, best, spoken, fraction), raw = max(analyses, key=lambda a: a[0][0])
    entry = lexicon().get(req.target_id, {}) if req.mode == "word" else {}
    if ja:
        units = morae(best)
        if best == target:
            expected = req.expected_contour or (contour(len(units), req.accent_nucleus) if req.accent_nucleus >= 0 else [])
        else:
            # A distinct accepted reading carries its own accent.
            from .normalizer import tagger
            nodes = list(tagger()(best))
            value = nodes[0].feature.aType if len(nodes) == 1 else None
            expected = contour(len(units), int(value.split(",")[0])) if value else []
    else:
        _, units, expected = english_phones(best)
        en = entry.get("en", {})
        if best == english(en.get("word", "")):
            units = en["stress_syllables"]
            expected = ["H" if i == en["primary_stress_index"] else "L" for i in range(len(units))]
        if req.stress_syllables and req.primary_stress_index is not None:
            units = req.stress_syllables
            expected = ["H" if i == req.primary_stress_index else "L" for i in range(len(units))]
    pitch, rows, curve = evaluate_pitch(samples, units, expected, fraction, stress=not ja, sentence=req.mode == "sentence")
    word = entry.get("ja", {})
    if ja and best == word.get("kana") and expected == word.get("contour"):
        for alternative in word.get("accent_variants", []):
            alternate = contour(len(units), alternative)
            other, alt_rows, alt_curve = evaluate_pitch(samples, units, alternate, fraction)
            if other > pitch:
                pitch, rows, curve, expected = other, alt_rows, alt_curve, alternate
    passed, tier, total = grade(pron, pitch, req.strictness, req.phoneme_threshold, req.pitch_weight)
    feedback = ("발음이 정확해요!" if pron >= 0.9 else
                f"‘{best}’의 소리를 한 박자씩 이어 보세요. 들린 말은 ‘{spoken}’예요." if spoken else
                "목소리를 확인하기 어려워요. 마이크 가까이에서 다시 말해 보세요.")
    if not curve:
        hint = "높낮이를 측정할 수 없었어요."
    elif len(units) == 1 or not expected:
        hint = "짧은 소리의 높낮이를 기록했어요."
    elif not ja:
        stressed = expected.index("H") + 1 if "H" in expected else 1
        hint = f"{stressed}번째 음절의 강세가 잘 들려요." if pitch >= 0.75 else f"{stressed}번째 음절을 좀 더 힘주어 말해 보세요."
    elif pitch >= 0.75:
        hint = f"‘{''.join(units)}’의 {'-'.join(expected)} 높낮이가 잘 들려요."
    else:
        index = next((i for i, row in enumerate(rows) if not row["ok"]), 0)
        direction = "높게" if expected[index] == "H" else "낮게"
        hint = f"{index+1}번째 박자 ‘{units[index]}’를 조금 더 {direction} 말해 보세요."
    return dict(passed=passed, tier=tier, total_score=total, pronunciation_score=round(pron, 4),
                pitch_score=pitch, recognized_raw=raw, recognized_kana=spoken, matched_target=best,
                mora_results=rows, f0_curve_normalized=curve, feedback_ko=feedback + " " + hint)
