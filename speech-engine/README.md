# KotobaCraft local speech sidecar

From this directory run `./run_server.sh`. The service binds to `127.0.0.1:28765`. See [the IPC contract](../CONTRACTS.md) for requests and responses. Check readiness with `curl -s http://127.0.0.1:28765/health`. Run `.venv/bin/python -m pytest -q` for unit tests and live HTTP tests using macOS Kyoko and Samantha.

## Recreate the local installation

```sh
/opt/homebrew/bin/python3.12 -m venv .venv
.venv/bin/python -m pip install -e '.[test]'
mkdir -p models
(
  cd models
  model=sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17
  curl -fL --retry 3 "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$model.tar.bz2" -o "$model.tar.bz2" &&
    tar xjf "$model.tar.bz2" && rm "$model.tar.bz2"
)
```

Once installed, ASR, scoring and TTS work offline. The first utterance in each language loads its recognizer. The bundled model license is in its cache directory. [Sherpa-ONNX SenseVoice model documentation](https://k2-fsa.github.io/sherpa/onnx/sense-voice/pretrained.html)

## Interpreting scores

SenseVoice transcribes the waveform before scoring compares it with the requested target and aliases. Pronunciation scores estimate agreement with the transcript at phoneme and mora level. The acoustic pitch path measures voiced F0 in Praat and removes noise bursts and octave jumps (voiceless onsets such as く/し otherwise read as a very high first mora). It normalizes by the speaker median and places mora boundaries uniformly over the utterance's intensity span. These are approximate boundaries. For Japanese words, every possible accent nucleus is fitted to the F0 as a smoothed H/L template plus declination, and the target must fit better than its best rival. A clear win scores high, an even fit scores about 0.6 (passes `balanced`, fails `strict`), and a clearly better wrong nucleus fails. Nuclei on a dependent mora (ん, ー, っ, long-vowel or diphthong tail) are not competitors: the fall after a heavy syllable runs through that mora (ダイヤモ\ンド). When only the final mora differs (unaccented vs final-mora accent), phrase-final lowering hides the contrast, so it is scored as a tie unless the evidence is strong. Sentences use the per-mora direction check. Isolated final-accented words share the audible within-word pattern of their unaccented counterparts. An isolated single mora supplies no between-mora pitch evidence.

Short words are decoded several times with different silence padding, and the hypothesis that best matches the target or an alias is scored. The scorer also tolerates SenseVoice spelling quirks: は/へ for /wa/ and /e/, an echoed final kana (羽ね), and digits (8 = はち). `$KOTOBA_LEXICON` overrides the lexicon path; without `../data` the engine still runs, minus accent variants and lexicon stress.

Known limit: macOS Kyoko realizes some isolated unaccented two-mora words (うし, みず) and クッキー with a contour that fits a different nucleus, so those fail `balanced`.

English stress uses relative pitch and intensity over estimated syllable intervals. Word challenges use the lexicon's stressed syllable when the ID and word match. Sentence challenges derive lexical stress from CMUdict. A word may transcribe exactly and receive a lower pitch score.

The fallback recorder opens the default input on the first recording request. After stopping, it retains the most recent 400 ms for the next start. The first recording therefore begins when the device opens. The recording buffer holds up to 25 seconds. macOS manages microphone permissions for the launching process.
