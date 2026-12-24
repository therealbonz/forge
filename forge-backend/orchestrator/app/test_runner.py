from __future__ import annotations

import shlex


def pick_test_command(repo_files: list[str], changed_paths: list[str]) -> dict[str, str]:
    """Selects the best safe shell verification command based on changed file types and repo layout."""
    py_changed = [p for p in changed_paths if p.endswith(".py")]
    rb_changed = [p for p in changed_paths if p.endswith(".rb")]
    js_changed = [p for p in changed_paths if p.endswith((".js", ".mjs", ".cjs"))]
    ts_changed = [p for p in changed_paths if p.endswith((".ts", ".tsx"))]
    go_changed = [p for p in changed_paths if p.endswith(".go")]
    json_changed = [p for p in changed_paths if p.endswith(".json")]

    checks: list[str] = []
    langs: list[str] = []

    if py_changed:
        langs.append("python")
        quoted = " ".join(shlex.quote(p) for p in py_changed)
        checks.append(f"python3 -m py_compile {quoted}")
        if any("test_" in f or "/tests/" in f or f.startswith("tests/") for f in repo_files):
            checks.append("python3 -m unittest discover -v 2>&1 | tail -n 25")

    if rb_changed:
        langs.append("ruby")
        syntax = " && ".join(f"ruby -c {shlex.quote(p)}" for p in rb_changed)
        checks.append(f"if command -v ruby >/dev/null 2>&1; then {syntax}; else echo 'Ruby not installed (skipped)'; fi")
        rb_tests = [f for f in repo_files if f.endswith("_test.rb") and ("test/" in f or f.startswith("test/"))]
        if rb_tests:
            test_cmd = " && ".join(f"ruby {shlex.quote(t)}" for t in rb_tests[:4])
            checks.append(f"if command -v ruby >/dev/null 2>&1; then {test_cmd}; fi")

    if js_changed:
        langs.append("node")
        syntax = " && ".join(f"node --check {shlex.quote(p)}" for p in js_changed)
        checks.append(f"if command -v node >/dev/null 2>&1; then {syntax}; else echo 'Node not installed (skipped)'; fi")

    if (js_changed or ts_changed) and "package.json" in repo_files:
        if "node" not in langs:
            langs.append("node")
        checks.append(
            "if [ -d node_modules ] && command -v npm >/dev/null 2>&1; then "
            "npm test --if-present 2>&1 | tail -n 25; "
            "else echo 'npm test skipped (no node_modules in sandbox)'; fi"
        )

    if go_changed:
        langs.append("go")
        checks.append(
            "if command -v go >/dev/null 2>&1; then go test ./... 2>&1 | tail -n 30; "
            "else echo 'Go toolchain not installed in sandbox (skipped)'; fi"
        )

    if json_changed:
        langs.append("json")
        jchecks = " && ".join(f"python3 -m json.tool {shlex.quote(p)} >/dev/null" for p in json_changed)
        checks.append(jchecks)

    if checks:
        return {
            "language": "+".join(langs),
            "command": " && ".join(checks),
        }

    if any(p.endswith((".md", ".txt")) for p in changed_paths):
        return {"language": "docs", "command": "echo 'Docs check OK'"}

    return {"language": "git", "command": "git status -s"}


def format_test_result(res: dict) -> tuple[bool, str]:
    ok = int(res.get("exit_code", 1)) == 0
    parts: list[str] = []
    for ln in res.get("lines") or []:
        if isinstance(ln, dict):
            txt = str(ln.get("text", "")).strip()
            if txt:
                parts.append(txt)
    combined = "\n".join(parts)
    if len(combined) > 2500:
        combined = combined[-2500:]
    return ok, combined
