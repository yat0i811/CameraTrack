#!/usr/bin/env bash
# CameraTrack Server — 起動スクリプト (macOS / Linux)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
VENV_PYTHON="$SCRIPT_DIR/.venv/bin/python"

if [ ! -f "$VENV_PYTHON" ]; then
    echo "仮想環境が見つかりません。先に setup.sh を実行してください。" >&2
    exit 1
fi

echo "CameraTrack Server を起動しています..."
exec "$VENV_PYTHON" "$SCRIPT_DIR/server.py"
