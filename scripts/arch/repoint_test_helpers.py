"""Point test-side "flavour path" helpers at the merged main tree.

After 4.6-c6 there are no app/src/{leanback,mobile} directories: the two UI
implementations live in app/src/main as XxxTv / XxxPhone. Hundreds of source-text
tests still call helpers like

    findMobileJavaPath().resolve(Path.of("com", ..., "VideoActivity.java"))

which now resolve to a path that does not exist. Rather than rewrite every call
site, this rewrites the *helpers* so they return a main-rooted path and retry the
file name with the matching Tv/Phone suffix.

Two helper families are handled:

  * `findXxxJavaPath()` returning a Path root, used with `.resolve(...)`
  * `readXxxJava(String... parts)` reading a file directly

Usage: python scripts/arch/repoint_test_helpers.py [--dry-run] [paths...]
"""

import glob
import os
import re
import sys

ROOT_FN = '''    private static Path {name}() {{
        // 4.6-c6：flavour 源集已合并进 main，两侧实现改名为 XxxTv / XxxPhone。
        // 这里返回 main 根，真正的按侧选择由 {resolver} 完成。
        Path moduleRelative = Path.of("src", "main", "java");
        return Files.exists(moduleRelative) ? moduleRelative : Path.of("app", "src", "main", "java");
    }}
'''

RESOLVER = '''    /**
     * 先按原名找，找不到再试加 {side} 后缀的版本（c6 拆名的产物）。
     * 只用于测试读取源码，两个候选都基于 app/src/main/java。
     */
    private static Path {resolver}(Path dir, Path relative) {{
        Path direct = dir.resolve(relative);
        if (Files.exists(direct)) return direct;
        String name = relative.getFileName().toString();
        if (name.endsWith(".java")) {{
            String stem = name.substring(0, name.length() - 5);
            Path alt = direct.resolveSibling(stem + "{side}.java");
            if (Files.exists(alt)) return alt;
        }}
        return direct;
    }}
'''

READ_SIDE = '''    private static String {name}(String... parts) throws Exception {{
        for (Path root : new Path[]{{Path.of("src", "main", "java"), Path.of("app", "src", "main", "java")}}) {{
            Path path = root;
            for (String part : parts) path = path.resolve(part);
            if (Files.exists(path)) return Files.readString(path, StandardCharsets.UTF_8);
            String leaf = path.getFileName().toString();
            if (leaf.endsWith(".java")) {{
                String stem = leaf.substring(0, leaf.length() - 5);
                Path alt = path.resolveSibling(stem + "{side}.java");
                if (Files.exists(alt)) return Files.readString(alt, StandardCharsets.UTF_8);
            }}
        }}
        Path path = Path.of("src", "main", "java");
        for (String part : parts) path = path.resolve(part);
        return Files.readString(path, StandardCharsets.UTF_8);
    }}
'''

FIND_RX = re.compile(
    r'    private static Path (find(?:Mobile|Leanback)JavaPath)\(\) \{.*?\n    \}', re.S)
READ_RX = re.compile(
    r'    private static String (read(?:Mobile|Leanback)Java)\(String\.\.\. \w+\) throws Exception \{.*?\n    \}', re.S)


def side_of(name):
    return "Phone" if "Mobile" in name else "Tv"


def patch(path, dry):
    src = open(path, encoding="utf-8").read()
    hits = []

    def fix_find(m):
        name = m.group(1)
        side = side_of(name)
        resolver = "resolveSide" + side
        hits.append(name)
        return ROOT_FN.format(name=name, resolver=resolver) + "\n" + \
            RESOLVER.format(side=side, resolver=resolver)

    def fix_read(m):
        name = m.group(1)
        hits.append(name)
        return READ_SIDE.format(name=name, side=side_of(name))

    out = FIND_RX.sub(fix_find, src)
    out = READ_RX.sub(fix_read, out)

    # rewrite the call sites that used the Path-root form
    out = re.sub(r'findMobileJavaPath\(\)\.resolve\(', 'resolveSidePhone(findMobileJavaPath(), ', out)
    out = re.sub(r'findLeanbackJavaPath\(\)\.resolve\(', 'resolveSideTv(findLeanbackJavaPath(), ', out)

    if out != src and not dry:
        open(path, "w", encoding="utf-8", newline="").write(out)
    return hits


def main():
    dry = "--dry-run" in sys.argv
    paths = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not paths:
        paths = glob.glob("app/src/test/**/*.java", recursive=True)
    total = 0
    for p in sorted(paths):
        hits = patch(p, dry)
        if hits:
            total += len(hits)
            print(f"{os.path.basename(p):55s} {', '.join(sorted(set(hits)))}")
    print(f"\n{total} helper(s) repointed" + (" [dry run]" if dry else ""))


if __name__ == "__main__":
    main()
