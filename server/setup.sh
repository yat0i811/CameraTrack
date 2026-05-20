#!/usr/bin/env bash
# CameraTrack Server — 初回セットアップ (macOS / Linux)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
VENV_DIR="$SCRIPT_DIR/.venv"

echo "=== CameraTrack Server Setup ==="

# Python 確認
if ! command -v python3 &>/dev/null; then
    echo "Error: python3 が見つかりません。Python 3.10 以上をインストールしてください。" >&2
    exit 1
fi
echo "Python: $(python3 --version)"

# 仮想環境の作成
if [ -d "$VENV_DIR" ]; then
    echo "既存の仮想環境が見つかりました: $VENV_DIR"
    read -rp "再作成しますか? [y/N] " ans
    if [[ "$ans" =~ ^[yY]$ ]]; then
        rm -rf "$VENV_DIR"
    else
        echo "既存の仮想環境を使用します。"
    fi
fi

if [ ! -d "$VENV_DIR" ]; then
    echo "仮想環境を作成中: $VENV_DIR"
    python3 -m venv "$VENV_DIR"
    echo "仮想環境を作成しました。"
fi

# pip アップグレード
echo "pip をアップグレード中..."
"$VENV_DIR/bin/python" -m pip install --upgrade pip --quiet

# 依存ライブラリのインストール
echo "依存ライブラリをインストール中..."
"$VENV_DIR/bin/pip" install -r "$SCRIPT_DIR/requirements.txt"

echo ""
echo "=== セットアップ完了 ==="
echo "起動するには: ./start.sh"
