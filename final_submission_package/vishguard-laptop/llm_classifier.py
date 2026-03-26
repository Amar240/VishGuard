from __future__ import annotations

import json
import os
from typing import Any, Dict
from urllib import request, error

_ALLOWED_SCAM_TYPES = {
    "bank otp theft",
    "refund",
    "tech support",
    "gov impersonation",
    "delivery",
    "unknown",
}
_ALLOWED_RED_FLAGS = {
    "asks_for_otp",
    "asks_for_payment",
    "asks_for_giftcards",
    "asks_for_crypto",
    "asks_for_remote_access",
    "requests_personal_info",
}
_ALLOWED_PRESSURE = {
    "urgency",
    "threats",
    "authority",
    "secrecy",
}


def classify_with_openai(text: str) -> Dict[str, Any]:
    api_key = os.getenv("OPENAI_API_KEY", "").strip()
    if not api_key:
        raise RuntimeError("OPENAI_API_KEY is not set")

    model = os.getenv("OPENAI_MODEL", "gpt-4o-mini")

    prompt = (
        "You are a vishing detection classifier. "
        "Return strict JSON only with keys: "
        "call_risk, scam_type, red_flags, pressure_tactics, pressure_score, summary, reasons. "
        "Rules: call_risk and pressure_score are floats 0..1. "
        "scam_type must be one of: bank otp theft, refund, tech support, gov impersonation, delivery, unknown. "
        "red_flags must contain only: asks_for_otp, asks_for_payment, asks_for_giftcards, asks_for_crypto, asks_for_remote_access, requests_personal_info. "
        "pressure_tactics must contain only: urgency, threats, authority, secrecy. "
        "reasons must be up to 3 short grounded triggers from the transcript."
    )

    payload = {
        "model": model,
        "response_format": {"type": "json_object"},
        "messages": [
            {"role": "system", "content": prompt},
            {"role": "user", "content": text},
        ],
        "temperature": 0,
    }

    req = request.Request(
        "https://api.openai.com/v1/chat/completions",
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}",
        },
        method="POST",
    )

    try:
        with request.urlopen(req, timeout=45) as resp:
            body = resp.read().decode("utf-8")
    except error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="ignore")
        raise RuntimeError(f"LLM HTTP {exc.code}: {detail}") from exc
    except Exception as exc:
        raise RuntimeError(f"LLM request failed: {exc}") from exc

    try:
        outer = json.loads(body)
        content = outer["choices"][0]["message"]["content"]
        parsed = json.loads(content)
    except Exception as exc:
        raise RuntimeError("Invalid LLM response format") from exc

    return _sanitize(parsed)


def classify_with_hf(text: str) -> Dict[str, Any]:
    token = os.getenv("HF_TOKEN", "").strip() or os.getenv("HUGGINGFACE_HUB_TOKEN", "").strip()
    if not token:
        raise RuntimeError("HF_TOKEN (or HUGGINGFACE_HUB_TOKEN) is not set")

    model = os.getenv("HF_MODEL", "HuggingFaceH4/zephyr-7b-beta")
    prompt = (
        "You are a vishing detection classifier. "
        "Return strict JSON only with keys: "
        "call_risk, scam_type, red_flags, pressure_tactics, pressure_score, summary, reasons. "
        "Rules: call_risk and pressure_score are floats 0..1. "
        "scam_type must be one of: bank otp theft, refund, tech support, gov impersonation, delivery, unknown. "
        "red_flags must contain only: asks_for_otp, asks_for_payment, asks_for_giftcards, asks_for_crypto, asks_for_remote_access, requests_personal_info. "
        "pressure_tactics must contain only: urgency, threats, authority, secrecy. "
        "reasons must be up to 3 short grounded triggers from the transcript."
    )

    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": prompt},
            {"role": "user", "content": text},
        ],
        "temperature": 0,
        "max_tokens": 300,
    }
    req = request.Request(
        "https://router.huggingface.co/v1/chat/completions",
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {token}",
        },
        method="POST",
    )

    try:
        with request.urlopen(req, timeout=60) as resp:
            body = resp.read().decode("utf-8")
    except error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="ignore")
        raise RuntimeError(f"HF HTTP {exc.code}: {detail}") from exc
    except Exception as exc:
        raise RuntimeError(f"HF request failed: {exc}") from exc

    parsed_json: Dict[str, Any] | None = None
    try:
        raw = json.loads(body)
        content = str(raw["choices"][0]["message"]["content"])
        # Extract JSON object even if wrapped with markdown/text.
        start = content.find("{")
        end = content.rfind("}")
        if start >= 0 and end > start:
            parsed_json = json.loads(content[start : end + 1])
    except Exception as exc:
        raise RuntimeError(f"HF response parse failed: {exc}") from exc

    if not isinstance(parsed_json, dict):
        raise RuntimeError("HF model did not return valid JSON object content")
    return _sanitize(parsed_json)


def _sanitize(parsed: Dict[str, Any]) -> Dict[str, Any]:
    risk = float(parsed.get("call_risk", 0.0))
    pressure_score = float(parsed.get("pressure_score", 0.0))

    scam_type = str(parsed.get("scam_type", "unknown")).strip().lower()
    if scam_type not in _ALLOWED_SCAM_TYPES:
        scam_type = "unknown"

    red_flags = [
        str(x).strip().lower() for x in parsed.get("red_flags", []) if str(x).strip().lower() in _ALLOWED_RED_FLAGS
    ]
    pressure_tactics = [
        str(x).strip().lower() for x in parsed.get("pressure_tactics", []) if str(x).strip().lower() in _ALLOWED_PRESSURE
    ]

    summary = str(parsed.get("summary", "No summary provided")).strip()[:280]
    reasons = [str(x).strip()[:80] for x in parsed.get("reasons", []) if str(x).strip()][:3]

    return {
        "call_risk": max(0.0, min(1.0, round(risk, 3))),
        "scam_type": scam_type,
        "red_flags": list(dict.fromkeys(red_flags)),
        "pressure_tactics": list(dict.fromkeys(pressure_tactics)),
        "pressure_score": max(0.0, min(1.0, round(pressure_score, 3))),
        "summary": summary,
        "reasons": reasons,
    }
