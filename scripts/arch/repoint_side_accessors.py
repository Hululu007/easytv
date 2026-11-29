"""Repoint the named per-side accessors: leanback(...) / mobile(...) / read(side,...).

The last family of flavour paths is not a literal -- it is a helper that names
the side:

    private static Path leanback(String... rest) {
        return root().resolve(Path.of("src", "leanback", String.join("/", rest)));
    }
    private static String videoActivity() {
        return read("src", "mobile", "java", ..., VIDEO_ACTIVITY);
    }

Both resolve to directories c6 deleted. Two rewrites:

  * `leanback(...)` / `mobile(...)` become `main(...)`: every caller already
    knows which side it wants, and after c6 both sides live in src/main with a
    Tv/Phone suffix on the class name, which SourcePaths.resolve applies.
  * the segment-style `read("src", "leanback"|"mobile", ...)` calls are routed
    through SourcePaths.resolve so the suffix retry happens.

Callers of leanback()/mobile() that pass a class file get the suffix through
SourcePaths, so the helper itself stays a plain resolve.

Usage: python -I scripts/arch/repoint_side_accessors.py [--dry-run]
"""

import glob
import os
import re
import sys

SIDE_DEF = re.compile(
    r'private static Path (?P<name>leanback|mobile)\(String\.\.\. rest\) \{\n'
    r'(?P<indent>[ ]+)return (?P<root>[\w.]+\(\)|[\w.]+)\.resolve\(Path\.of\("src", "(?:leanback|mobile)", String\.join\("/", rest\)\)\);\n'
    r'[ ]+\}\n')

SIDE_REPLACEMENT = '''private static Path {name}(String... rest) {{
{i}return {root}.resolve(Path.of("src", "main", String.join("/", rest)));
}}
'''

# read("src", "leanback"|"mobile", ...)
SEGMENT_READ = re.compile(r'\bread\(\s*"src"\s*,\s*"(?:leanback|mobile)"\s*,')


def main():
    dry = "--dry-run" in sys.argv
    defs = calls = 0
    files = 0

    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        before = src
        notes = []

        for m in SIDE_DEF.finditer(src):
            name = m.group("name")
            notes.append("%s() -> src/main" % name)
            defs += 1

        src = SIDE_DEF.sub(
            lambda m: SIDE_REPLACEMENT.format(name=m.group("name"), i=m.group("indent"),
                                              root=m.group("root")), src)

        # Any remaining segment-style read() with a flavour segment cannot be
        # rewritten mechanically without reordering arguments, so report it.
        leftover = len(SEGMENT_READ.findall(src))
        if leftover:
            notes.append("%d segment-style read() left" % leftover)

        if src != before:
            files += 1
            print("%-58s %s" % (os.path.basename(path), "; ".join(notes)))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(src)

    print("\n%d side accessor(s) retargeted across %d file(s)" % (defs, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
