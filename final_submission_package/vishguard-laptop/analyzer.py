from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Dict, List, Tuple

from llm_classifier import classify_with_hf, classify_with_openai

SCAM_TYPE_KEYWORDS: Dict[str, Dict[str, float]] = {
    "bank otp theft": {
        "otp": 2.0,
        "one time password": 2.0,
        "verification code": 2.0,
        "bank": 1.4,
        "account blocked": 1.6,
        "debit card": 1.2,
    },
    "refund": {
        "refund": 2.0,
        "credited": 1.1,
        "reverse payment": 1.3,
        "chargeback": 1.2,
        "cancel subscription": 1.2,
    },
    "tech support": {
        "microsoft": 1.2,
        "tech support": 2.0,
        "remote access": 2.2,
        "anydesk": 2.0,
        "teamviewer": 2.0,
        "virus": 1.2,
    },
    "gov impersonation": {
        "irs": 2.0,
        "social security": 2.0,
        "police": 1.3,
        "legal action": 1.4,
        "warrant": 1.5,
        "government": 1.2,
    },
    "delivery": {
        "delivery": 1.6,
        "package": 1.6,
        "courier": 1.3,
        "address confirmation": 1.4,
        "shipping issue": 1.4,
    },
}

RED_FLAG_KEYWORDS: Dict[str, List[str]] = {
    "asks_for_otp": ["otp", "verification code", "share the code", "tell me the code"],
    "asks_for_payment": ["pay now", "payment", "transfer now", "upi", "wire"],
    "asks_for_giftcards": ["gift card", "itunes card", "amazon card"],
    "asks_for_crypto": ["bitcoin", "crypto", "usdt", "wallet address"],
    "asks_for_remote_access": ["anydesk", "teamviewer", "remote access", "screen share"],
    "requests_personal_info": ["ssn", "social security number", "date of birth", "card number"],
}

PRESSURE_KEYWORDS: Dict[str, List[str]] = {
    "urgency": ["immediately", "right now", "urgent", "within 5 minutes", "asap"],
    "threats": ["account will be blocked", "arrest", "legal action", "penalty", "suspended"],
    "authority": ["this is the bank", "official", "compliance team", "government department"],
    "secrecy": ["do not tell anyone", "keep this confidential", "stay on the line", "don't disconnect"],
}


@dataclass
class AnalysisResult:
    call_risk: float
    scam_type: str
    red_flags: List[str]
    pressure_tactics: List[str]
    pressure_score: float
    summary: str
    reasons: List[str]
    timestamp: str


_DEF_WORD_BOUNDARY = re.compile(r"\W+")


def _normalize_text(text: str) -> str:
    return " ".join(text.lower().split())


def _contains_phrase(text: str, phrase: str) -> bool:
    if " " in phrase:
        return phrase in text
    tokens = _DEF_WORD_BOUNDARY.split(text)
    return phrase in tokens


def _weighted_matches(text: str, weighted_dict: Dict[str, float]) -> Tuple[float, List[str]]:
    score = 0.0
    hits: List[str] = []
    for phrase, weight in weighted_dict.items():
        if _contains_phrase(text, phrase):
            score += weight
            hits.append(phrase)
    return score, hits


def _binary_matches(text: str, phrases: List[str]) -> bool:
    return any(_contains_phrase(text, phrase) for phrase in phrases)


def _analyze_text_rules(text: str) -> AnalysisResult:
    cleaned = _normalize_text(text)

    scam_scores: Dict[str, float] = {}
    scam_hits: Dict[str, List[str]] = {}
    for scam_type, keywords in SCAM_TYPE_KEYWORDS.items():
        score, hits = _weighted_matches(cleaned, keywords)
        scam_scores[scam_type] = score
        scam_hits[scam_type] = hits

    best_scam = max(scam_scores.items(), key=lambda x: x[1])
    if best_scam[1] <= 1.5:
        scam_type = "unknown"
    else:
        scam_type = best_scam[0]

    red_flags = [flag for flag, phrases in RED_FLAG_KEYWORDS.items() if _binary_matches(cleaned, phrases)]
    pressure_tactics = [tactic for tactic, phrases in PRESSURE_KEYWORDS.items() if _binary_matches(cleaned, phrases)]

    pressure_score = min(1.0, round(len(pressure_tactics) / 4.0 + (0.1 if "urgency" in pressure_tactics else 0.0), 3))

    risk = 0.05
    risk += min(0.45, len(red_flags) * 0.15)
    risk += min(0.25, len(pressure_tactics) * 0.08)
    if scam_type != "unknown":
        risk += min(0.25, best_scam[1] * 0.04)
    call_risk = round(min(1.0, risk), 3)

    reasons: List[Tuple[float, str]] = []
    for flag in red_flags:
        reasons.append((0.15, f"red_flag:{flag}"))
    for tactic in pressure_tactics:
        reasons.append((0.08, f"pressure:{tactic}"))
    if scam_type != "unknown":
        top_hits = ", ".join(scam_hits[scam_type][:2])
        reasons.append((0.2, f"scam_pattern:{scam_type} ({top_hits})"))

    reasons_sorted = [item[1] for item in sorted(reasons, key=lambda x: x[0], reverse=True)[:3]]

    if red_flags:
        summary = (
            f"Likely {scam_type} pattern with {len(red_flags)} red flags and "
            f"{len(pressure_tactics)} pressure tactics detected."
        )
    else:
        summary = "Low suspicious intent detected from the transcript; no direct scam asks were found."

    return AnalysisResult(
        call_risk=call_risk,
        scam_type=scam_type,
        red_flags=red_flags,
        pressure_tactics=pressure_tactics,
        pressure_score=pressure_score,
        summary=summary,
        reasons=reasons_sorted,
        timestamp=datetime.now(timezone.utc).isoformat(),
    )


def analyze_text(text: str, mode: str = "auto") -> AnalysisResult:
    mode = mode.lower().strip()
    if mode == "llm":
        mode = "llm_openai"
    if mode not in {"auto", "rule", "llm_hf", "llm_openai"}:
        raise ValueError("mode must be one of: auto, rule, llm_hf, llm_openai")

    if mode == "auto":
        try:
            llm = classify_with_hf(text)
            return AnalysisResult(
                call_risk=llm["call_risk"],
                scam_type=llm["scam_type"],
                red_flags=llm["red_flags"],
                pressure_tactics=llm["pressure_tactics"],
                pressure_score=llm["pressure_score"],
                summary=llm["summary"],
                reasons=llm["reasons"][:3],
                timestamp=datetime.now(timezone.utc).isoformat(),
            )
        except Exception:
            return _analyze_text_rules(text)

    if mode == "llm_hf":
        llm = classify_with_hf(text)
        return AnalysisResult(
            call_risk=llm["call_risk"],
            scam_type=llm["scam_type"],
            red_flags=llm["red_flags"],
            pressure_tactics=llm["pressure_tactics"],
            pressure_score=llm["pressure_score"],
            summary=llm["summary"],
            reasons=llm["reasons"][:3],
            timestamp=datetime.now(timezone.utc).isoformat(),
        )

    if mode == "llm_openai":
        llm = classify_with_openai(text)
        return AnalysisResult(
            call_risk=llm["call_risk"],
            scam_type=llm["scam_type"],
            red_flags=llm["red_flags"],
            pressure_tactics=llm["pressure_tactics"],
            pressure_score=llm["pressure_score"],
            summary=llm["summary"],
            reasons=llm["reasons"][:3],
            timestamp=datetime.now(timezone.utc).isoformat(),
        )

    return _analyze_text_rules(text)
