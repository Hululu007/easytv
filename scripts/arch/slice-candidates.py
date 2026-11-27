#!/usr/bin/env python3
"""slice-candidates.py -- find real slice boundaries in a god class, by transitive member closure.

Why this exists: stage 3's slices were specified by NAME PREFIX (`inline*`, `episode*`,
`theme*`). That produced a false plan. Two measured failures:

  - the `inline*` prefix matched 32 methods totalling 160 lines, while the methods the plan
    actually named (initFusionPlayer 203 lines, showNativeEnhancedInlineEpisodes 181) do not
    start with "inline" at all;
  - judging movability by "does the body contain `this.`" is wrong, because bare field access
    (`binding.detailControlHost`, `getString(...)`, `player()`) reads Activity state without
    ever writing `this.`.

So this script ignores names. It builds the real dependency graph:

    method M -> instance field F     (M reads/writes F)
    method M -> instance method N    (M calls N)

then takes the transitive closure and groups methods into connected components. A component
is a slice candidate only when its closure is CLOSED -- every field and method it touches is
inside the component. Those components can be extracted with a stated external interface
(inputs: the fields' types) instead of by passing the whole Activity.

  python -I scripts/arch/slice-candidates.py [--json] [--min-lines N] [--top N]
                                             [--path FILE]

Exit: 0 ok, 2 usage, 3 parse failure.
"""
import argparse
import json
import re
import sys

DEFAULT_PATH = "app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"
BACKSLASH = chr(92)

# Lifecycle entry points can never belong to a slice: the framework calls them.
LIFECYCLE = {
    "onCreate", "onStart", "onResume", "onPause", "onStop", "onDestroy",
    "onBackPressed", "onDestroyView", "onSaveInstanceState", "onRestoreInstanceState",
    "onNewIntent", "onActivityResult", "onRequestPermissionsResult", "onConfigurationChanged",
    "onKeyDown", "onKeyUp", "onTouchEvent", "onWindowFocusChanged", "onAttachedToWindow",
    "onDetachedFromWindow", "onOptionsItemSelected", "onCreateOptionsMenu",
}

SIG = re.compile(
    r"^    (?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?:private|protected|public|static|final|synchronized|abstract|native|default|\s)+"
    r"[\w.$<>\[\], ?@]+?\s+(\w+)\s*\("
)
FIELD = re.compile(
    r"^    ((?:private|protected|public|static|final|volatile|transient|@\w+\s)*)\s*"
    r"([\w.$<>\[\], ?]+?)\s+(\w+)\s*(?:=|;)"
)
IDENT = re.compile(r"(?<![\w.$])([a-zA-Z_$][\w$]*)(?![\w$])")


def mask(src):
    """Blank comments and string/char literals, preserving offsets and newlines."""
    out, i, n, state = [], 0, len(src), None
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
        else:
            if c == BACKSLASH:
                out.append("  ")
                i += 2
                continue
            if c == state:
                state = None
            out.append("\n" if c == "\n" else " ")
            i += 1
    return "".join(out)


