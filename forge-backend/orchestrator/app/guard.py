from __future__ import annotations

import re

_DESTRUCTIVE_RULES: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\brm\s+(-[a-zA-Z]*r[a-zA-Z]*f|-[a-zA-Z]*f[a-zA-Z]*r|--recursive)\b", re.I), "Recursive deletion"),
    (re.compile(r"\bgit\s+push\b.*(--force|-f\b|--force-with-lease)", re.I), "Force-push rewrites shared git history"),
    (re.compile(r"\bdrop\s+(table|database|schema)\b", re.I), "Destructive SQL DDL"),
    (re.compile(r"\bsystemctl\s+(restart|stop|disable)\b", re.I), "Service lifecycle mutation"),
    (re.compile(r"\bterraform\s+destroy\b", re.I), "Infrastructure teardown"),
    (re.compile(r"\bchmod\s+-R\s+777\b", re.I), "Unsafe recursive permissions"),
]


def check_command(command: str) -> tuple[bool, str | None]:
    trimmed = command.strip()
    if not trimmed:
        return False, None
    for pattern, reason in _DESTRUCTIVE_RULES:
        if pattern.search(trimmed):
            return True, reason
    return False, None
