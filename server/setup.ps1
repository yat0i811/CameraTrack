# CameraTrack Server — 初回セットアップ (Windows PowerShell)
# 仮想環境を作成し、依存ライブラリをインストールします。

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$venvDir = Join-Path $PSScriptRoot ".venv"

Write-Host "=== CameraTrack Server Setup ===" -ForegroundColor Cyan

# Python バージョン確認
try {
    $pyVer = & python --version 2>&1
    Write-Host "Python: $pyVer" -ForegroundColor Green
} catch {
    Write-Host "Error: Python が見つかりません。Python 3.10 以上をインストールしてください。" -ForegroundColor Red
    exit 1
}

# 仮想環境の作成
if (Test-Path $venvDir) {
    Write-Host "既存の仮想環境が見つかりました: $venvDir" -ForegroundColor Yellow
    $ans = Read-Host "再作成しますか? [y/N]"
    if ($ans -match "^[yY]$") {
        Remove-Item -Recurse -Force $venvDir
    } else {
        Write-Host "既存の仮想環境を使用します。" -ForegroundColor Cyan
    }
}

if (-not (Test-Path $venvDir)) {
    Write-Host "仮想環境を作成中: $venvDir" -ForegroundColor Cyan
    python -m venv $venvDir
    Write-Host "仮想環境を作成しました。" -ForegroundColor Green
}

# pip のアップグレード
Write-Host "pip をアップグレード中..." -ForegroundColor Cyan
& "$venvDir\Scripts\python.exe" -m pip install --upgrade pip --quiet

# 依存ライブラリのインストール
Write-Host "依存ライブラリをインストール中..." -ForegroundColor Cyan
& "$venvDir\Scripts\pip.exe" install -r (Join-Path $PSScriptRoot "requirements.txt")

Write-Host ""
Write-Host "=== セットアップ完了 ===" -ForegroundColor Green
Write-Host "起動するには: .\start.ps1" -ForegroundColor Cyan
