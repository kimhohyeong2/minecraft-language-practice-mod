import re
import unicodedata
from functools import lru_cache
from threading import local

import fugashi
import jaconv
import pykakasi
import unidic_lite

_local = local()
_kana = re.compile(r"[ぁ-ゖー]+")


def tagger():
    if not hasattr(_local, "tagger"):
        _local.tagger = fugashi.Tagger(f'-d "{unidic_lite.DICDIR}"')
    return _local.tagger


@lru_cache(maxsize=4096)
def normalize(text):
    text = unicodedata.normalize("NFKC", text)
    for written, reading in (("鶏肉", "とりにく"), ("羊肉", "ようにく"), ("金のリンゴ", "きんのりんご")):
        text = text.replace(written, reading)
    parts = []
    for node in tagger()(text):
        surface = jaconv.kata2hira(node.surface)
        if _kana.fullmatch(surface):
            parts.append(surface)
        elif node.surface == "樽":
            parts.append("たる")
        elif node.surface in {"気", "木", "黄"}:
            parts.append("き")
        else:
            reading = node.feature.kana
            if not reading:
                reading = "".join(item["hira"] for item in converter().convert(surface))
            parts.extend(_kana.findall(jaconv.kata2hira(reading)))
    return "".join(parts)


@lru_cache(maxsize=1)
def converter():
    return pykakasi.kakasi()


def morae(kana):
    result = []
    for char in kana:
        if char in "ゃゅょぁぃぅぇぉゎ" and result and result[-1] not in "っんー":
            result[-1] += char
        else:
            result.append(char)
    return result


@lru_cache(maxsize=512)
def phones_for(mora):
    special = {"ん": ("N",), "っ": ("Q",), "ー": (":",), "を": ("o",)}
    if mora in special:
        return special[mora]
    foreign = {"てぃ": "ti", "でぃ": "di", "とぅ": "tu", "どぅ": "du",
               "ふぁ": "fa", "ふぃ": "fi", "ふぇ": "fe", "ふぉ": "fo",
               "うぃ": "wi", "うぇ": "we", "うぉ": "wo", "いぇ": "ye",
               "しぇ": "she", "じぇ": "je", "ちぇ": "che", "つぁ": "tsa",
               "つぃ": "tsi", "つぇ": "tse", "つぉ": "tso"}
    roman = foreign.get(mora) or converter().convert(mora)[0]["hepburn"]
    return tuple(re.findall(r"sh|ch|ts|[bcdfghjklmnpqrstvwxyz]y|.", roman))


def phonemes(kana):
    result = []
    for mora in morae(kana):
        phones = phones_for(mora)
        if result and (phones == (result[-1],) and result[-1] in "aiueo" or
                       phones == ("u",) and result[-1] == "o"):
            result.append(":")
        else:
            result.extend(phones)
    return result


def reading(text):
    """Kana, morae and (for a single word) the UniDic accent of a Japanese name, for auto-generated lessons.

    accent_nucleus is -1 when it can't be trusted (compounds such as オークの原木); the scorer then
    grades pronunciation only.
    """
    kana = normalize(text)
    nodes = [node for node in tagger()(unicodedata.normalize("NFKC", text)) if node.surface.strip()]
    nucleus = -1
    if len(nodes) == 1:
        accent = str(getattr(nodes[0].feature, "aType", "") or "").split(",")[0]
        if accent.isdigit():
            nucleus = int(accent)
    mora_list = morae(kana)
    if nucleus > len(mora_list):
        nucleus = -1
    return {"text": text, "kana": kana, "morae": mora_list, "accent_nucleus": nucleus}
