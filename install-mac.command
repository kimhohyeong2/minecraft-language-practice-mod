#!/bin/sh
# KotobaCraft speech engine installer (macOS). Double-click, or run: sh install-mac.command
# Installs into ~/.kotobacraft/speech-engine (override with KOTOBACRAFT_HOME). Safe to run again to update.
set -eu
cd "$(dirname "$0")"
HOME_DIR="${KOTOBACRAFT_HOME:-$HOME/.kotobacraft}"
ENGINE="$HOME_DIR/speech-engine"
MODEL=sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17
echo "== KotobaCraft 음성 엔진 설치 → $ENGINE"

if ! command -v uv >/dev/null 2>&1 && ! test -x "$HOME/.local/bin/uv"; then
    echo "== uv(파이썬 관리 도구) 설치 중..."
    curl -LsSf https://astral.sh/uv/install.sh | sh
fi
UV=$(command -v uv 2>/dev/null || echo "$HOME/.local/bin/uv")

mkdir -p "$ENGINE"
rm -rf "$ENGINE/src"
cp -R speech-engine/src speech-engine/pyproject.toml "$ENGINE/"
cp speech-engine/run_server.sh "$ENGINE/" 2>/dev/null || true

echo "== 파이썬 3.12 환경 만드는 중 (처음엔 몇 분 걸려요)..."
test -x "$ENGINE/.venv/bin/python" || "$UV" venv --python 3.12 "$ENGINE/.venv"
"$UV" pip install --python "$ENGINE/.venv/bin/python" "$ENGINE"

if ! test -f "$ENGINE/models/$MODEL/model.int8.onnx"; then
    echo "== 음성 인식 모델 다운로드 중 (약 160MB)..."
    mkdir -p "$ENGINE/models"
    curl -fL --retry 3 "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$MODEL.tar.bz2" -o "$ENGINE/models/$MODEL.tar.bz2"
    tar xjf "$ENGINE/models/$MODEL.tar.bz2" -C "$ENGINE/models"
    rm -f "$ENGINE/models/$MODEL.tar.bz2"
fi

echo "== 확인 중..."
"$ENGINE/.venv/bin/python" -c "import kotoba_speech.server, sherpa_onnx; print('음성 엔진 OK')"
echo
echo "완료! 이제 mods 폴더에 버전에 맞는 kotobacraft-*.jar 와 Fabric API 를 넣고 게임을 켜세요."
echo "(게임 안에서 처음 말할 때 마이크 권한을 허용하세요.)"
