from __future__ import annotations

import argparse
import json
import subprocess
import sys

from analyzer import analyze_text
from transcription import record_audio, transcribe_audio


def to_android_payload(result: dict) -> dict:
    return {
        "call_risk": result["call_risk"],
        "scam_type": result["scam_type"],
        "red_flags": result["red_flags"],
        "pressure_tactics": result["pressure_tactics"],
        "pressure_score": result["pressure_score"],
        "summary": result["summary"],
        "timestamp": result["timestamp"],
    }


def maybe_copy_to_clipboard(text: str) -> bool:
    # macOS clipboard helper for faster demo flow.
    if sys.platform != "darwin":
        return False
    try:
        subprocess.run(["pbcopy"], input=text.encode("utf-8"), check=True)
        return True
    except Exception:
        return False


def run_cli() -> None:
    parser = argparse.ArgumentParser(description="VishGuard laptop analyzer")
    parser.add_argument("--mic", type=int, help="Record from mic for N seconds and analyze")
    parser.add_argument("--text", type=str, help="Analyze direct transcript text")
    parser.add_argument("--serve", action="store_true", help="Start FastAPI server")
    parser.add_argument(
        "--mode",
        type=str,
        default="auto",
        choices=["auto", "rule", "llm_hf", "llm_openai", "llm"],
        help="Analyzer mode: auto (HF->rules), rule, llm_hf, llm_openai, or llm(alias openai)"
    )
    parser.add_argument(
        "--android-json",
        action="store_true",
        help="Print only Android import JSON fields"
    )
    parser.add_argument(
        "--copy",
        action="store_true",
        help="Copy output JSON to clipboard (macOS)"
    )
    parser.add_argument("--host", type=str, default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8000)

    args = parser.parse_args()

    if args.serve:
        try:
            import uvicorn
        except Exception as exc:
            raise RuntimeError("uvicorn is required for --serve mode") from exc
        uvicorn.run("api:app", host=args.host, port=args.port, reload=False)
        return

    if args.text:
        raw = analyze_text(args.text, mode=args.mode).__dict__
        payload = to_android_payload(raw) if args.android_json else raw
        output = json.dumps(payload, indent=2)
        print(output)
        if args.copy and maybe_copy_to_clipboard(output):
            print("\nCopied JSON to clipboard.")
        return

    if args.mic:
        wav_path = record_audio(args.mic)
        transcript = transcribe_audio(wav_path)
        raw = analyze_text(transcript, mode=args.mode).__dict__
        raw["transcript"] = transcript
        payload = to_android_payload(raw) if args.android_json else raw
        output = json.dumps(payload, indent=2)
        print(output)
        if args.copy and maybe_copy_to_clipboard(output):
            print("\nCopied JSON to clipboard.")
        return

    parser.error("Provide one mode: --text, --mic, or --serve")


if __name__ == "__main__":
    run_cli()
