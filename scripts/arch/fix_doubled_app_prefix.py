"""Make `root.resolve(Path.of("app", "src", ...))` agree with what root means.

Test classes resolve paths against a root that comes from one of two helpers,
and they must be treated differently:

  moduleRoot()/mainRoot()  -> app module root, i.e. "." when cwd is app/ and
                              "app" when cwd is the repo. Re-adding the "app"
                              segment yields app/app/src, which never exists.
  findRepositoryRoot()     -> repo root, i.e. "." or "..". The "app" segment
                              is REQUIRED here; dropping it breaks the path.

So the fix is per class, keyed on which helper feeds the variable that the
resolve() call chains from. Anything not confidently classified is reported and
left alone.

Usage: python -I scripts/arch/fix_doubled_app_prefix.py [--dry-run]
"""

import glob
import os
import re
import sys

RESOLVE_APP = re.compile(r'(?P<var>\w+)\.resolve\(Path\.of\(\s*"app"\s*,\s*"src"\s*,')

# Which helper feeds the root variable.
MODULE_HELPERS = re.compile(
    r'Path\s+(?P<var>\w+)\s*=\s*(?:moduleRoot|mainRoot)\s*\(\s*\)\s*;')
REPO_HELPERS = re.compile(
    r'Path\s+(?P<var>\w+)\s*=\s*(?:findRepositoryRoot|repositoryRoot|repoRoot)\s*\(\s*\)\s*;')


def main():
    dry = "--dry-run" in sys.argv
    changed = files = 0
    ambiguous = []

    for path in sorted(glob.glob("app/src/test/**/*.java", recursive=True)):
        src = open(path, encoding="utf-8").read()
        if not RESOLVE_APP.search(src):
            continue

        module_vars = set(MODULE_HELPERS.findall(src))
        repo_vars = set(REPO_HELPERS.findall(src))
        hits = {m.group("var") for m in RESOLVE_APP.finditer(src)}

        fixable = hits & module_vars
        keep = hits & repo_vars
        unknown = hits - module_vars - repo_vars

        if unknown:
            ambiguous.append((os.path.basename(path), sorted(unknown)))
        if not fixable:
            continue

        def fix(m):
            if m.group("var") in fixable:
                return '%s.resolve(Path.of("src", ' % m.group("var")
            return m.group(0)

        out, n = RESOLVE_APP.subn(fix, src)
        if n and out != src:
            changed += n
            files += 1
            note = " (kept repo-root vars: %s)" % ",".join(sorted(keep)) if keep else ""
            print("%-58s %2d fixed%s" % (os.path.basename(path), n, note))
            if not dry:
                open(path, "w", encoding="utf-8", newline="").write(out)

    print("\n%d resolve() call(s) fixed across %d file(s)" % (changed, files))
    if ambiguous:
        print("\n%d file(s) chain resolve() off a variable this script cannot classify:"
              % len(ambiguous))
        for name, variables in ambiguous:
            print("  %-52s %s" % (name, ", ".join(variables)))
    print("[dry run] no files written" if dry else "files written")


if __name__ == "__main__":
    main()
