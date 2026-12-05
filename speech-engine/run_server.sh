#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec .venv/bin/python -m uvicorn kotoba_speech.server:app --host 127.0.0.1 --port 28765
