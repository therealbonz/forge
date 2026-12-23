from __future__ import annotations

import os
import re

_HUNK_RE = re.compile(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@")


def parse_unified_diff(diff_text: str, max_files: int = 8, max_lines_per_file: int = 120) -> list[dict]:
    """Converts multi-file `git diff --no-color` output into Forge DiffFile dicts."""
    if not (diff_text or "").strip():
        return []

    files: list[dict] = []
    current_path: str | None = None
    lines: list[dict] = []
    additions = 0
    deletions = 0
    old_ln = 0
    new_ln = 0
    in_hunk = False

    def flush() -> None:
        nonlocal current_path, lines, additions, deletions, in_hunk
        if current_path and lines:
            files.append({
                "id": os.path.basename(current_path),
                "path": current_path,
                "additions": additions,
                "deletions": deletions,
                "lines": lines,
            })
        current_path = None
        lines = []
        additions = 0
        deletions = 0
        in_hunk = False

    for raw in diff_text.splitlines():
        if raw.startswith("diff --git "):
            flush()
            if len(files) >= max_files:
                break
            parts = raw.split(" ")
            if len(parts) >= 4:
                b_part = parts[3]
                current_path = b_part[2:] if b_part.startswith("b/") else b_part
            continue

        if raw.startswith("+++ ") and current_path is None:
            candidate = raw[4:].strip()
            if candidate != "/dev/null":
                current_path = candidate[2:] if candidate.startswith("b/") else candidate
            continue

        m = _HUNK_RE.match(raw)
        if m:
            old_ln = int(m.group(1))
            new_ln = int(m.group(2))
            in_hunk = True
            continue

        if not in_hunk or current_path is None:
            continue
        if len(lines) >= max_lines_per_file:
            continue
        if raw.startswith("\\ No newline"):
            continue

        if raw.startswith("+") and not raw.startswith("+++"):
            additions += 1
            lines.append({"lineNumber": str(new_ln), "type": "ADDED", "content": raw})
            new_ln += 1
        elif raw.startswith("-") and not raw.startswith("---"):
            deletions += 1
            lines.append({"lineNumber": str(old_ln), "type": "REMOVED", "content": raw})
            old_ln += 1
        else:
            lines.append({"lineNumber": str(new_ln), "type": "CONTEXT", "content": raw})
            old_ln += 1
            new_ln += 1

    flush()
    return files
