"""Group mobile unit-test failures by cause.

Reads the JUnit XML from app/build/test-results/<variant> and splits the
failing classes into "missing source path" (a source-text assertion that still
points at a flavour source set) and "everything else".

Usage: python scripts/arch/triage_failures.py [variant]
"""

import glob
import os
import re
import sys

DEFAULT_VARIANT = "testMobileArm64_v8aDebugUnitTest"


def collect(variant):
    base = os.path.join("app", "build", "test-results", variant)
    rows = []
    for path in glob.glob(os.path.join(base, "TEST-*.xml")):
        text = open(path, encoding="utf-8", errors="replace").read()
        count = len(re.findall(r"<failure", text))
        if not count:
            continue
        # The same path is repeated in the message, the CDATA body and the stack
        # trace; take the first line only and stop at any whitespace.
        missing = sorted(set(
            p.replace(os.sep, "/")
            for p in re.findall(r'NoSuchFileException: ([^\s"<]+)', text)
        ))
        rows.append((os.path.basename(path)[5:-4], count, missing))
    return rows


def main():
    variant = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_VARIANT
    rows = collect(variant)
    nf = [r for r in rows if r[2]]
    other = [r for r in rows if not r[2]]
    print(f"variant: {variant}")
    print(f"failing classes: {len(rows)}   failures: {sum(r[1] for r in rows)}")
    print(f"missing-path classes: {len(nf)}   other: {len(other)}")
    print("\n=== missing source path ===")
    for cls, count, paths in nf:
        print(f"{cls}  ({count})")
        for p in paths:
            print(f"      {p}")
    print("\n=== other failures ===")
    for cls, count, _ in other:
        print(f"{cls}  ({count})")


if __name__ == "__main__":
    main()
