import numpy as np
import parselmouth

RATE = 16000
# Relative duration of the phrase-final mora (final lengthening) when placing mora boundaries.
FINAL = 1.0


def contour(count, nucleus):
    if count == 1:
        return ["H" if nucleus == 1 else "L"]
    if nucleus == 1:
        return ["H"] + ["L"] * (count - 1)
    return ["L"] + ["H" if nucleus == 0 or i < nucleus else "L" for i in range(1, count)]


def clean_f0(frequency):
    """Removes octave jumps, frication/breath noise and isolated blips from an F0 track.

    Voiceless onsets and devoiced vowels (く, し, ひ, き ...) make the autocorrelation tracker report
    short bursts near the ceiling, often 15-20 semitones above the speaker. Those frames used to be
    read as a sky-high first mora, which wrecked every word that starts with one.
    """
    f = np.asarray(frequency, dtype=float).copy()
    for _ in range(2):
        voiced = f > 0
        if voiced.sum() < 3:
            return f
        st = 12 * np.log2(np.where(voiced, f, 1) / np.median(f[voiced]))
        f[voiced & ((st > 8) | (st < -15))] = 0
    index = np.flatnonzero(f > 0)
    if len(index) >= 3:
        st = 12 * np.log2(f[index] / np.median(f[index]))
        drop = []
        for k in range(len(index)):
            lo, hi = max(0, k - 3), min(len(index), k + 4)
            near = [st[j] for j in range(lo, hi) if j != k and abs(index[j] - index[k]) <= 4]
            if len(near) >= 2 and abs(st[k] - np.median(near)) > 4:
                drop.append(index[k])
        f[drop] = 0
    # Voiced runs shorter than 30 ms are noise, not vowels.
    voiced = np.concatenate([[False], f > 0, [False]])
    edges = np.flatnonzero(np.diff(voiced.astype(int)))
    for left, right in zip(edges[::2], edges[1::2]):
        if right - left < 3:
            f[left:right] = 0
    return f


def speech_span(sound, frame_times):
    """First and last pitch frame of the utterance by intensity, including voiceless onsets/codas."""
    try:
        intensity = sound.to_intensity(minimum_pitch=100, time_step=0.01)
        db = np.interp(frame_times, intensity.xs(), intensity.values[0])
    except Exception:
        return 0, len(frame_times)
    loud = np.flatnonzero(db >= np.max(db) - 25)
    if not len(loud):
        return 0, len(frame_times)
    return int(loud[0]), int(loud[-1]) + 1


def mora_bounds(start, end, count, final=None):
    """Frame positions of mora boundaries; the last mora is longer (phrase-final lengthening)."""
    weights = np.ones(count)
    if count > 1:
        weights[-1] = FINAL if final is None else final
    return start + (end - start) * np.concatenate([[0], np.cumsum(weights)]) / weights.sum()


# Where accent transitions happen relative to the mora boundary k (in morae). A lexical fall starts
# near the end of the accented mora and reaches the low target inside the following mora; the
# initial rise is usually complete early in the second mora.
FALL = (0.0, 0.9)
RISE = (-0.4, 0.2)
# Timing profiles tried for every candidate (fall ramp, rise ramp, extra delay through a dependent
# mora): natural speech, slightly early transitions, and crisp steps at the mora boundary.
TIMINGS = [(FALL, RISE, 0.3), ((-0.25, 0.65), (-0.65, -0.05), 0.3), ((-0.1, 0.1), (-0.1, 0.1), 0.0)]
# Phrase-final lowering: the final part of the last mora says little about the lexical contour.
TAIL = 0.5
# Same cut for longer words (dropping the whole last mora was tested and did not help).
TAIL_LONG = 0.5
QUADRATIC = False
# Final-lowering ramp: start (relative to the last mora) and ridge penalty.
LOWERING = (-0.3, 2.0)
VOWELS = {"a": "あかさたなはまやらわがざだばぱ", "i": "いきしちにひみりぎじぢびぴ", "u": "うくすつぬふむゆるぐずづぶぷ",
          "e": "えけせてねへめれげぜでべぺ", "o": "おこそとのほもよろをごぞどぼぽ"}


