"""Replace the copied c6 resolvers with calls to the shared SourcePaths helper.

harden_test_readers.py and fix_varargs_sources.py each inlined a ~35-line
resolver into every test class they touched. Eight classes ended up with the
same c6Path(), three more with the same varargs rewrite, and that duplication
pushed totals.java_lines 262 past its gated ceiling.

The path knowledge belongs in one place. This removes the per-class copies and
points them at com.fongmi.android.tv.testutil.SourcePaths:

  * `path = c6Path(relative)`            -> `path = SourcePaths.resolve(relative)`
  * the inlined c6Path method body       -> deleted
  * the inlined varargs helper body      -> delegates to SourcePaths

Usage: python -I scripts/arch/dedupe_c6_resolvers.py [--dry-run]
"""

import glob
import os
import re
import sys

C6_METHOD = re.compile(
    r"\n    /\*\*\n(?:     \*[^\n]*\n)*     \*/\n"
    r"    private static Path c6Path\(String relative\) \{.*?\n    \}\n", re.S)

VARARGS = re.compile(
    r"    /\*\*\n(?:     \*[^\n]*\n)*     \*/\n"
    r"    private static Path (?P<name>\w+)\(String\.\.\. parts\) \{.*?\n    \}\n", re.S)

VARARGS_REPLACEMENT = """    private static Path {name}(String... parts) {{
        return SourcePaths.resolve(String.join("/", parts));
    }}
"""

IMPORT = "import com.fongmi.android.tv.testutil.SourcePaths;\n"


def ensure_import(src):
    if IMPORT in src:
        return src
    # After the last existing import, or after the package line.
    hits = list(re.finditer(r"^import [^\n]+;\n", src, re.M))
    if hits:
        at = hits[-1].end()
        return src[:at] + IMPORT + src[at:]
    pkg = re.search(r"^package [^\n]+;\n", src, re.M)
    return src[:pkg.end()] + "\n" + IMPORT + src[pkg.end():]


def main():
    dry = "--dry-run" in sys.argv
    changed = 0
    saved = 0

    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        before = src

        src = src.replace("path = c6Path(relative);", "path = SourcePaths.resolve(relative);")
        src = C6_METHOD.sub("\n", src or "")

        # The three varargs helpers now just delegate.
        src = VARARGS.sub(lambda m: VARARGS_REPLACEMENT.format(name=m.group("name")), src)

        if src != before:
            src = ensure_import(src)
            saved += len(before.splitlines()) - len(src.splitlines())
            changed += 1
            print("%-58s %+d line(s)" % (os.path.basename(path),
                                         len(src.splitlines()) - len(before.splitlines())))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(src)

    print("\n%d file(s) deduped, %d net line(s) removed" % (changed, saved))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
