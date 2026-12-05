"""Native-speaker sample audio. macOS: built-in `say` voices; Windows: SAPI via PowerShell."""
from pathlib import Path
import platform
import subprocess
import tempfile

MAC_VOICES = {"ja": "Kyoko", "en": "Samantha"}
WINDOWS_CULTURES = {"ja": "ja-JP", "en": "en-US"}

# Reads the text from stdin, picks an installed voice for the culture and writes 16 kHz mono 16-bit WAV.
WINDOWS_SCRIPT = r"""
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
$text = [Console]::In.ReadToEnd()
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$voice = $s.GetInstalledVoices() | Where-Object { $_.Enabled -and $_.VoiceInfo.Culture.Name -eq $env:KOTOBA_CULTURE } | Select-Object -First 1
if (-not $voice) { [Console]::Error.WriteLine("no $($env:KOTOBA_CULTURE) voice installed"); exit 3 }
$s.SelectVoice($voice.VoiceInfo.Name)
$s.Rate = [int]$env:KOTOBA_RATE
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$s.SetOutputToWaveFile($env:KOTOBA_OUT, $fmt)
$s.Speak($text)
$s.Dispose()
"""


class VoiceMissing(RuntimeError):
    """No voice for that language is installed (e.g. Windows without the Japanese speech pack)."""


def _sapi_rate(words_per_minute):
    # `say` uses words per minute (default 175); SAPI uses -10..10 with 0 as normal speed.
    return max(-10, min(10, round((int(words_per_minute) - 175) / 15)))


def speak(text, language, rate):
    system = platform.system()
    with tempfile.TemporaryDirectory() as temp:
        result = Path(temp) / "speech.wav"
        if system == "Darwin":
            source = Path(temp) / "speech.aiff"
            subprocess.run(["/usr/bin/say", "-v", MAC_VOICES[language], "-r", str(rate), "-o", str(source), "-f", "-"],
                           input=text.encode(), check=True, timeout=30)
            subprocess.run(["/usr/bin/afconvert", "-f", "WAVE", "-d", "LEI16@16000", "-c", "1", str(source), str(result)],
                           check=True, timeout=30)
        elif system == "Windows":
            import os
            env = dict(os.environ, KOTOBA_CULTURE=WINDOWS_CULTURES[language], KOTOBA_RATE=str(_sapi_rate(rate)),
                       KOTOBA_OUT=str(result))
            done = subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command", WINDOWS_SCRIPT],
                                  input=text.encode("utf-8"), env=env, capture_output=True, timeout=30)
            if done.returncode == 3:
                raise VoiceMissing(f"{WINDOWS_CULTURES[language]} voice not installed")
            if done.returncode != 0:
                raise RuntimeError(done.stderr.decode(errors="replace"))
        else:
            raise VoiceMissing(f"text-to-speech is not supported on {system}")
        return result.read_bytes()
