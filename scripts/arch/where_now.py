"""Map an old (flavour-era) source path to where the file lives now.

The 4.6-c6 migration moved classes out of app/src/{leanback,mobile} into
app/src/main, sometimes into a tv/ or phone sub-package and sometimes with a
Tv/Phone class-name suffix. Tests still assert the old paths, so this resolves
the new one from the basename alone.

Usage: python scripts/arch/where_now.py SearchActivity.java menu_nav.xml
"""

import glob
import os
import sys


def index_java(root="app/src/main/java"):
    out = {}
    for path in glob.glob(os.path.join(root, "**", "*.java"), recursive=True):
        out.setdefault(os.path.basename(path), []).append(
            os.path.relpath(path, ".").replace(os.sep, "/"))
    return out


def index_res(root="app/src/main/res"):
    out = {}
    for path in glob.glob(os.path.join(root, "**", "*"), recursive=True):
        if os.path.isfile(path):
            out.setdefault(os.path.basename(path), []).append(
                os.path.relpath(path, ".").replace(os.sep, "/"))
    return out


def main(names):
    java, res = index_java(), index_res()
    for name in names:
        key = os.path.basename(name)
        hits = java.get(key) or res.get(key) or []
        print(f"{key}:")
        for hit in sorted(hits):
            print(f"    {hit}")
        if not hits:
            print("    (not found)")


if __name__ == "__main__":
    main(sys.argv[1:])
