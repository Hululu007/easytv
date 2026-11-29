"""Resolve every flavour-era path that the test suites still reference.

Scans all test sources for literal ``src/{leanback,mobile}/`` paths and reports,
for each one, whether the file is still there and -- if not -- where it went.

Three outcomes:
  STILL   the file is exactly where the test says it is; nothing to do
  MOVED   the file is gone but a same-basename successor exists under main
  GONE    no successor at all; the test needs a semantic rewrite, not a path swap

Usage: python scripts/arch/missing_map.py [--only-gone]
"""

import glob
import os
import re
import sys

LITERAL_RX = re.compile(r'src/(leanback|mobile)/(java|res)/([\w./-]+\.(?:java|xml))')
TEST_ROOTS = ("app/src/test", "app/src/testMobile", "app/src/testLeanback")


def index_by_basename(roots):
    out = {}
    for root in roots:
        for path in glob.glob(os.path.join(root, "**", "*"), recursive=True):
            if os.path.isfile(path):
                out.setdefault(os.path.basename(path), []).append(
                    path.replace(os.sep, "/"))
    return out


def scan_literals():
    """literal flavour path -> set of test file basenames that mention it."""
    found = {}
    for base in TEST_ROOTS:
        for path in glob.glob(os.path.join(base, "**", "*.java"), recursive=True):
            text = open(path, encoding="utf-8", errors="replace").read()
            for side, kind, tail in LITERAL_RX.findall(text):
                found.setdefault(f"src/{side}/{kind}/{tail}", set()).add(
                    os.path.basename(path))
    return found


def classify(path, index):
    if os.path.exists(os.path.join("app", path)):
        return "STILL", []
    base = os.path.basename(path)
    stem, ext = os.path.splitext(base)
    candidates = [base]
    # The 4.6-c6 split renamed many classes to XxxTv/XxxPhone and layouts to
    # xxx_tv/xxx_phone; a plain basename lookup misses those entirely.
    if ext == ".java":
        candidates += [stem + "Tv.java", stem + "Phone.java"]
    elif ext == ".xml":
        candidates += [stem + "_tv.xml", stem + "_phone.xml"]
    hits = []
    for cand in candidates:
        hits.extend(h for h in index.get(cand, []) if "/main/" in h)
    return ("MOVED", sorted(set(hits))) if hits else ("GONE", [])


def main():
    only_gone = "--only-gone" in sys.argv
    index = index_by_basename(("app/src/main", "app/src/leanback", "app/src/mobile"))
    literals = scan_literals()

    buckets = {"STILL": [], "MOVED": [], "GONE": []}
    for path in sorted(literals):
        kind, hits = classify(path, index)
        buckets[kind].append((path, literals[path], hits))

    for kind in ("GONE", "MOVED"):
        if only_gone and kind == "MOVED":
            continue
        rows = buckets[kind]
        print(f"=== {kind} ({len(rows)}) ===")
        for path, tests, hits in rows:
            print(f"{path}")
            print(f"    tests: {', '.join(sorted(tests))}")
            for h in hits:
                print(f"    -> {h}")
        print()

    print(f"summary: STILL {len(buckets['STILL'])}, "
          f"MOVED {len(buckets['MOVED'])}, GONE {len(buckets['GONE'])}")


if __name__ == "__main__":
    main()
