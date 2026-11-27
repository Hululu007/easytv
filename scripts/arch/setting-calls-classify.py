#!/usr/bin/env python3
"""setting-calls-classify.py -- classify every non-ui `Setting.*` call by migratability.

Batch 2.1's goal was "drive setting_static_callsites to zero". T4-40 showed that cannot
happen: `Setting`'s public methods are not all "read one key". This script produces the
actual number by reading each called method's body in Setting.java and sorting it into:

  1  PURE       body is exactly one Prefers.getX / Prefers.put  -> migratable to SettingSource
  2  COMPOSITE  combines reads, or ANDs/ORs with other state     -> must stay in the facade
  3  STATEFUL   data migration, side effect after write, JSON/appcache deserialisation,
                or delegates to another Setting method           -> must stay in the facade

Only class 1 is migratable. This is read-only.

  python -I scripts/arch/setting-calls-classify.py [--json] [--verbose]

Exit: 0 ok, 2 usage/env, 3 parse failure.
"""
import argparse
import collections
import json
import os
import re
import sys

ROOT = "app/src/main/java/com/fongmi/android/tv"
SETTING = os.path.join(ROOT, "setting", "Setting.java")
BACKSLASH = chr(92)

CALL_RX = re.compile(r"(?<![\w.$])Setting\s*\.\s*([a-zA-Z_$][\w$]*)\s*\(")
SIG = re.compile(
    r"^\s{3,4}(?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?:private|protected|public|static|final|synchronized|abstract|native|default|\s)+"
    r"[\w.$<>\[\], ?@]+?\s+(\w+)\s*\("
)
PURE_PREFERS = re.compile(
    r"^\s*return\s+(?:Prefers|SettingSource\s*\.\s*current\(\))\s*\.\s*"
    r"(getString|getInt|getLong|getFloat|getBoolean)\s*\(")
PURE_PUT = re.compile(r"^\s*Prefers\s*\.\s*(put|remove)\s*\(")


def mask(src):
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


def setting_bodies():
    """name -> list of masked body texts, for every top-level method in Setting.java."""
    src = open(SETTING, encoding="utf-8", errors="replace").read()
    masked = mask(src).splitlines()
    depths, d = [], 0
    for ln in masked:
        depths.append(d)
        d += ln.count("{") - ln.count("}")
    out = collections.defaultdict(list)
    i, n = 0, len(masked)
    while i < n:
        if depths[i] != 1 or not SIG.match(masked[i]):
            i += 1
            continue
        j, dd, opened = i, 0, False
        while j < n:
            dd += masked[j].count("{") - masked[j].count("}")
            if "{" in masked[j]:
                opened = True
            if opened and dd == 0:
                break
            j += 1
        if not opened:
            i += 1
            continue
        out[SIG.match(masked[i]).group(1)].append("\n".join(masked[i:j + 1]))
        i = j + 1
    return out


def classify(body):
    """Return (class, reason) for one method body."""
    # strip the signature line so its modifiers don't confuse the checks
    inner = body.split("{", 1)[-1].rsplit("}", 1)[0]
    stmts = [s.strip() for s in re.split(r";", inner) if s.strip()]

    if any(re.search(r"\b(apply|invalidate|clear|reset|reload|refresh|notify)\s*\(", s) for s in stmts):
        return 3, "side effect after write"
    if re.search(r"\b(instanceof|getAll\(\))", inner):
        return 3, "reads raw preference map (legacy migration)"
    if re.search(r"\b(objectFrom|AppCache\.)", inner):
        return 3, "deserialisation"
    if len(stmts) == 1 and (PURE_PREFERS.search(stmts[0]) or PURE_PUT.search(stmts[0])):
        return 1, "single Prefers call"
    # body is a single return of a single expression, no Prefers, no Setting call?
    if len(stmts) == 1 and stmts[0].startswith("return") and not re.search(r"\bSetting\s*\.", stmts[0]):
        if re.search(r"Prefers\s*\.\s*(get|put)", stmts[0]):
            return 3, "Prefers combined with other logic"
        return 2, "derived from other state"
    if re.search(r"\bSetting\s*\.", inner):
        return 3, "delegates to another Setting method"
    if re.search(r"Prefers\s*\.\s*get", inner):
        return 3, "multiple reads / conditional logic"
    return 2, "not a plain read/write"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--verbose", action="store_true")
    a = ap.parse_args()

    bodies = setting_bodies()
    if not bodies:
        print("ERROR: no methods parsed from Setting.java", file=sys.stderr)
        return 3

    rows = []
    for dirpath, _dirs, files in os.walk(ROOT):
        for f in files:
            if not f.endswith(".java"):
                continue
            p = os.path.join(dirpath, f)
            rel = os.path.relpath(p, ROOT).replace(os.sep, "/")
            if rel.startswith("ui/"):
                continue
            text = mask(open(p, encoding="utf-8", errors="replace").read())
            for m in CALL_RX.finditer(text):
                name = m.group(1)
                line = text.count("\n", 0, m.start()) + 1
                variants = bodies.get(name, [])
                if not variants and name in ("create", "builder", "of"):
                    # local `Setting` types (e.g. api.parser.Setting) shadow the facade here
                    continue
                if not variants:
                    rows.append({"file": rel, "line": line, "member": name,
                                 "klass": 3, "reason": "no body found in Setting"})
                    continue
                # if overloaded, take the least migratable verdict (safety first)
                verdicts = [classify(b) for b in variants]
                klass = max(v[0] for v in verdicts)
                reason = next(v[1] for v in verdicts if v[0] == klass)
                rows.append({"file": rel, "line": line, "member": name,
                             "klass": klass, "reason": reason})

    counts = collections.Counter(r["klass"] for r in rows)
    per_member = collections.Counter(r["member"] for r in rows if r["klass"] == 1)
    per_file = collections.Counter(r["file"] for r in rows if r["klass"] == 1)

    if a.json:
        print(json.dumps({"total": len(rows), "by_class": counts,
                          "migratable_members": per_member,
                          "rows": rows}, indent=2, ensure_ascii=False))
        return 0

    print("non-ui Setting.* calls: %d" % len(rows))
    print("  class 1 (pure, migratable):      %3d" % counts[1])
    print("  class 2 (composite, stays):      %3d" % counts[2])
    print("  class 3 (stateful, stays):       %3d" % counts[3])
    print()
    print("migratable calls by member:")
    for name, n in per_member.most_common():
        print("  %-38s %3d" % (name, n))
    if a.verbose:
        print()
        print("migratable calls by file:")
        for f, n in per_file.most_common():
            print("  %-46s %3d" % (f, n))
        print()
        print("non-migratable, with reason:")
        for r in rows:
            if r["klass"] != 1:
                print("  K%d %-34s %-40s %s" % (r["klass"], r["member"], r["file"], r["reason"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