def vowel(unit):
    last = unit[-1]
    if last in "ゃぁ":
        return "a"
    if last in "ゅぅ":
        return "u"
    if last in "ょぉ":
        return "o"
    if last in "ぇ":
        return "e"
    if last in "ぃ":
        return "i"
    return next((v for v, row in VOWELS.items() if last in row), "")


def dependent(units, k):
    """True when mora k is the second half of a heavy syllable (ん, ー, っ, long vowel or diphthong).

    Standard Japanese does not place the accent nucleus on such a mora; the fall after an accented
    heavy syllable is realised during this mora instead.
    """
    if k <= 0 or k >= len(units):
        return False
    unit, before = units[k], vowel(units[k - 1])
    return (unit in {"ん", "ー", "っ"} or (unit == "う" and before in "ou") or
            (unit == "い" and before in "aeou"))


def template(u, goal, units=None, timing=None):
    """Smoothed H(1)/L(0) target over mora position u (0..len(goal)) for one timing profile."""
    fall, rise, delay = timing or TIMINGS[0]
    xs, ys = [0.0], [1.0 if goal[0] == "H" else 0.0]
    for k in range(1, len(goal)):
        if goal[k] == goal[k - 1]:
            continue
        a, b = fall if goal[k] == "L" else rise
        if goal[k] == "L" and units and dependent(units, k):
            a, b = a + delay, b + delay  # the fall runs through the moraic ん/ー/う/い
        xs += [max(xs[-1], k + a), max(xs[-1], k + b)]
        ys += [ys[-1], 1.0 if goal[k] == "H" else 0.0]
    return np.interp(u, xs, ys)


def observed(u, y, count):
    """Frames used for accent fitting: drop the phrase-final part of the last mora."""
    tail = TAIL if count <= 2 else TAIL_LONG
    keep = u <= count - tail if count > 1 else np.ones(len(u), bool)
    return (u[keep], y[keep]) if keep.sum() >= 4 else (u, y)


def fit_error(u, y, goal, units=None):
    """Best fit over a few transition timings (same flexibility for every candidate)."""
    return min(_fit_error(u, y, goal, units, timing) for timing in TIMINGS)


def _fit_error(u, y, goal, units=None, timing=None):
    """Mean squared residual of y ~ a + b*declination + c*template(goal) + d*final_lowering, c >= 0.

    Phrase-final lowering (strong in isolated words, especially in TTS) looks like an accent on the
    last mora. Every candidate may explain part of it with a shared ramp over the final mora, but the
    ramp is ridge-penalised so a sharp lexical drop still favours the accented candidate.
    """
    count = len(goal)
    u, y = observed(u, y, count)
    t = u / max(count, 1)
    columns = [np.ones_like(t), t, template(u, goal, units, timing)]
    if QUADRATIC and count > 2:
        columns.insert(2, -t ** 2)  # accelerating phrase-final fall, shared by all candidates
    if count > 1 and LOWERING[1] > 0:
        columns.append(-np.clip(u - (count - 1 + LOWERING[0]), 0, None))
    shape_column = 3 if QUADRATIC and count > 2 else 2
    design = np.column_stack(columns)
    for drop_shape in (False, True):
        if drop_shape:
            design = np.delete(design, shape_column, axis=1)
        penalty = np.zeros((1, design.shape[1]))
        if count > 1 and LOWERING[1] > 0:
            penalty[0, -1] = np.sqrt(LOWERING[1] * len(y))
        coef, *_ = np.linalg.lstsq(np.vstack([design, penalty]), np.append(y, 0), rcond=None)
        if drop_shape or coef[shape_column] >= 0:
            break
    residual = y - design @ coef
    return float(np.mean(residual ** 2))


def nucleus_of(goal):
    """Accent nucleus of a simple contour (0 = unaccented), or None for multi-phrase contours."""
    for n in range(len(goal) + 1):
        if list(goal) == contour(len(goal), n):
            return 0 if n == len(goal) and len(goal) > 1 else n
    return None


def neutralized(units, first, second):
    """Nuclei n and n+1 merge when mora n+1 is dependent: the accent cannot sit on ん/ー/っ or a
    long-vowel/diphthong tail, and the fall after the heavy syllable runs through that mora."""
    lo, hi = sorted((first, second))
    return lo >= 1 and hi == lo + 1 and dependent(units, lo)


