#!/usr/bin/env python3
"""merge-candidates.py -- machine-checkable answer to "can this shadowed class merge into main?"

The Jaccard ranking was disproved: a 0.955 pair could not merge (theme-mode persistence)
while a 0.854 pair also could not (see below). Size of the diff does not decide anything.

What DOES decide it, for the Binding-inflating classes that make up most of the 62, is a
hard compile-time fact: ViewBinding classes are generated PER VARIANT from the flavour
layout that wins source-set merging. If `dialog_pass.xml` exists in both `leanback/res`
and `mobile/res` with different `android:id` sets, then `DialogPassBinding.positive`
exists on one variant and not the other, so a single Java class in `main` that touches
`binding.positive` cannot compile for both.

So the first gate is mechanical, not judgemental:

  block   the class inflates >=1 layout whose view-id set differs between the flavours,
          OR its `extends` / `implements` clause differs between the two copies
          -> merging it into main cannot compile on one variant. Not a style call.
          (BaseVodHolder: leanback extends Presenter.ViewHolder, mobile extends
           RecyclerView.ViewHolder. No amount of diff reading makes that one class.)
  check   layouts and supertypes agree -> the Java diff still needs a human read
          (behaviour differences like ThemeDialog's modeChanged survive this gate)
  n/a     it inflates no layout and declares no supertype -> needs a diff read

  python -I scripts/arch/merge-candidates.py [--json] [--show-blocked]

Exit: 0 ok, 2 env, 3 parse failure.
"""
import argparse
import glob
import json
import os
import re
import sys

LB = "app/src/leanback/java"
MB = "app/src/mobile/java"
ID = re.compile(r'android:id="@\+id/(\w+)"')
LAYOUT_REF = re.compile(r"\bR\.layout\.(\w+)|\b(\w+)Binding\.inflate\b")


def java_map(base):
    out = {}
    for dirpath, _dirs, files in os.walk(base):
        for f in files:
            if f.endswith(".java"):
                rel = os.path.relpath(os.path.join(dirpath, f), base).replace(os.sep, "/")
                out[rel[:-5].replace("/", ".")] = os.path.join(dirpath, f)
    return out


def layout_ids(directory):
    out = {}
    for p in glob.glob(os.path.join(directory, "res", "layout", "*.xml")):
        try:
            s = open(p, encoding="utf-8", errors="replace").read()
        except OSError:
            continue
        out[os.path.basename(p)[:-4]] = tuple(sorted(set(ID.findall(s))))
    return out


def camel_to_snake(name):
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


def layouts_used(path):
    """Layout names a Java file inflates, from R.layout.x and XBinding.inflate."""
    try:
        src = open(path, encoding="utf-8", errors="replace").read()
    except OSError:
        return []
    src = re.sub(r"//[^\n]*|/\*.*?\*/", " ", src, flags=re.S)
    used = set()
    for m in LAYOUT_REF.finditer(src):
        if m.group(1):
            used.add(m.group(1))
        elif m.group(2):
            used.add(camel_to_snake(m.group(2)))
    return sorted(used)


SUPERTYPE = re.compile(
    r"^\s*(?:public\s+|abstract\s+|final\s+|static\s+)*class\s+\w+"
    r"(?:\s*<[^{]*?>)?\s+(extends\s+[^{]+?)?\s*(implements\s+[^{]+?)?\s*\{",
    re.M,
)


def supertypes(path):
    """The extends/implements clause, normalised. Empty when the class extends nothing."""
    try:
        src = open(path, encoding="utf-8", errors="replace").read()
    except OSError:
        return ""
    src = re.sub(r"//[^\n]*|/\*.*?\*/", " ", src, flags=re.S)
    m = SUPERTYPE.search(src)
    if not m:
        return ""
    clause = " ".join((m.group(1) or "", m.group(2) or ""))
    return re.sub(r"\s+", " ", clause).strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--show-blocked", action="store_true")
    a = ap.parse_args()

    lb, mb = java_map(LB), java_map(MB)
    shared = sorted(set(lb) & set(mb))
    if not shared:
        print("ERROR: no shadowed classes found", file=sys.stderr)
        return 3
    ids = {"leanback": layout_ids("app/src/leanback"), "mobile": layout_ids("app/src/mobile")}

    rows = []
    for fq in shared:
        used = layouts_used(lb[fq])
        blocked_by, unknown, ok = [], [], []
        for name in used:
            in_lb = name in ids["leanback"]
            in_mb = name in ids["mobile"]
            if in_lb and in_mb:
                if ids["leanback"][name] == ids["mobile"][name]:
                    ok.append(name)
                else:
                    blocked_by.append(name)
            elif in_lb or in_mb:
                # Layout exists on only one side. May still be fine (the other side inherits
                # it from main), so it is not a mechanical block by itself.
                if name not in layout_ids("app/src/main"):
                    unknown.append(name)
        super_lb, super_mb = supertypes(lb[fq]), supertypes(mb[fq])
        super_differs = super_lb != super_mb
        if super_differs:
            blocked_by.append("extends:")
            if super_lb or super_mb:
                blocked_by[-1] = "extends[%s | %s]" % (super_lb or "-", super_mb or "-")
        verdict = "block" if blocked_by else ("check" if used else "n/a")
        rows.append({
            "class": fq,
            "layouts": used,
            "blocked_by": blocked_by,
            "flavour_only": unknown,
            "identical": ok,
            "supertype_leanback": super_lb,
            "supertype_mobile": super_mb,
            "verdict": verdict,
            "leanback_lines": sum(1 for _ in open(lb[fq], encoding="utf-8", errors="replace")),
            "mobile_lines": sum(1 for _ in open(mb[fq], encoding="utf-8", errors="replace")),
        })

    order = {"check": 0, "n/a": 1, "block": 2}
    rows.sort(key=lambda r: (order[r["verdict"]], -(r["leanback_lines"] + r["mobile_lines"])))

    if a.json:
        print(json.dumps({
            "shadowed": len(shared),
            "by_verdict": {v: sum(1 for r in rows if r["verdict"] == v)
                           for v in ("check", "n/a", "block")},
            "rows": rows,
        }, indent=2, ensure_ascii=False))
        return 0

    counts = {v: sum(1 for r in rows if r["verdict"] == v) for v in ("check", "n/a", "block")}
    print("shadowed classes: %d" % len(shared))
    print("  check (all layouts have identical ids, diff still needs a read): %d" % counts["check"])
    print("  n/a   (inflates no layout, pure logic):                        %d" % counts["n/a"])
    print("  block (a layout's ids differ -> cannot compile on both):        %d" % counts["block"])
    print()
    for verdict, label in (("check", "CHECK"), ("n/a", "NO-LAYOUT"), ("block", "BLOCKED")):
        group = [r for r in rows if r["verdict"] == verdict]
        if verdict == "block" and not a.show_blocked:
            print("[BLOCKED] %d classes -- rerun with --show-blocked to list" % len(group))
            continue
        print("[%s] %d classes" % (label, len(group)))
        for r in group:
            detail = ("ids-differ:" + ",".join(r["blocked_by"])) if r["blocked_by"] else ",".join(r["layouts"])
            print("  %4d/%4d  %-58s %s" % (r["leanback_lines"], r["mobile_lines"], r["class"], detail))
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main())
