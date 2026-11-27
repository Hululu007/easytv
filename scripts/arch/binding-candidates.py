#!/usr/bin/env python3
"""binding-candidates.py -- list the methods of TmdbDetailActivity that Path A can move.

Path A (T5-B section 4) is: a method that references at most N distinct `binding.<view>`
sub-views, touches no Activity state, and is not a lifecycle override, can be turned into
a static helper that takes those concrete views as parameters. That is the only part of
stage 3 that is a pure move (no state objectification, no rewrite).

This script is read-only. It re-derives the T5-B distribution so the remaining
candidate set can be checked before each batch, instead of trusting a stale table.

  python -I scripts/arch/binding-candidates.py [--max-views 3] [--min-lines 1] [--json]

Exit: 0 ok, 2 usage, 3 parse failure.
"""
import argparse
import json
import re
import sys

PATH = "app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"
BACKSLASH = chr(92)

# Names that mean "this method needs the Activity", regardless of binding usage.
LIFECYCLE = {
    "onCreate", "onStart", "onResume", "onPause", "onStop", "onDestroy",
    "onBackPressed", "onDestroyView", "onSaveInstanceState", "onRestoreInstanceState",
    "onNewIntent", "onActivityResult", "onRequestPermissionsResult", "onConfigurationChanged",
    "onKeyDown", "onKeyUp", "onTouchEvent", "onWindowFocusChanged",
}
# `this.` / bare instance-field reads are what makes a method non-static.
STATE_HINTS = re.compile(r"\bthis\s*\.|\binlineState\b|\bfusionPlayer\b|(?<![\w.])binding\s*\.\s*(?!\w+\s*\))")


def mask(src):
    """Blank out comments and string/char literals, preserving offsets and newlines."""
    out = []
    i = 0
    n = len(src)
    state = None  # None | 'line' | 'block' | '"' | "'"
    while i < n:
        c = src[i]
        if state is None:
            if c == "/" and i + 1 < n and src[i + 1] == "/":
                state = "line"
                out.append("  ")
                i += 2
                continue
            if c == "/" and i + 1 < n and src[i + 1] == "*":
                state = "block"
                out.append("  ")
                i += 2
                continue
            if c in ('"', "'"):
                state = c
                out.append(" ")
                i += 1
                continue
            out.append(c)
            i += 1
        elif state == "line":
            if c == "\n":
                state = None
                out.append("\n")
            else:
                out.append(" ")
            i += 1
        elif state == "block":
            if c == "*" and i + 1 < n and src[i + 1] == "/":
                state = None
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
        else:  # inside a literal
            if c == BACKSLASH:
                out.append("  ")
                i += 2
                continue
            if c == state:
                state = None
            out.append("\n" if c == "\n" else " ")
            i += 1
    return "".join(out)


SIG = re.compile(
    r"^    (?:@\w+(?:\([^)]*\))?\s+)*"          # annotations
    r"(?:private|protected|public|static|final|synchronized|abstract|native|default|\s)+"
    r"[\w.$<>\[\], ?@]+?\s+(\w+)\s*\("
)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--max-views", type=int, default=3)
    ap.add_argument("--min-lines", type=int, default=1)
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--path", default=PATH)
    a = ap.parse_args()

    try:
        src = open(a.path, encoding="utf-8", errors="replace").read()
    except OSError as e:
        print("ERROR: %s" % e, file=sys.stderr)
        return 2
    lines = src.splitlines()
    masked_lines = mask(src).splitlines()
    if len(lines) != len(masked_lines):
        print("ERROR: mask changed the line count", file=sys.stderr)
        return 3

    depth, depths = 0, []
    for ln in masked_lines:
        depths.append(depth)
        depth += ln.count("{") - ln.count("}")

    methods = []
    i, n = 0, len(masked_lines)
    while i < n:
        if depths[i] != 1 or not SIG.match(masked_lines[i]):
            i += 1
            continue
        j, d, opened = i, 0, False
        while j < n:
            d += masked_lines[j].count("{") - masked_lines[j].count("}")
            if "{" in masked_lines[j]:
                opened = True
            if opened and d == 0:
                break
            j += 1
        if not opened:
            i += 1
            continue
        name = SIG.match(masked_lines[i]).group(1)
        body_masked = "\n".join(masked_lines[i:j + 1])
        body_raw = "\n".join(lines[i:j + 1])
        views = sorted(set(re.findall(r"\bbinding\s*\.\s*(\w+)", body_masked)))
        # A method that only mentions binding.<view> as a receiver is view-only; any
        # bare identifier that looks like a field use means Activity state.
        state_bare = re.findall(r"(?<![\w.])this\s*\.", body_masked)
        methods.append({
            "name": name,
            "line": i + 1,
            "end": j + 1,
            "lines": j - i + 1,
            "views": views,
            "n_views": len(views),
            "lifecycle": name in LIFECYCLE,
            "uses_this": bool(state_bare),
            "body": body_raw,
        })
        i = j + 1

    cands = [m for m in methods
             if not m["lifecycle"]
             and not m["uses_this"]
             and m["n_views"] <= a.max_views
             and m["lines"] >= a.min_lines]
    cands.sort(key=lambda m: (-m["lines"], m["name"]))

    if a.json:
        print(json.dumps({
            "path": a.path,
            "file_lines": len(lines),
            "methods": len(methods),
            "candidates": [{k: v for k, v in m.items() if k != "body"} for m in cands],
            "candidate_lines": sum(m["lines"] for m in cands),
        }, indent=2))
        return 0

    total = sum(m["lines"] for m in cands)
    print("file: %s (%d lines, %d methods at top level)" % (a.path, len(lines), len(methods)))
    print("candidates (<= %d views, no this., not lifecycle, >= %d lines): %d methods / %d lines"
          % (a.max_views, a.min_lines, len(cands), total))
    print()
    for m in cands:
        print("  %5dL  %-52s @%-6d views=%d %s"
              % (m["lines"], m["name"] + "()", m["line"], m["n_views"], ",".join(m["views"])))
    return 0


if __name__ == "__main__":
    sys.exit(main())
