"""Give the `source(String... parts)` varargs helpers a c6 side-suffix retry.

These ten classes build a path by resolving segments,

    private static Path source(String... parts) {
        Path path = Path.of("src");
        for (String part : parts) path = path.resolve(part);
        if (Files.exists(path)) return path;
        ...
    }

and call it as source("leanback", "java", ..., "HomeActivity.java"). After c6
the flavour segment no longer exists and the class was renamed, so the last
segment needs a Tv/Phone retry while the leading flavour segment is dropped in
favour of "main".

The rewrite keeps the original two-root search (src/ then app/src/) and adds a
third attempt that maps leanback->Tv / mobile->Phone on the file name.

Usage: python -I scripts/arch/fix_varargs_sources.py [--dry-run] [files...]
"""

import glob
import os
import re
import sys

OLD = re.compile(
    r"(?P<indent>[ ]+)private static Path (?P<name>\w+)\(String\.\.\. \w+\) \{\n"
    r"[ ]+Path path = Path\.of\(\"src\"\);\n"
    r"[ ]+for \(String part : \w+\) path = path\.resolve\(part\);\n"
    r"[ ]+if \(Files\.exists\(path\)\) return path;\n"
    r"[ ]+path = Path\.of\(\"app\", \"src\"\);\n"
    r"[ ]+for \(String part : \w+\) path = path\.resolve\(part\);\n"
    r"[ ]+return path;\n"
    r"[ ]+\}\n")

NEW = '''@@I@@/**
@@I@@ * 依次尝试 {@code src/...}、{@code app/src/...}，最后再试一次「把 flavour 段换成 main、
@@I@@ * 文件名加 Tv/Phone 后缀」——c6 之后两套实现搬进 main 并改了名，这里替调用点兜住。
@@I@@ * 三者都不存在时抛出带候选列表的异常，不静默返回一个不存在的路径。
@@I@@ */
@@I@@private static Path @@NAME@@(String... parts) {
@@I@@    java.util.List<Path> candidates = new java.util.ArrayList<>();
@@I@@    for (Path root : java.util.List.of(Path.of("src"), Path.of("app", "src"))) {{
@@I@@        Path path = root;
@@I@@        for (String part : parts) path = path.resolve(part);
@@I@@        candidates.add(path);
@@I@@    }}
@@I@@    Path main = Path.of("app", "src", "main");
@@I@@    for (int i = 1; i < parts.length; i++) main = main.resolve(parts[i]);
@@I@@    candidates.add(main);
@@I@@    if (parts.length > 1 && parts[parts.length - 1].endsWith(".java")) {{
@@I@@        String last = parts[parts.length - 1];
@@I@@        String stem = last.substring(0, last.length() - 5);
@@I@@        String side = "leanback".equals(parts[0]) ? "Tv" : "Phone";
@@I@@        Path withSide = main.resolveSibling(stem + side + ".java");
@@I@@        candidates.add(withSide);
@@I@@    }}
@@I@@    for (Path candidate : candidates) if (Files.exists(candidate)) return candidate;
@@I@@    throw new IllegalStateException("no c6 successor for " + String.join("/", parts)
@@I@@            + "; tried " + candidates);
@@I@@}
'''


def main():
    dry = "--dry-run" in sys.argv
    paths = [a for a in sys.argv[1:] if not a.startswith("--")] or \
        glob.glob("app/src/test/**/*.java", recursive=True)

    rewritten = 0
    for path in sorted(paths):
        src = open(path, encoding="utf-8").read()
        if "no c6 successor for" in src:
            continue

        def fix(m):
            return NEW.replace("@@I@@", m.group("indent")).replace("@@NAME@@", m.group("name"))

        out = OLD.sub(fix, src)
        if out != src:
            rewritten += 1
            print("%-58s varargs helper" % os.path.basename(path))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d varargs helper(s) rewritten" % rewritten)
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
