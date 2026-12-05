# KotobaCraft — Mod <-> Speech Engine IPC & Data Contracts

모든 컴포넌트(`mod/`, `speech-engine/`, `data/`)는 아래 계약을 정확히 준수해야 합니다.

## 1. 디렉토리 구조
```text
kotoba-craft/
├── DESIGN.md
├── CONTRACTS.md
├── data/
│   └── lexicon_ja_en.json       # 마인크래프트 생존 아이템/몹/문장 통합 사전 (Codex 관리, Mod 리소스로 동기화)
├── speech-engine/               # Python 3.12 로컬 음성·피치 평가 사이드카 (Codex 담당)
│   ├── pyproject.toml
│   ├── .venv/
│   ├── src/kotoba_speech/
│   │   ├── server.py            # 127.0.0.1:28765 HTTP JSON API
│   │   ├── asr.py               # sherpa-onnx 기반 일본어/영어 인식 + hotword/후보 매칭
│   │   ├── normalizer.py        # fugashi + unidic-lite + jaconv (한자->가나/모라/음소 변환)
│   │   ├── pitch.py             # pyworld/parselmouth Semitone F0 추출 + 모라 정렬 + 악센트 채점
│   │   ├── scorer.py            # 발음+억양 통합 채점 + 엄격도 프리셋 + 한국어 피드백 생성
│   │   ├── tts.py               # macOS `say` / WAV 생성
│   │   └── recorder.py          # sounddevice 폴백 마이크 캡처 (pre-roll 지원)
│   └── tests/
└── mod/                         # Fabric 26.2 + 26.3 멀티버전 모드 (Claude Opus 초기/UI/구조 -> Codex 통합/수정)
    ├── settings.gradle.kts
    ├── build.gradle.kts
    └── ...
```

---

## 2. Speech Engine HTTP API (`http://127.0.0.1:28765`)

### 2.1 `GET /health`
응답 (`200 OK`):
```json
{
  "ok": true,
  "version": "0.1.0",
  "asr_backend": "sherpa-onnx",
  "pitch_backend": "pyworld",
  "models_ready": true,
  "languages": ["ja", "en"]
}
```

### 2.2 `POST /evaluate`
요청 (`application/json`):
```json
{
  "audio_wav_b64": "<base64-encoded 16kHz 16-bit mono PCM WAV>",
  "language": "ja",
  "mode": "word",
  "target_id": "minecraft:apple",
  "expected_text": "りんご",
  "expected_kana": "りんご",
  "expected_morae": ["り", "ん", "ご"],
  "accent_nucleus": 0,
  "expected_contour": ["L", "H", "H"],
  "accepted_aliases": ["りんご", "リンゴ", "林檎", "アップル"],
  "carrier_phrases": ["りんごです", "りんごをひろう"],
  "strictness": "balanced",
  "phoneme_threshold": 0.78,
  "pitch_weight": 0.35
}
```
참고:
- `phoneme_threshold`, `pitch_weight`가 생략되거나 `null`이면 `strictness` 프리셋(`lenient` / `balanced` / `strict` / `master`)의 기본값을 적용합니다.
- `accent_nucleus`: `-1`이면 억양 미지정/영어 강세 모드로 처리.

응답 (`200 OK`):
```json
{
  "passed": true,
  "tier": "perfect",
  "total_score": 0.91,
  "pronunciation_score": 0.94,
  "pitch_score": 0.86,
  "recognized_raw": "林檎",
  "recognized_kana": "りんご",
  "matched_target": "りんご",
  "mora_results": [
    {"mora": "り", "expected_pitch": "L", "measured_pitch": "L", "measured_semitone": -1.8, "ok": true},
    {"mora": "ん", "expected_pitch": "H", "measured_pitch": "H", "measured_semitone": 1.1, "ok": true},
    {"mora": "ご", "expected_pitch": "H", "measured_pitch": "H", "measured_semitone": 1.3, "ok": true}
  ],
  "f0_curve_normalized": [-1.8, -1.2, 0.2, 1.0, 1.2, 1.3],
  "feedback_ko": "완벽해요! 'りんご'의 평판형(L-H-H) 억양까지 정확합니다.",
  "latency_ms": 142
}
```

### 2.3 `POST /tts`
요청 (`application/json`):
```json
{
  "language": "ja",
  "text": "りんご",
  "rate": 175
}
```
응답 (`200 OK`): `Content-Type: audio/wav`, 바디는 16kHz/22.05kHz mono 16-bit WAV 바이트.

### 2.4 폴백 녹음 엔드포인트 (선택적 사용)
- `POST /record/start` -> `{"recording": true}`
- `POST /record/stop` -> `{"audio_wav_b64": "...", "duration_ms": 1240}`
(Java `TargetDataLine` 마이크가 OS 권한 문제로 실패할 경우 사이드카 `sounddevice`로 녹음할 수 있도록 제공)

---

## 3. 엄격도 프리셋 기준표
| Preset | `phoneme_threshold` | `pitch_weight` | Pitch Pass Min | 설명 |
| --- | ---: | ---: | ---: | --- |
| `lenient` | `0.65` | `0.00` | `0.00` (보너스 전용) | 입문: 발음 위주 통과, 억양은 피드백·Perfect 보너스에만 반영 |
| `balanced` | `0.78` | `0.35` | `0.55` | 표준(기본): 발음 정확도 + 핵심 고저 방향 일치 |
| `strict` | `0.88` | `0.45` | `0.75` | 엄격: 원어민 수준 발음 + 정확한 악센트 핵 위치 |
| `master` | `0.90` | `0.50` | `0.80` | 마스터: 단문장 모드 권장 + 엄격한 발음·억양 |

---

## 4. 사전 스키마 (`data/lexicon_ja_en.json`)
```json
{
  "version": 1,
  "entries": [
    {
      "id": "minecraft:apple",
      "category": "food",
      "ko": "사과",
      "ja": {
        "kanji": "林檎",
        "display": "りんご",
        "kana": "りんご",
        "morae": ["り", "ん", "ご"],
        "accent_nucleus": 0,
        "contour": ["L", "H", "H"],
        "aliases": ["りんご", "リンゴ", "林檎"],
        "carrier_phrases": ["りんごです", "りんごをひろう"],
        "sentence": {
          "kanji": "りんごを 食べる",
          "kana": "りんごをたべる",
          "morae": ["り", "ん", "ご", "を", "た", "べ", "る"],
          "contour": ["L", "H", "H", "H", "L", "H", "L"],
          "ko": "사과를 먹는다"
        }
      },
      "en": {
        "word": "apple",
        "ipa": "/ˈæp.əl/",
        "stress_syllables": ["AP", "ple"],
        "primary_stress_index": 0,
        "sentence": {
          "text": "eat an apple",
          "ko": "사과를 먹는다"
        }
      }
    }
  ]
}
```
참고: `mobs`(크리퍼, 좀비 등 이벤트용) 및 `actions` 항목도 `"category": "mob"` / `"event"`로 같은 파일에 포함합니다.
