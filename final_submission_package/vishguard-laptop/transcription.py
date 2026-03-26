from __future__ import annotations

import tempfile
from typing import Optional


def record_audio(seconds: int, sample_rate: int = 16000) -> str:
    try:
        import numpy as np
        import sounddevice as sd
        from scipy.io.wavfile import write
    except Exception as exc:
        raise RuntimeError(
            "Mic mode requires numpy, sounddevice, and scipy. Install requirements or use --text mode."
        ) from exc

    if seconds <= 0:
        raise ValueError("seconds must be positive")

    frames = int(seconds * sample_rate)
    audio = sd.rec(frames, samplerate=sample_rate, channels=1, dtype="float32")
    sd.wait()

    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        wav = np.int16(audio * 32767)
        write(tmp.name, sample_rate, wav)
        return tmp.name


def _transcribe_faster_whisper(path: str) -> Optional[str]:
    try:
        from faster_whisper import WhisperModel
    except Exception:
        return None

    model = WhisperModel("tiny", device="cpu", compute_type="int8")
    segments, _ = model.transcribe(path)
    text = " ".join(segment.text.strip() for segment in segments if segment.text.strip())
    return text or None


def _transcribe_openai_whisper(path: str) -> Optional[str]:
    try:
        import whisper
    except Exception:
        return None

    model = whisper.load_model("tiny")
    result = model.transcribe(path)
    text = result.get("text", "").strip()
    return text or None


def transcribe_audio(path: str) -> str:
    text = _transcribe_faster_whisper(path)
    if text:
        return text

    text = _transcribe_openai_whisper(path)
    if text:
        return text

    raise RuntimeError(
        "No whisper backend available. Install faster-whisper or openai-whisper, or use text mode."
    )
