"""Route the varargs `read(String... parts)` readers through SourcePaths.

These classes read source by segments rather than a full relative path:

    private static String read(String... parts) throws Exception {
        Path root = Files.exists(Path.of(\"src\", \"main\")) ? Path.of(\"\") : Path.of(\"app\");
        return Files.readString(root.resolve(Path.of(\"\", parts)), StandardCharsets.UTF_8);
    }

Callers pass the flavour segment as a literal -- read(\"src\", \"mobile\", \"java\", ...) --
so the side never gets mapped to src/main and never gets the Tv/Phone suffix, and
the read dies on a directory c6 deleted.

Delegating to SourcePaths.resolve gives both: the flavour segment is rewritten to
src/main and the file name is retried with the side suffix. SourcePaths throws
with the candidate list when nothing resolves, so a miss stays visible.

Usage: python -I scripts/arch/route_varargs_reads.py [--dry-run]
"""

import glob
import os
import re
import sys

VARARGS_READ = re.compile(
    r'    private static String read\(String\.\.\. (?P<var>\w+)\) throws Exception \{\n'
    r'(?:(?!    \}).)*?\n    \}\n', re.S)

REPLACEMENT = '''    private static String read(String... {var}) throws Exception {{
        return SourcePaths.read(String.join("/", {var}));
    }}
'''

IMPORT = "import com.fongmi.android.tv.testutil.SourcePaths;\n"


def ensure_import(src):
    if IMPORT in src:
        return src
    hits = list(re.finditer(r"^import [^\n]+;\n", src, re.M))
    if hits:
        return src[:hits[-1].end()] + IMPORT + src[hits[-1].end():]
    return src


def main():
    dry = "--dry-run" in sys.argv
    total = files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        if "SourcePaths.read(String.join" in src:
            continue

        def fix(m):
            return REPLACEMENT.format(var=m.group("var"))

        out, n = VARARGS_READ.subn(fix, src)
        if n:
            out = ensure_import(out)
            total += n
            files += 1
            print("%-58s %d reader(s)" % (os.path.basename(path), n))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d varargs reader(s) routed through SourcePaths, %d file(s)" % (total, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
