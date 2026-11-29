"""Rewrite the remaining `for (Path root : List.of(findXJavaPath(), ...))` loops.

repoint_test_helpers.py replaced the two helper bodies with main-rooted
resolvers, but its call-site regex only understood the `.resolve(` form. Nine
loops in VideoActivityLayoutTest build the two roots with `List.of(...)` and
resolve the flavour-relative path themselves, so they no longer compile.

Those loops are c6 category-1c "both sides have X" assertions: after the split
VideoActivityTv and VideoActivityPhone are two independent classes, and the
property under test (updateVod only replaces history when the key changes, the
TMDB match reloads cross-source history, ...) has to hold in BOTH. Deleting
them would drop real coverage, so the loop is kept and repointed at the two
merged classes.

Usage: python -I scripts/arch/repoint_side_loops.py [--dry-run]
"""

import re
import sys

TARGET = "app/src/test/java/com/fongmi/android/tv/ui/activity/VideoActivityLayoutTest.java"

# `for (Path root : List.of(findAJavaPath(), findBJavaPath())) {` followed by
# `Path sourcePath = root.resolve(...VideoActivity.java);`
LOOP_RX = re.compile(
    r"for \(Path root : List\.of\(find(?:Mobile|Leanback)JavaPath\(\), "
    r"find(?:Mobile|Leanback)JavaPath\(\)\)\) \{\n"
    r"(\s+)Path sourcePath = root\.resolve\(Path\.of\((?P<parts>[^)]*)\)\);\n")

REPLACEMENT = """for (Path sourcePath : List.of(phoneSrc(VIDEO_ACTIVITY), tvSrc(VIDEO_ACTIVITY))) {{
{gap}assertTrue(sourcePath + " must exist after the c6 split", Files.exists(sourcePath));
"""

# One shared constant for the flavour-relative path the loops were building.
CONST = """    /**
     * 两侧实现在 c6 后是两个独立类，但源文件相对路径同名；{@link #phoneSrc}/{@link #tvSrc}
     * 会把它解析成 VideoActivityPhone.java / VideoActivityTv.java。
     */
    private static final Path VIDEO_ACTIVITY =
            Path.of("com", "fongmi", "android", "tv", "ui", "activity", "VideoActivity.java");

"""


def main():
    dry = "--dry-run" in sys.argv
    src = open(TARGET, encoding="utf-8").read()
    before = src

    hits = []

    def fix(m):
        gap = m.group(1)
        hits.append(m.group("parts"))
        return REPLACEMENT.format(gap=gap)

    src, n = LOOP_RX.subn(fix, src)
    print("rewrote %d List.of loop(s); distinct parts: %d" % (n, len(set(hits))))
    if not n:
        raise SystemExit("ERROR: nothing matched — the file changed shape, inspect before forcing")

    # Insert the shared constant right before the first helper that uses it.
    anchor = "    // 4.6-c6: flavour 源集已并入 main，两侧实现改名为 XxxTv / XxxPhone。\n"
    if CONST not in src:
        if anchor not in src:
            raise SystemExit("ERROR: helper anchor comment not found; cannot place VIDEO_ACTIVITY safely")
        src = src.replace(anchor, CONST + anchor, 1)

    # phoneSrc/tvSrc take the flavour-relative path; confirm they still exist.
    for helper in ("private static Path phoneSrc(", "private static Path tvSrc("):
        if helper not in src:
            raise SystemExit("ERROR: missing helper %r" % helper)

    # The one loop body that branches on `root.equals(findMobileJavaPath())` is a
    # "the two sides do it differently" lock. After c6 the difference is carried
    # by the two classes themselves, so the identity test is replaced by an
    # explicit per-side expectation map: same coverage, no reference to a root
    # that no longer exists.
    identity = """            String initialBinding = root.equals(findMobileJavaPath())
                    ? "boolean initialBinding = mEpisodeAdapter == null || mEpisodeAdapter.isEmpty();"
                    : "boolean initialBinding = mEpisodeAdapter.getItemCount() == 0;";"""
    per_side = """            String initialBinding = initialBindingFor(sourcePath);"""
    if identity in src:
        src = src.replace(identity, per_side, 1)
        identity_hits = 1
    else:
        identity_hits = 0

    helper = '''    /**
     * c6 之后手机上用 {@code mEpisodeAdapter == null || isEmpty()} 判首次绑定，
     * 电视上用 {@code getItemCount() == 0}——这是两套实现各自的历史写法，
     * 由 {@code VideoActivityPhone} / {@code VideoActivityTv} 两个独立类承载。
     * 断言仍然要逐侧成立，只是不再靠「哪个 root」来判断自己在哪一侧。
     */
    private static String initialBindingFor(Path sourcePath) {
        return sourcePath.getFileName().toString().contains("Phone")
                ? "boolean initialBinding = mEpisodeAdapter == null || mEpisodeAdapter.isEmpty();"
                : "boolean initialBinding = mEpisodeAdapter.getItemCount() == 0;";
    }

'''
    if "private static String initialBindingFor(" not in src:
        marker = "    private static Path phoneSrc("
        src = src.replace(marker, helper + marker, 1)

    print("identity branches rewritten: %d" % identity_hits)

    if src != before and not dry:
        open(TARGET, "w", encoding="utf-8", newline="").write(src)
    print("VIDEO_ACTIVITY constant present: %s" % (CONST in src))
    print("[dry run] no files written" if dry else "wrote %s" % TARGET)


if __name__ == "__main__":
    main()
