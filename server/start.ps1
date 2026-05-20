# CameraTrack Server — 起動スクリプト (Windows PowerShell)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$venvDir  = Join-Path $PSScriptRoot ".venv"
$python   = Join-Path $venvDir "Scripts\python.exe"
$script   = Join-Path $PSScriptRoot "server.py"

if (-not (Test-Path $python)) {
    Write-Host "仮想環境が見つかりません。先に setup.ps1 を実行してください。" -ForegroundColor Red
    exit 1
}

Write-Host "CameraTrack Server を起動しています..." -ForegroundColor Cyan
& $python $script
