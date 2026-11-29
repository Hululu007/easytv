"""Rewrite segment-style `Path.of("src", "leanback"|"mobile", ...)` at main.

The last mechanical family: paths assembled from segments rather than one
literal.

    root.resolve(Path.of("src", "leanback", "res", "layout", name))
    root.resolve(Path.of("src", "mobile", "res", type, file))
    root.resolve(Path.of("src", "leanback", "AndroidManifest.xml"))

c6 merged both flavour trees into src/main and merged the two flavour manifests
into one, so the segment becomes "main" and the manifest loses its flavour
directory entirely.

This rewrites the segment only; the tail is left untouched because res/
filenames already carry their _tv/_phone names after the c4 pooling.

Usage: python -I scripts/arch/fix_segment_side_paths.py [--dry-run]
"""

import glob
import os
import re
import sys

SEG = re.compile(r'Path\.of\(\s*"src"\s*,\s*"(?:leanback|mobile)"\s*,')
MANIFEST = re.compile(r'Path\.of\(\s*"src"\s*,\s*"(?:leanback|mobile)"\s*,\s*"AndroidManifest\.xml"\s*\)')


def main():
    dry = "--dry-run" in sys.argv
    total = files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        before = src
        n = 0

        def fix_manifest(m):
            nonlocal n
            n += 1
            return 'Path.of("src", "main", "AndroidManifest.xml")'

        src = MANIFEST.sub(fix_manifest, src)

        def fix_seg(m):
            nonlocal n
            n += 1
            return 'Path.of("src", "main",'

        src = SEG.sub(fix_seg, src)

        if n and src != before:
            total += n
            files += 1
            print("%-58s %2d segment(s)" % (os.path.basename(path), n))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(src)

    print("\n%d segment path(s) across %d file(s)" % (total, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
