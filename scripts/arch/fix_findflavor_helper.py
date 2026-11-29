"""Teach `findFlavorJavaPath(flavor)` that the flavour tree no longer exists.

Four test classes take the side as a runtime parameter:

    Path sourcePath = findFlavorJavaPath(\"leanback\").resolve(Path.of(..., \"VideoActivity.java\"));

    private static Path findFlavorJavaPath(String flavor) {
        Path moduleRelative = Path.of(\"src\", flavor, \"java\");
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of(\"app\", \"src\", flavor, \"java\");
    }

Neither branch exists after c6, and because the side is a parameter the caller
cannot be rewritten to a literal -- the helper has to translate it. The
replacement returns the main java root and stashes the side so call sites that
resolve a class file can append the Tv/Phone suffix. Since the call sites use
.resolve(...) straight after, the simplest correct shape is to return a Path
whose resolution applies the suffix: a small Path-returning helper cannot, so
instead the call sites go through SourcePaths.resolve with the side supplied.

Rather than guess at every call site shape, this rewrites the *helper* to return
the src/main root (which is where both implementations now live) and rewrites
the two call-site forms that need the suffix:

    findFlavorJavaPath(X).resolve(Path.of(..., \"Name.java\"))
      -> SourcePaths.resolveForSide(\"src/main/java/\" + tail, X)

Usage: python -I scripts/arch/fix_findflavor_helper.py [--dry-run]
"""

import glob
import os
import re
import sys

HELPER = re.compile(
    r'    private static Path findFlavorJavaPath\(String (?P<v>\w+)\) \{\n'
    r'(?:(?!    \}).)*?\n    \}\n', re.S)

HELPER_NEW = '''    /** c6 后 flavour 目录并入 main，同名类改成 XxxTv/XxxPhone；后缀重试交给 resolveForSide。 */
    private static Path findFlavorJavaPath(String @@V@@) {
        return Path.of("src", "main", "java");
    }
'''

IMPORT = "import com.fongmi.android.tv.testutil.SourcePaths;\n"


def ensure_import(src):
    if IMPORT in src:
        return src
    hits = list(re.finditer(r"^import [^\n]+;\n", src, re.M))
    if hits:
        return src[:hits[-1].end()] + IMPORT + src[hits[-1].end():]
    return src


CALL = re.compile(
    r'findFlavorJavaPath\((?P<side>[^)]+)\)\.resolve\(Path\.of\((?P<parts>[^;]*?)\)\)')

CALL_NEW = 'SourcePaths.resolveForSide(String.join("/", {parts}), {side})'


def main():
    dry = "--dry-run" in sys.argv
    total = calls = 0
    files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        if "resolveForSide" in src:
            continue
        m = HELPER.search(src)
        if not m:
            continue
        var = m.group("v")
        out = src[:m.start()] + HELPER_NEW.replace("@@V@@", var) + src[m.end():]

        def fix_call(c):
            nonlocal calls
            calls += 1
            return CALL_NEW.format(parts=c.group("parts"), side=c.group("side"))

        out = CALL.sub(fix_call, out)
        out = ensure_import(out)
        files += 1
        total += 1
        print("%-58s helper + %d call(s)" % (os.path.basename(path),
                                             len(CALL.findall(src))))
        if not dry:
            open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d helper(s), %d call site(s) retargeted" % (total, calls))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
