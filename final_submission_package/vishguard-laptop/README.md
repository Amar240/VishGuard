# vishguard-laptop

Laptop-side MVP for generating `Call Intelligence` JSON for VishGuard Android demos.

## Features
- `TEXT` mode: analyze pasted transcript deterministically.
- `MIC` mode: record default mic for N seconds, transcribe using whisper backend, then analyze.
- FastAPI endpoints:
  - `POST /analyze_text`
  - `POST /analyze_mic`
- Output fields:
  - `call_risk` (0..1)
  - `scam_type`
  - `red_flags`
  - `pressure_tactics`
  - `pressure_score`
  - `summary`
  - `reasons` (top 3 triggers)
  - `timestamp`


LLM modes:
- `auto`: tries Hugging Face LLM first, then falls back to rule engine
- `llm_hf`: Hugging Face LLM only
- `llm_openai` (or `llm`): OpenAI LLM only
- `rule`: deterministic rule engine only

## Quick start
```bash
cd /Users/dhanushmarreddi/Desktop/SPAM_call/vishguard-laptop
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

Optional mic mode dependencies:
```bash
pip install -r requirements-mic.txt
```

## CLI
```bash
python main.py --text "This is the bank, share OTP immediately"
python main.py --mic 12
python main.py --text "This is the bank, share OTP immediately" --android-json --copy
python main.py --mic 12 --android-json --copy
python main.py --text "share otp now" --mode llm_hf
```

`--android-json` prints only the fields required by the Android import screen.
`--copy` copies that JSON to clipboard on macOS so you can paste directly into the phone app.

## API server
```bash
python main.py --serve --host 127.0.0.1 --port 8000
```

For phone-to-laptop automation on same Wi-Fi, run:
```bash
python main.py --serve --host 0.0.0.0 --port 8000
```

Example request:
```bash
curl -X POST http://127.0.0.1:8000/analyze_text \
  -H 'Content-Type: application/json' \
  -d '{"text":"This is the bank, share OTP right now"}'
```

Automation endpoints for Android app:
- `POST /analyze_mic` with `{"seconds": 12}` to trigger laptop mic analysis
- `GET /latest_call_intel` to fetch Android-ready JSON
- `POST /start_live_mic` with `{"chunk_seconds": 12, "mode": "auto"}` to start continuous chunked analysis
- `POST /stop_live_mic` to stop continuous chunked analysis when call ends
- `GET /live_status` for running/error state

## Notes / limitations
- Mic mode requires working local audio input and `sounddevice` support.
- Transcription requires either `faster-whisper` or `openai-whisper`.
- If transcription dependencies are unavailable, use `--text` mode for guaranteed demo reliability.