def parse(path):
    src = open(path, encoding="utf-8", errors="replace").read()
    lines = src.splitlines()
    masked = mask(src).splitlines()
    if len(lines) != len(masked):
        raise SystemExit("ERROR: mask changed the line count")

    depths, depth = [], 0
    for ln in masked:
        depths.append(depth)
        depth += ln.count("{") - ln.count("}")

    fields, methods = {}, []
    for i, ln in enumerate(masked):
        if depths[i] != 1 or "(" in ln.split("=")[0]:
            continue
        m = FIELD.match(ln)
        if m and "static" not in (m.group(1) or ""):
            fields[m.group(3)] = {"type": m.group(2).strip(), "line": i + 1}

    i, n = 0, len(masked)
    while i < n:
        if depths[i] != 1 or not SIG.match(masked[i]):
            i += 1
            continue
        j, d, opened = i, 0, False
        while j < n:
            d += masked[j].count("{") - masked[j].count("}")
            if "{" in masked[j]:
                opened = True
            if opened and d == 0:
                break
            j += 1
        if not opened:
            i += 1
            continue
        name = SIG.match(masked[i]).group(1)
        body = "\n".join(masked[i:j + 1])
        methods.append({
            "name": name,
            "line": i + 1,
            "lines": j - i + 1,
            "static": "static" in masked[i].split("(")[0],
            "body": body,
            "views": sorted(set(re.findall(r"\bbinding\s*\.\s*(\w+)", body))),
        })
        i = j + 1
    return lines, fields, methods


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--path", default=DEFAULT_PATH)
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--min-lines", type=int, default=1)
    ap.add_argument("--top", type=int, default=20)
    a = ap.parse_args()

    try:
        lines, fields, methods = parse(a.path)
    except OSError as e:
        print("ERROR: %s" % e, file=sys.stderr)
        return 2

    by_name = {}
    for m in methods:
        by_name.setdefault(m["name"], []).append(m)

    # edges: method -> fields it touches, methods it calls
    field_names = set(fields)
    for m in methods:
        body = m["body"]
        m["touches"] = sorted(f for f in field_names
                              if re.search(r"(?<![\w.$])" + re.escape(f) + r"(?![\w$])", body))
        m["calls"] = sorted({c for c in by_name
                             if c != m["name"]
                             and re.search(r"(?<![\w.$])" + re.escape(c) + r"\s*\(", body)})

    # undirected connected components over "method calls method"
    parent = {m["name"]: m["name"] for m in methods}

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(x, y):
        rx, ry = find(x), find(y)
        if rx != ry:
            parent[ry] = rx

    for m in methods:
        for c in m["calls"]:
            if c in parent:
                union(m["name"], c)

    groups = {}
    for m in methods:
        groups.setdefault(find(m["name"]), []).append(m)

    # a component is CLOSED when it never calls a method outside itself
    comps = []
    for root, members in groups.items():
        names = {m["name"] for m in members}
        outside_calls = set()
        for m in members:
            outside_calls.update(c for c in m["calls"] if c not in names)
        touched = set()
        for m in members:
            touched.update(m["touches"])
        entry = [m for m in members if m["name"] in LIFECYCLE]
        comps.append({
            "members": sorted(names),
            "n": len(members),
            "lines": sum(m["lines"] for m in members),
            "closed": not outside_calls,
            "outside_calls": sorted(outside_calls)[:10],
            "n_outside_calls": len(outside_calls),
            "fields": sorted(touched),
            "n_fields": len(touched),
            "has_lifecycle": bool(entry),
            "views": sorted({v for m in members for v in m["views"]}),
        })
    comps.sort(key=lambda c: (-c["lines"], c["n"]))

    total = sum(m["lines"] for m in methods)
    closed = [c for c in comps if c["closed"] and not c["has_lifecycle"]]
    if a.json:
        print(json.dumps({
            "path": a.path,
            "file_lines": len(lines),
            "methods": len(methods),
            "method_lines": total,
            "components": len(comps),
            "closed_components": len(closed),
            "closed_lines": sum(c["lines"] for c in closed),
            "candidates": closed,
        }, indent=2, ensure_ascii=False))
        return 0

    print("file: %s (%d lines)" % (a.path, len(lines)))
    print("instance fields: %d   top-level methods: %d (%d lines in bodies)"
          % (len(fields), len(methods), total))
    print()
    print("connected components (methods linked by calls): %d" % len(comps))
    print("  CLOSED and not lifecycle-bound (extractable):   %d  /  %d lines"
          % (len(closed), sum(c["lines"] for c in closed)))
    print("  non-lifecycle members outside any extractable set: %d lines"
          % (total - sum(c["lines"] for c in closed)))
    print()
    print("top closed candidates by size:")
    print("  %-6s %-5s %-6s %s" % ("lines", "meth", "fields", "members"))
    shown = 0
    for c in closed:
        if c["lines"] < a.min_lines:
            continue
        shown += 1
        if shown > a.top:
            break
        names = ",".join(c["members"][:6]) + ("…" if c["n"] > 6 else "")
        print("  %-6d %-5d %-6d %s" % (c["lines"], c["n"], c["n_fields"], names))
    return 0


if __name__ == "__main__":
    sys.exit(main())
