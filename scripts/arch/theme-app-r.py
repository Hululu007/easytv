#!/usr/bin/env python3
"""theme-app-r.py -- separate app-owned `R.*` from framework `android.R.*` in a package.

Why this exists: ADR-0035 recorded the `:theme` extraction blocker as "79 app R
references". A plain `git grep -o "\\bR\\.\\w\\+\\.\\w\\+"` reports 127 hits -- because
it also counts `android.R.attr.state_focused` and friends, which are FRAMEWORK
attributes and need no decoupling at all. The two numbers differ by 42, which is
enough to make a wrong feasibility call (ADR-0041).

So the only honest caliber is:

  app R hit      = `R.<type>.<name>` where the `R` is not prefixed by android./androidx.
  android.R hit  = `android.R.<type>.<name>`   (framework, excluded from the total)

The per-file `imports com.fongmi.android.tv.R;` column exists because a bare `R.`
in a file WITHOUT that import is almost certainly a different R alias (or a local
variable) -- it must be eyeballed, not silently counted.

  python -I scripts/arch/theme-app-r.py [--dir app/src/main/java/com/fongmi/android/tv/theme]

Exit: 0 ok, 2 usage/env problem.
"""
import argparse
import os
import re
import sys

APP_R = re.compile(r"(?<![\w.])(?<!android\.)(?<!androidx\.)R\.(\w+)\.(\w+)")
ANDROID_R = re.compile(r"android\.R\.(\w+)\.(\w+)")
APP_R_IMPORT = "import com.fongmi.android.tv.R;"

DEFAULT_DIR = "app/src/main/java/com/fongmi/android/tv/theme"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dir", default=DEFAULT_DIR)
    args = parser.parse_args()

    if not os.path.isdir(args.dir):
        print("ERROR: not a directory: %s" % args.dir, file=sys.stderr)
        return 2

    files = sorted(os.path.join(args.dir, f) for f in os.listdir(args.dir) if f.endswith(".java"))
    per_file = {}
    types = {}
    app_total = 0
    framework_total = 0

    for path in files:
        text = open(path, encoding="utf-8").read()
        app_hits = [(m.group(1), m.group(2)) for m in APP_R.finditer(text)]
        framework_total += len(ANDROID_R.findall(text))
        if not app_hits:
            continue
        per_file[os.path.basename(path)] = (len(app_hits), APP_R_IMPORT in text)
        app_total += len(app_hits)
        for kind, name in app_hits:
            types.setdefault(kind, set()).add(name)

    print("files scanned:                    %d" % len(files))
    print("android.R.* (framework, excluded): %d" % framework_total)
    print("app R.* (needs decoupling):        %d" % app_total)
    print()
    print("%-34s %5s %s" % ("file", "refs", "imports tv.R?"))
    for name, (count, imported) in sorted(per_file.items(), key=lambda kv: -kv[1][0]):
        print("%-34s %5d %s" % (name, count, "yes" if imported else "NO <-- verify manually"))
    print()
    print("unique app resources by type:")
    unique = 0
    for kind in sorted(types):
        print("  %-9s %2d" % (kind, len(types[kind])))
        unique += len(types[kind])
    print("  %-9s %2d" % ("total", unique))
    return 0


if __name__ == "__main__":
    sys.exit(main())
