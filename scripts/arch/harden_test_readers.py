"""Teach every test-side `read(String relative)` helper the c6 path fallout.

110 test classes carry their own one-line reader, and they all start with

    Path path = Path.of(relative);
    if (!Files.exists(path) && relative.startsWith("app/")) path = Path.of(relative.substring(4));

That fallback compensates for the fact that Gradle runs tests with cwd = app/,
but it knows nothing about c6: a call like

    read("app/src/" + mode + "/java/.../VideoActivity.java")

still asks for app/src/mobile/... or app/src/leanback/..., which no longer
exist, and the file it wants is now VideoActivityPhone.java / VideoActivityTv.java
under src/main/java.

This rewrites the helper into a resolver that tries, in order:
    1. the path as given (and with the leading "app/" stripped)
    2. the same path with src/{leanback,mobile}/ rewritten to src/main/, trying
       the plain name then the Tv/Phone suffix
and, when nothing exists, THROWS with every path it tried instead of letting
readString raise a bare NoSuchFileException -- the runbook forbids silent skips.

The helper's body shape is recognised structurally, and any class whose helper
does not match the exact template is reported rather than guessed at.

Usage: python -I scripts/arch/harden_test_readers.py [--dry-run] [files...]
"""

import glob
import os
import re
import sys

# The two common one-liner shapes, with optional \r\n normalisation.
TEMPLATE = re.compile(
    r"(?P<indent>[ ]+)Path path = Path\.of\((?P<var>\w+)\);\n"
    r"[ ]+if \(!Files\.exists\(path\) && \2\.startsWith\(\"app/\"\)\) path = Path\.of\(\2\.substring\(4\)\);\n"
    r"[ ]+return Files\.readString\(path, StandardCharsets\.UTF_8\)(?P<crlf>\.replace\(\"\\\\r\\\\n\", \"\\\\n\"\))?;\n")

FLIP = """{indent}Path path = Path.of({var});
{indent}if (!Files.exists(path) && {var}.startsWith("app/")) path = Path.of({var}.substring(4));
{indent}if (!Files.exists(path)) path = c6Path({var});
{indent}return Files.readString(path, StandardCharsets.UTF_8){crlf};
"""

RESOLVER = '''
    /**
     * c6 之后 {@code app/src/{{leanback,mobile}}/...} 已不存在：两套实现搬进了
     * {@code src/main} 并改名为 {@code XxxTv} / {@code XxxPhone}。读取源码的测试
     * 因此需要在这里重定向一次，而不是各自去拼一个已经删除的目录。
     *
     * <p>依次尝试：原路径（含去掉 {@code app/} 前缀的变体）→ 把 flavour 段换成
     * {@code src/main} 的原文件名 → 加 {@code Tv}/{@code Phone} 后缀。全部落空时
     * 抛出带完整候选列表的异常：静默跳过会让断言在错误的前提下"通过"。
     */
    private static Path c6Path(String relative) {
        java.util.List<String> tried = new java.util.ArrayList<>();
        String normalised = relative.replace('\\\\', '/');
        if (normalised.startsWith("app/")) normalised = normalised.substring(4);
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("src/(leanback|mobile)/(?:main/)?(.*)$")
                .matcher(normalised);
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (matcher.find()) {
            String side = "leanback".equals(matcher.group(1)) ? "Tv" : "Phone";
            String tail = matcher.group(2);
            candidates.add("src/main/" + tail);
            int dot = tail.lastIndexOf('.');
            if (dot > 0) {
                candidates.add("src/main/" + tail.substring(0, dot) + side + tail.substring(dot));
            }
        } else {
            candidates.add(normalised);
        }
        for (String candidate : candidates) {
            tried.add(candidate);
            Path path = Path.of(candidate);
            if (Files.exists(path)) return path;
        }
        throw new IllegalStateException("no c6 successor for '" + relative + "'; tried " + tried);
    }
'''


def main():
    dry = "--dry-run" in sys.argv
    paths = [a for a in sys.argv[1:] if not a.startswith("--")] or \
        glob.glob("app/src/test/**/*.java", recursive=True)

    rewritten = skipped = 0
    unmatched = []

    for path in sorted(paths):
        src = open(path, encoding="utf-8").read()
        if "private static Path c6Path(" in src:
            skipped += 1
            continue

        m = TEMPLATE.search(src)
        if not m:
            if re.search(r"static String read\(String", src):
                unmatched.append(os.path.basename(path))
            continue

        new_body = FLIP.format(indent=m.group("indent"), var=m.group("var"),
                               crlf=m.group("crlf") or "")
        out = src[:m.start()] + new_body + src[m.end():]

        # Insert the resolver just above the `private static String read(...)`
        # declaration that owns this body -- anchoring on the method signature
        # instead of the body offset keeps the signature intact.
        signature = re.search(r"\n[ ]+(?:private|static)[^\n]*\bString\s+(?P<name>\w+)\s*\(String",
                              out[:m.start()])
        if not signature:
            unmatched.append(os.path.basename(path) + " (no enclosing signature)")
            continue
        insert_at = signature.start() + 1
        out = out[:insert_at] + RESOLVER.lstrip("\n") + "\n" + out[insert_at:]

        if not dry:
            open(path, "w", encoding="utf-8", newline="").write(out)
        rewritten += 1
        print("%-58s reader hardened" % os.path.basename(path))

    print("\n%d reader(s) hardened, %d already done" % (rewritten, skipped))
    if unmatched:
        print("\n%d class(es) have a hand-rolled reader this script does not model:" % len(unmatched))
        for name in unmatched[:20]:
            print("  " + name)
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
