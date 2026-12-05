# KotobaCraft speech engine installer (Windows). Run install-windows.bat (double-click).
# Installs into %USERPROFILE%\.kotobacraft\speech-engine (override with KOTOBACRAFT_HOME). Safe to run again to update.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$Root = Split-Path -Parent $PSScriptRoot
$HomeDir = if ($env:KOTOBACRAFT_HOME) { $env:KOTOBACRAFT_HOME } else { Join-Path $env:USERPROFILE '.kotobacraft' }
$Engine = Join-Path $HomeDir 'speech-engine'
$Model = 'sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17'
Write-Host "== KotobaCraft 음성 엔진 설치 -> $Engine"

$uv = Get-Command uv -ErrorAction SilentlyContinue
if ($uv) { $UV = $uv.Source } else {
    $UV = Join-Path $env:USERPROFILE '.local\bin\uv.exe'
    if (-not (Test-Path $UV)) {
        Write-Host '== uv(파이썬 관리 도구) 설치 중...'
        powershell -NoProfile -ExecutionPolicy Bypass -Command "irm https://astral.sh/uv/install.ps1 | iex"
    }
}

New-Item -ItemType Directory -Force -Path $Engine | Out-Null
if (Test-Path (Join-Path $Engine 'src')) { Remove-Item -Recurse -Force (Join-Path $Engine 'src') }
Copy-Item -Recurse (Join-Path $Root 'speech-engine\src') $Engine
Copy-Item (Join-Path $Root 'speech-engine\pyproject.toml') $Engine

Write-Host '== 파이썬 3.12 환경 만드는 중 (처음엔 몇 분 걸려요)...'
$Py = Join-Path $Engine '.venv\Scripts\python.exe'
if (-not (Test-Path $Py)) { & $UV venv --python 3.12 (Join-Path $Engine '.venv'); if ($LASTEXITCODE) { throw 'uv venv 실패' } }
& $UV pip install --python $Py $Engine
if ($LASTEXITCODE) { throw '패키지 설치 실패' }

$ModelDir = Join-Path $Engine 'models'
if (-not (Test-Path (Join-Path $ModelDir "$Model\model.int8.onnx"))) {
    Write-Host '== 음성 인식 모델 다운로드 중 (약 160MB)...'
    New-Item -ItemType Directory -Force -Path $ModelDir | Out-Null
    $Archive = Join-Path $ModelDir "$Model.tar.bz2"
    $ProgressPreference = 'SilentlyContinue'
    Invoke-WebRequest -Uri "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$Model.tar.bz2" -OutFile $Archive
    tar -xjf $Archive -C $ModelDir
    if ($LASTEXITCODE) { throw '모델 압축 해제 실패' }
    Remove-Item $Archive
}

Write-Host '== 확인 중...'
& $Py -c "import kotoba_speech.server, sherpa_onnx; print('음성 엔진 OK')"
if ($LASTEXITCODE) { throw '음성 엔진 확인 실패' }

Add-Type -AssemblyName System.Speech
$ja = (New-Object System.Speech.Synthesis.SpeechSynthesizer).GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -eq 'ja-JP' }
if (-not $ja) {
    Write-Host ''
    Write-Host '참고: 일본어 음성(TTS)이 없어서 "원어민 발음 듣기"만 안 됩니다. 말하기 채점은 정상입니다.'
    Write-Host '      설정 > 시간 및 언어 > 음성 > 음성 추가 에서 "日本語" 를 설치하면 들을 수 있어요.'
}
Write-Host ''
Write-Host '완료! 이제 mods 폴더에 버전에 맞는 kotobacraft-*.jar 와 Fabric API 를 넣고 게임을 켜세요.'
