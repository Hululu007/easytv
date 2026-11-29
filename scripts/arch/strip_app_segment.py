"""Drop the leading "app" segment from Path.of(...) calls in the test tree.

Gradle runs unit tests with cwd = <repo>/app (probed: user.dir is
E:\\gitwork\\easytv\\app). A path built as

    Path.of("app", "src", "main", "java", ...)

therefore resolves to <repo>/app/app/src/... and never exists. The correct form
from inside a test is Path.of("src", "main", ...).

This rewrites only the literal segment form; string concatenations and
Path.of(\"app\").resolve(x) fallbacks are handled by the other scripts in this
directory.

Usage: python -I scripts/arch/strip_app_segment.py [--dry-run]
"""

import glob
import os
import re
import sys

APP_SEGMENT = re.compile(r'Path\.of\(\s*"app"\s*,\s*"src"\s*,')


def main():
    dry = "--dry-run" in sys.argv
    total = files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        out, n = APP_SEGMENT.subn('Path.of("src",', src)
        if n:
            total += n
            files += 1
            print("%-58s %2d path(s)" % (os.path.basename(path), n))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)
    print("\n%d path(s) across %d file(s)" % (total, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