def rivals(units, expected):
    """Other accent patterns of the same word, minus those neutralized with the target."""
    count = len(units)
    target = nucleus_of(expected)
    options = set()
    for nucleus in range(count):
        if target is not None and nucleus != target and neutralized(units, target, nucleus):
            continue
        options.add(tuple(contour(count, nucleus)))
    return options - {tuple(expected)}


def competitive_score(u, y, expected, units=None):
    """Scores the target contour against every other accent position of the same word.

    A plain level comparison cannot separate a lexical drop from declination and phrase-final
    lowering, so wrong nuclei were accepted most of the time. Here each candidate contour is fitted
    (with its own declination slope) and the target must explain the F0 better than the best
    competitor. An even fit scores ~0.6 (passes balanced, fails strict); a clearly better
    competitor fails balanced. Returns (score, best_alternative_contour_or_None).
    """
    units = units or [""] * len(expected)
    alternatives = rivals(units, expected)
    if not alternatives or len(y) < 4:
        return 1.0, None, 0.0
    seen, _ = observed(u, y, len(expected))
    alternatives = {alt for alt in alternatives
                    if any(not np.allclose(template(seen, list(alt), units, t), template(seen, expected, units, t))
                           for t in TIMINGS)}
    if not alternatives:
        return 1.0, None, 0.0
    own = fit_error(u, y, expected, units)
    errors = {alt: fit_error(u, y, list(alt), units) for alt in alternatives}
    rival = min(errors, key=errors.get)
    floor = 0.02  # semitone^2: tracker jitter; below this two fits are equally perfect
    ratio = (own + floor) / (errors[rival] + floor)
    if list(rival[:-1]) == list(expected[:-1]) and ratio < NEUTRAL_MAX:
        # Only the last mora differs (heiban vs final-mora accent). Phrase-final lowering hides this
        # contrast in isolated words, so a better rival fit counts as a tie: balanced passes, strict
        # (>= 0.75) still needs the target to win.
        ratio = min(ratio, 1.0)
    score = float(np.clip(SCALE[0] - SCALE[1] * ratio, 0, 1))
    return score, (list(rival) if errors[rival] < own else None), ratio


SCALE = (1.45, 0.85)
# Above this rival/target error ratio a final-mora contrast is clear enough to count.
NEUTRAL_MAX = 2.5
# (max rival/target error ratio, score) for ambiguous evidence; see evaluate_pitch.
AMBIGUOUS = (1.6, 0.6)


