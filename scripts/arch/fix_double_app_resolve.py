"""Stop the `Path.of("app").resolve(path)` fallback from doubling an app/ path.

The pattern

    Path path = Path.of("app", "src", "main", "java", ..., "VideoActivityTv.java");
    if (!Files.isRegularFile(path)) path = Path.of("app").resolve(path);

is meant to handle the two working directories the tests can run under. But
when `path` ALREADY starts with "app/", the fallback produces app/app/src/...,
which never exists -- and because the first attempt also failed (cwd is app/),
the test reads nothing and dies with NoSuchFileException naming the doubled
path.

The fix keeps the fallback for paths that do not already carry the segment, and
skips it otherwise, so the reported path is the one that was actually tried.

Usage: python -I scripts/arch/fix_double_app_resolve.py [--dry-run]
"""

import glob
import os
import re
import sys

# `if (!Files.<check>(x)) x = Path.of("app").resolve(x);`
FALLBACK = re.compile(
    r'if \(!Files\.(?:exists|isRegularFile)\((?P<var>\w+)\)\)\s*'
    r'(?P<var2>\w+) = (?P<qual>[\w.]*Path)\.of\("app"\)\.resolve\((?P=var2)\);')

REPLACEMENT = ('if (!Files.exists({var}) && !{var}.startsWith("app")) '
               '{var} = {qual}.of("app").resolve({var});')


def main():
    dry = "--dry-run" in sys.argv
    total = files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()

        def fix(m):
            var, qual = m.group("var"), m.group("qual")
            # Only rewrite when this variable is assigned an "app/..." literal
            # in the same method, otherwise the guard is pointless noise.
            if not re.search(r'%s\s*=\s*[\w.]*Path\.of\("app"\s*,' % re.escape(var), src):
                return m.group(0)
            return REPLACEMENT.format(var=var, qual=qual)

        out, n = FALLBACK.subn(fix, src)
        if out != src:
            total += n
            files += 1
            print("%-58s %2d fallback(s) guarded" % (os.path.basename(path), n))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d fallback(s) across %d file(s)" % (total, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
