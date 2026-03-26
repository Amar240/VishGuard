from __future__ import annotations

from threading import Event, Lock, Thread

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

from analyzer import analyze_text
from transcription import record_audio, transcribe_audio

app = FastAPI(title="VishGuard Laptop API", version="1.0.0")


class AnalyzeTextRequest(BaseModel):
    text: str = Field(..., min_length=1)
    mode: str = Field(default="auto", pattern="^(auto|rule|llm|llm_hf|llm_openai)$")


class AnalyzeMicRequest(BaseModel):
    seconds: int = Field(default=12, ge=1, le=60)
    mode: str = Field(default="auto", pattern="^(auto|rule|llm|llm_hf|llm_openai)$")


class StartLiveMicRequest(BaseModel):
    chunk_seconds: int = Field(default=12, ge=8, le=60)
    mode: str = Field(default="auto", pattern="^(auto|rule|llm|llm_hf|llm_openai)$")


def _to_android_payload(result: dict) -> dict:
    payload = {
        "call_risk": result["call_risk"],
        "scam_type": result["scam_type"],
        "red_flags": result["red_flags"],
        "pressure_tactics": result["pressure_tactics"],
        "pressure_score": result["pressure_score"],
        "summary": result["summary"],
        "timestamp": result["timestamp"],
    }
    transcript = result.get("transcript")
    if isinstance(transcript, str) and transcript.strip():
        payload["transcript"] = transcript.strip()
    return payload


_latest_lock = Lock()
_latest_android_payload: dict | None = None
_live_lock = Lock()
_live_thread: Thread | None = None
_live_stop_event: Event | None = None
_live_running = False
_live_last_error = ""


def _set_latest(payload: dict) -> None:
    global _latest_android_payload
    with _latest_lock:
        _latest_android_payload = payload


def _get_latest() -> dict | None:
    with _latest_lock:
        return _latest_android_payload


def _set_live_state(running: bool, last_error: str = "") -> None:
    global _live_running, _live_last_error
    with _live_lock:
        _live_running = running
        _live_last_error = last_error


def _live_loop(chunk_seconds: int, mode: str, stop_event: Event) -> None:
    _set_live_state(True, "")
    try:
        while not stop_event.is_set():
            try:
                wav_path = record_audio(chunk_seconds)
                transcript = transcribe_audio(wav_path)
                result = analyze_text(transcript, mode=mode)
                payload = result.__dict__.copy()
                payload["transcript"] = transcript
                _set_latest(_to_android_payload(payload))
            except Exception as exc:
                _set_live_state(True, str(exc))
    finally:
        _set_live_state(False, _live_last_error)


@app.post("/analyze_text")
def analyze_text_endpoint(req: AnalyzeTextRequest):
    try:
        result = analyze_text(req.text, mode=req.mode)
        payload = result.__dict__.copy()
        payload["transcript"] = req.text
        _set_latest(_to_android_payload(payload))
        return payload
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.post("/analyze_mic")
def analyze_mic_endpoint(req: AnalyzeMicRequest):
    try:
        wav_path = record_audio(req.seconds)
        transcript = transcribe_audio(wav_path)
        result = analyze_text(transcript, mode=req.mode)
        payload = result.__dict__.copy()
        payload["transcript"] = transcript
        _set_latest(_to_android_payload(payload))
        return payload
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.get("/latest_call_intel")
def latest_call_intel_endpoint():
    payload = _get_latest()
    if payload is None:
        raise HTTPException(status_code=404, detail="No call intelligence yet")
    return payload


@app.post("/start_live_mic")
def start_live_mic_endpoint(req: StartLiveMicRequest):
    global _live_thread, _live_stop_event
    with _live_lock:
        if _live_running and _live_thread is not None and _live_thread.is_alive():
            return {"status": "already_running", "chunk_seconds": req.chunk_seconds, "mode": req.mode}
        _live_stop_event = Event()
        _live_thread = Thread(
            target=_live_loop,
            args=(req.chunk_seconds, req.mode, _live_stop_event),
            daemon=True,
        )
        _live_thread.start()
    return {"status": "started", "chunk_seconds": req.chunk_seconds, "mode": req.mode}


@app.post("/stop_live_mic")
def stop_live_mic_endpoint():
    global _live_thread, _live_stop_event
    with _live_lock:
        if _live_stop_event is not None:
            _live_stop_event.set()
        thread_ref = _live_thread
    if thread_ref is not None:
        thread_ref.join(timeout=3)
    _set_live_state(False, _live_last_error)
    return {"status": "stopped", "last_error": _live_last_error}


@app.get("/live_status")
def live_status_endpoint():
    with _live_lock:
        running = _live_running
        err = _live_last_error
    return {"running": running, "last_error": err}
