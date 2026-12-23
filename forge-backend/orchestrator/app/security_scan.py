from __future__ import annotations

import re

_SECRET_RULES: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\bgh[pousr]_[A-Za-z0-9]{20,}\b"), "Possible GitHub token"),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b"), "Possible fine-grained GitHub PAT"),
    (re.compile(r"\bsk-[A-Za-z0-9\-_]{20,}\b"), "Possible OpenAI/API secret key"),
    (re.compile(r"\bAKIA[0-9A-Z]{16}\b"), "Possible AWS access key"),
    (re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"), "Private key block detected"),
    (re.compile(r"(?i)\b(api_key|secret_key|password)\s*=\s*[\"'][^\"']{8,}[\"']"), "Hardcoded credential assignment"),
]


def scan_diff_for_secrets(diff_text: str) -> list[str]:
    findings: list[str] = []
    for raw in (diff_text or "").splitlines():
        if not raw.startswith("+") or raw.startswith("+++"):
            continue
        for pattern, label in _SECRET_RULES:
            if pattern.search(raw) and label not in findings:
                findings.append(label)
    return findings
