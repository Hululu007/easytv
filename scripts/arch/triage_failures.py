"""Bucket the JUnit failures by root cause, not by substring luck.

Each failure's message and stack are scanned against an ordered pattern list;
the first hit wins. Robolectric wraps everything in InvocationTargetException,
so matching the message alone is ambiguous and matching "expected:" alone
over-counts assertions.

Also extracts every NoSuchFileException path and checks it against the real
tree, so a bucketed "missing path" failure states whether the successor exists.

Usage: python -I scripts/arch/triage_failures.py [variant]
"""

import collections
import glob
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

DEFAULT_VARIANT = "testArm64_v8aDebugUnitTest"

# Ordered: the first pattern that matches wins.
PATTERNS = [
    ("NoSuchFile", re.compile(r"(NoSuchFileException|FileNotFoundException)")),
    ("Inflate", re.compile(r"(InflateException|Binary XML file|Failed to inflate)")),
    ("Theme", re.compile(r"(Theme\.AppCompat|You need to use a Theme)")),
    ("Network", re.compile(r"(UnknownHostException|SocketTimeoutException|ConnectException)")),
    ("ClassNotFound", re.compile(r"(ClassNotFoundException|NoClassDefFoundError)")),
    ("Assertion", re.compile(r"(AssertionFailedError|ComparisonFailure|expected:|AssertionError)")),
    ("NullPointer", re.compile(r"NullPointerException")),
    ("IndexOOB", re.compile(r"(IndexOutOfBoundsException)")),
    ("Unsupported", re.compile(r"UnsupportedOperationException")),
]

MISSING_RX = re.compile(r"(?:NoSuchFileException|FileNotFoundException):\s*([^\s\"'<]+)")


def classify(text):
    for name, rx in PATTERNS:
        if rx.search(text):
            return name
    return "Other"


def first_frame(stack):
    for line in stack.splitlines():
        line = line.strip()
        low = line.lower()
        if line.startswith("at ") and "reflect" not in line and "robolectric" not in low:
            return line
    return ""


def normalise(path):
    """Strip the `./` and `../` prefixes tests build by walking up from cwd."""
    rel = path.replace("\\", "/")
    while True:
        if rel.startswith("./"):
            rel = rel[2:]
        elif rel.startswith("../"):
            rel = rel[3:]
        else:
            return rel


def successor(path):
    """Does the missing file have a c6 successor under app/src/main?"""
    rel = normalise(path)
    for flavour in ("leanback", "mobile"):
        marker = "app/src/%s/java/" % flavour
        if marker in rel:
            side = "Tv" if flavour == "leanback" else "Phone"
            tail = rel.split(marker, 1)[1]
            candidate = os.path.join("app", "src", "main", "java", tail)
            if tail.endswith(".java"):
                stem = candidate[:-5]
                for alt in (stem + side + ".java", candidate):
                    if os.path.isfile(alt):
                        return alt
            return None
    if os.path.isfile(rel):
        return rel
    return None


def main():
    variant = sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith("-") else DEFAULT_VARIANT
    out = os.path.join(os.environ.get("TEMP", "/tmp"), "arch", "fails.json")
    argv = sys.argv[1:]
    if "--out" in argv:
        out = argv[argv.index("--out") + 1]

    base = os.path.join("app", "build", "test-results", variant)
    rows = []
    totals = collections.Counter()
    for path in sorted(glob.glob(os.path.join(base, "TEST-*.xml"))):
        root = ET.parse(path).getroot()
        suite = root.get("name")
        totals["tests"] += int(root.get("tests", 0))
        totals["skipped"] += int(root.get("skipped", 0))
        for tc in root.iter("testcase"):
            for kind in ("failure", "error"):
                node = tc.find(kind)
                if node is None:
                    continue
                msg = (node.get("message") or "").replace("\n", " ")
                stack = node.text or ""
                blob = msg + "\n" + stack
                bucket = classify(blob)
                paths = sorted(set(MISSING_RX.findall(blob)))
                rows.append({
                    "suite": suite,
                    "test": tc.get("name"),
                    "kind": kind,
                    "bucket": bucket,
                    "message": msg[:400],
                    "frame": first_frame(stack),
                    "missing": [{"path": p, "successor": successor(p)} for p in paths],
                    "stack_head": "\n".join(stack.splitlines()[:14]),
                })

    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as handle:
        json.dump(rows, handle, ensure_ascii=False, indent=1)

    print("variant: %s   tests=%d skipped=%d failures=%d"
          % (variant, totals["tests"], totals["skipped"], len(rows)))
    for bucket, count in collections.Counter(r["bucket"] for r in rows).most_common():
        print("  %-14s %4d" % (bucket, count))

    unresolved = [p for r in rows for p in r["missing"] if p["successor"] is None]
    resolved = [p for r in rows for p in r["missing"] if p["successor"]]
    print("\nmissing-path details: %d path(s) resolved to a successor, %d unresolved"
          % (len(resolved), len(unresolved)))
    for p in sorted({x["path"] for x in unresolved})[:20]:
        print("    NO SUCCESSOR: %s" % p)

    print("\nfailures by suite (top 20):")
    for suite, n in collections.Counter(r["suite"] for r in rows).most_common(20):
        buckets = collections.Counter(r["bucket"] for r in rows if r["suite"] == suite)
        print("  %-58s %3d  %s" % (suite.rsplit(".", 1)[-1], n,
                                   " ".join("%s=%d" % kv for kv in buckets.most_common())))
    print("\nfull detail: %s" % out)


if __name__ == "__main__":
    main()
