"""Make the `sourcePath(sourceSet, kind)` family resolve to main, with suffix retry.

Three classes build a root then resolve a file name against it:

    private static Path sourcePath(String sourceSet, String kind) {
        Path moduleRelative = Path.of("src", sourceSet, kind);
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of("app", "src", sourceSet, kind);
    }

For sourceSet == "main" this is fine. For "mobile"/"leanback" it is dead: c6
deleted those trees. The callers then do read(root.resolve(".../VideoActivity.java"))
and die on NoSuchFileException.

Fix: the flavour branch returns the main root (src/main/<kind>), and the
class's read(Path) gains a SourcePaths.resolve fallback so a file name that was
renamed to XxxTv / XxxPhone still resolves. read(Path) is the single funnel every
assertion in these classes goes through, so one edit per class covers all sites.

Usage: python -I scripts/arch/fix_sourcepath_helpers.py [--dry-run]
"""

import glob
import os
import re
import sys

OLD_SOURCEPATH = re.compile(
    r'    private static Path sourcePath\(String sourceSet, String kind\) \{\n'
    r'[ ]+Path moduleRelative = Path\.of\("src", sourceSet, kind\);\n'
    r'[ ]+if \(Files\.exists\(moduleRelative\)\) return moduleRelative;\n'
    r'[ ]+return Path\.of\("app", "src", sourceSet, kind\);\n'
    r'    \}\n')

NEW_SOURCEPATH = '''    /**
     * 源集根。c6 之后只有 {@code main} 存在；{@code mobile}/{@code leanback} 的调用点
     * 统一落到 main，再靠 {@link #read(Path)} 里的 SourcePaths 回退补上 Tv/Phone 后缀。
     */
    private static Path sourcePath(String sourceSet, String kind) {
        Path moduleRelative = Path.of("src", "main", kind);
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of("app", "src", "main", kind);
    }
'''

OLD_READ = re.compile(
    r'    private static String read\(Path path\) throws Exception \{\n'
    r'[ ]+return new String\(Files\.readAllBytes\(path\), StandardCharsets\.UTF_8\);\n'
    r'    \}\n')

NEW_READ = '''    /** 读文件；路径不存在时交给 SourcePaths 补 Tv/Phone 后缀（见 sourcePath 的注释）。 */
    private static String read(Path path) throws Exception {
        if (!Files.exists(path)) path = SourcePaths.resolve(path.toString());
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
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


def main():
    dry = "--dry-run" in sys.argv
    total = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        before = src
        src = OLD_SOURCEPATH.sub(NEW_SOURCEPATH, src)
        src = OLD_READ.sub(NEW_READ, src)
        if src != before:
            src = ensure_import(src)
            total += 1
            print("%-58s sourcePath + read" % os.path.basename(path))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(src)
    print("\n%d file(s) updated" % total)
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
