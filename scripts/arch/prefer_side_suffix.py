"""Flip the side resolvers to try the Tv/Phone suffix BEFORE the plain name.

repoint_test_helpers.py generated resolver bodies shaped like

    Path direct = dir.resolve(relative);
    if (Files.exists(direct)) return direct;
    String name = relative.getFileName().toString();
    if (name.endsWith(".java")) { ...stem + "Tv" + ".java"... }

Plain name first was correct while the flavour trees existed (the file WAS
named VideoActivity.java there). After c6 the plain file is the forwarding
shell, so this order silently resolves every side read to the shell and the
assertion then fails on a method the shell never had. VideoActivityLayoutTest
lost 113 failures to that single ordering.

Flipping it is safe for classes c6 never split: the suffix probe simply misses
and the plain name is still returned.

Usage: python -I scripts/arch/prefer_side_suffix.py [--dry-run]
"""

import glob
import os
import re
import sys

# The two-piece body a repoint_test_helpers.py resolver has today.
OLD = re.compile(
    r'(?P<i>[ ]+)Path direct = dir\.resolve\(relative\);\n'
    r'(?P=i)if \(Files\.exists\(direct\)\) return direct;\n'
    r'(?P=i)String name = relative\.getFileName\(\)\.toString\(\);\n'
    r'(?P=i)if \(name\.endsWith\("\.java"\)\) \{\n'
    r'(?P=i)    String stem = name\.substring\(0, name\.length\(\) - 5\);\n'
    r'(?P=i)    Path alt = direct\.resolveSibling\(stem \+ "(?P<side>Tv|Phone)\.java"\);\n'
    r'(?P=i)    if \(Files\.exists\(alt\)\) return alt;\n'
    r'(?P=i)\}\n'
    r'(?P=i)return direct;\n')

NEW = '''{i}// c6 之后裸名可能是只做分派的转发壳，后缀版才是实现；先试后缀。
{i}Path direct = dir.resolve(relative);
{i}String name = relative.getFileName().toString();
{i}if (name.endsWith(".java")) {{
{i}    String stem = name.substring(0, name.length() - 5);
{i}    Path alt = direct.resolveSibling(stem + "{side}.java");
{i}    if (Files.exists(alt)) return alt;
{i}}}
{i}return direct;
'''


def main():
    dry = "--dry-run" in sys.argv
    total = files = 0
    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        if "先试后缀" in src:
            continue

        def fix(m):
            return NEW.format(i=m.group("i"), side=m.group("side"))

        out, n = OLD.subn(fix, src)
        if n:
            total += n
            files += 1
            print("%-58s %d resolver(s)" % (os.path.basename(path), n))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d resolver(s) flipped across %d file(s)" % (total, files))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