def evaluate_pitch(samples, units, expected, fraction=1.0, stress=False, sentence=False):
    samples = np.asarray(samples, dtype=np.float64)
    sound = parselmouth.Sound(samples, RATE)
    if sound.duration < 0.06 or not units:
        return 0.0, [], []
    track = sound.to_pitch_ac(time_step=0.01, pitch_floor=60, pitch_ceiling=650)
    frequency = clean_f0(track.selected_array["frequency"])
    if np.count_nonzero(frequency > 0) < 3:
        return 0.0, [], []
    start, end = speech_span(sound, track.xs())
    voiced = np.flatnonzero(frequency > 0)
    inside = voiced[(voiced >= start) & (voiced < end)]
    if len(inside) >= 3:
        voiced = inside
    else:
        start, end = voiced[0], voiced[-1] + 1
    end = max(start + 1, round(start + (end - start) * fraction))
    voiced = voiced[voiced < end]
    if len(voiced) < 3:
        return 0.0, [], []
    semitones = 12 * np.log2(frequency[voiced] / np.median(frequency[voiced]))
    curve = np.interp(np.linspace(voiced[0], voiced[-1], 24), voiced, semitones)
    bounds = mora_bounds(start, end, len(units))
    levels = []
    observable = []
    for i, (left, right) in enumerate(zip(bounds, bounds[1:])):
        # Sample the early vowel for lexical accent. Anticipation and phrase-final
        # lowering can otherwise move the measured drop one mora too early.
        width = right - left
        lo, hi = (left, right) if stress else (left, left + width * .22)
        if not stress and i:
            # Nasals and length marks continue the preceding vowel. The later
            # portion distinguishes a sustained pitch from a delayed fall.
            a, b = (.58, .94) if units[i] in {"ん", "ー"} else (.22, .67)
            lo, hi = left + width * a, left + width * b
        has_voice = np.any((voiced >= left) & (voiced < right))
        observable.append(stress or (units[i] != "っ" and has_voice))
        segment = semitones[(voiced >= lo) & (voiced < hi)]
        if not len(segment):
            segment = semitones[(voiced >= left) & (voiced < right)]
        levels.append(float(np.median(segment)) if len(segment) else
                      float(np.interp((lo + hi) / 2, voiced, semitones)))
    mid = float(np.median(levels))
    measured = ["H" if level >= mid else "L" for level in levels]
    if not expected or len(units) == 1:
        score = 1.0  # absolute pitch cannot establish an isolated single mora's drop
    elif stress:
        # English stress can be realized through intensity as well as F0.
        frame_times = track.xs()
        edges = np.interp(bounds, np.arange(len(frame_times)), frame_times)
        power = []
        for left, right in zip(edges, edges[1:]):
            segment = samples[int(left * RATE):max(int(left * RATE) + 1, int(right * RATE))]
            power.append(10 * np.log10(max(1e-9, np.mean(segment ** 2))))
        prominence = np.array(levels) + 0.4 * (power - np.median(power))
        measured = ["H" if p >= (max(prominence) + min(prominence)) / 2 else "L" for p in prominence]
        high = prominence[np.array(expected) == "H"]
        low = prominence[np.array(expected) == "L"]
        score = float(np.clip(0.55 + (max(high) - max(low)) / 5, 0, 1)) if len(high) and len(low) else 1.0
    elif sentence:
        score = level_score(levels, observable, expected, bounds, start, voiced, semitones, sentence=True)
    else:
        u = np.interp(voiced, bounds, np.arange(len(units) + 1))
        score, rival, ratio = competitive_score(u, semitones, expected, list(units))
        if score < AMBIGUOUS[1] and ratio < AMBIGUOUS[0]:
            # The rival fits only somewhat better. When the classic mora-level direction check is
            # also satisfied, the evidence is ambiguous (typically declination or TTS prosody), so
            # balanced may pass but strict/master cannot.
            legacy = level_score(levels, observable, expected, bounds, start, voiced, semitones)
            if legacy >= 0.55:
                score, rival = AMBIGUOUS[1], None
        measured = list(rival or expected)
    rows = []
    for i, unit in enumerate(units):
        goal = expected[i] if expected else ""
        if not observable[i]:
            measured[i] = ""
        rows.append(dict(mora=unit, expected_pitch=goal, measured_pitch=measured[i],
                         measured_semitone=round(levels[i], 2),
                         ok=not observable[i] or not goal or len(units) == 1 or goal == measured[i]))
    return round(score, 4), rows, curve.round(2).tolist()


def level_score(levels, observable, expected, bounds, start, voiced, semitones, sentence=False):
    """Mora-to-mora direction check. Used for multi-phrase sentences, whose contour has several phrases."""
    changes, holds = [], []
    indices = np.flatnonzero(observable)
    for i, j in zip(indices, indices[1:]):
        delta = levels[j] - levels[i]
        before, after = expected[i], expected[j]
        if i == 0 and before == "L" and after == "H":
            # Initial lowering often resolves before the second vowel's
            # midpoint. Measure the sustained early peak as well.
            width = bounds[1] - bounds[0]
            onset = semitones[(voiced >= start + .35 * width) & (voiced < bounds[j] + .45 * width)]
            if len(onset) >= 2:
                delta = max(delta, float(np.quantile(onset, .8)) - levels[i])
        if before == after:
            # After the lexical drop a low tail may keep descending toward
            # phrase end. A second rise still counts against the contour.
            excursion = max(0, delta) if before == "L" and "H" in expected[:i] else abs(delta)
            holds.append(np.clip(1 - max(0, excursion - 2) / 5, 0, 1))
        else:
            directed = delta if after == "H" else -delta
            changes.append(np.clip(0.4 + directed / 5, 0, 1))
    score = float(np.average(changes + holds, weights=[3] * len(changes) + [1] * len(holds))) if changes or holds else 0.0
    if changes and not sentence:
        score = min(score, 0.18 + 0.82 * min(changes))
    if holds and not sentence:
        score = min(score, 0.3 + 0.7 * min(holds))
    return score
