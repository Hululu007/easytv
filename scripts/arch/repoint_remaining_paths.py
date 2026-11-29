"""Repoint the remaining flavour-path literals in the test tree at main.

Gradle runs unit tests with cwd = <repo>/app (verified with a probe test:
user.dir=E:\\gitwork\\easytv\\app, "src/main" exists, "app/src/main" does not).
So the correct relative prefix from inside a test is `src/main/...`, NOT
`app/src/main/...`.

What is left after repoint_test_helpers.py is a long tail of literals that
still say `app/src/{leanback,mobile}/...`, `src/{leanback,mobile}/...`,
`.\src\leanback\...`, `..\app\src\leanback\...`, `app\app\src\...`, an
absolute `E:\...` path, or an invented `app/src/mobile/main/res/...`.

Rule: the whole literal becomes `src/main/<kind>/<tail>`, and a Java file that
no longer exists under its old name gets the side suffix (Tv for leanback,
Phone for mobile) when that variant exists. Anything unresolved is REPORTED
with the expected path -- never skipped silently.

Usage: python -I scripts/arch/repoint_remaining_paths.py [--dry-run] [files...]
"""

import glob
import os
import re
import sys

# A single-line double-quoted Java string literal that mentions a flavour.
# The body must not contain a quote or newline, which keeps this away from
# Javadoc prose and multi-line concatenations.
LITERAL = re.compile(r'"(?P<body>[^"\r\n]*(?:leanback|mobile)[^"\r\n]*)"')

LEAD = re.compile(
    r'^(?:[A-Za-z]:[\\/][^"\']*?)?'   # absolute drive path
    r'(?:\.{1,2}[\\/])?'              # ./ or ../
    r'(?:app[\\/])?'                  # app/
    r'(?:app[\\/])?'                  # ... doubled
    r'(?:src[\\/])?'                  # src/
)

FLAVOUR = re.compile(
    r'(?P<flavour>leanback|mobile)[\\/]'
    r'(?:main[\\/])?'
    r'(?P<kind>java|res)'
    r'(?P<tail>[\\/][^"\']*)?'
)


def resolve(kind, tail):
    rel = tail.replace("\\", "/").lstrip("/")
    dirs, _, name = rel.rpartition("/")
    base = os.path.join("app", "src", "main", kind)
    target = os.path.join(base, dirs, name) if name else os.path.join(base, dirs)
    if os.path.isfile(target) or os.path.isdir(target):
        return target
    if name.endswith(".java"):
        stem, dot, ext = name.rpartition(".")
        for side in ("Tv", "Phone"):
            alt = os.path.join(base, dirs, stem + side + dot + ext)
            if os.path.isfile(alt):
                return alt
    return None


def main():
    dry = "--dry-run" in sys.argv
    paths = [a for a in sys.argv[1:] if not a.startswith("--")] or \
        glob.glob("app/src/test/**/*.java", recursive=True)

    rewrites = 0
    touched = 0
    misses = []

    for path in sorted(paths):
        src = open(path, encoding="utf-8").read()

        def fix(m):
            nonlocal rewrites
            body = m.group("body")
            hit = FLAVOUR.search(body)
            if not hit:
                return m.group(0)
            kind, tail = hit.group("kind"), hit.group("tail") or ""
            rel = tail.replace("\\", "/").lstrip("/")
            new = "src/main/%s/%s" % (kind, rel)
            if rel.endswith("/"):
                new = new.rstrip("/") + "/"
            if resolve(kind, rel) is None:
                misses.append((os.path.basename(path), m.group(0), new))
                return m.group(0)
            rewrites += 1
            return '"%s"' % new

        out = LITERAL.sub(fix, src)
        if out != src:
            touched += 1
            print("%-58s rewritten" % os.path.basename(path))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d literal(s) rewritten across %d file(s)" % (rewrites, touched))
    if misses:
        print("\n%d literal(s) could not be resolved under app/src/main:" % len(misses))
        for name, was, expect in misses[:30]:
            print("  %s\n    was: %s\n    expected: %s" % (name, was, expect))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
