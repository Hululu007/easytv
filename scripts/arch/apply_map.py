"""Rewrite stale flavour-era paths in test sources to their current locations.

missing_map.py reports WHAT moved; this applies the edits. It only touches the
literal path strings, never the assertions around them, so a wrong mapping
shows up as an unchanged failing assertion rather than a silently weakened test.

Resolution order for a stale path:
  1. main/res or main/java at the same relative name
  2. the _tv / _phone (or Tv / Phone) variants under main
  3. give up and report -- never invent a path

Usage:
  python scripts/arch/apply_map.py --dry-run app/src/test/.../FooTest.java
  python scripts/arch/apply_map.py app/src/test/.../FooTest.java
"""

import glob
import os
import re
import sys

LITERAL_RX = re.compile(r'(app/)?src/(leanback|mobile)/(java|res)/([\w./-]+\.(?:java|xml))')
# Tests also build paths one segment at a time:
#   Path.of("src", "mobile", "java", "com", ..., "ControlDialog.java")
# The literal scan above cannot see those, so match them separately and rewrite
# the segment list in place.
SEGMENTS_RX = re.compile(
    r'Path\.of\(\s*((?:"(?:app|src|leanback|mobile|java|res|[\w./-]+)"\s*,\s*)*"[\w./-]+\.(?:java|xml)")\s*\)')


def index_by_basename(roots):
    out = {}
    for root in roots:
        for path in glob.glob(os.path.join(root, "**", "*"), recursive=True):
            if os.path.isfile(path):
                out.setdefault(os.path.basename(path), []).append(
                    path.replace(os.sep, "/"))
    return out


INDEX = index_by_basename(("app/src/main", "app/src/leanback", "app/src/mobile"))


def candidates(name):
    """Successor basenames to try, in preference order."""
    stem, ext = os.path.splitext(name)
    if ext == ".java":
        return [name, stem + "Tv.java", stem + "Phone.java"]
    return [name, stem + "_tv.xml", stem + "_phone.xml"]


def resolve(prefix, side, kind, tail):
    """Return the replacement relative path (with its original app/ prefix kept)."""
    full = os.path.join("app", "src", side, kind, tail)
    if os.path.exists(full):
        return None  # still valid; nothing to do
    name = os.path.basename(tail)
    wanted = "Phone" if side == "mobile" else "Tv"
    wanted_xml = "_phone" if side == "mobile" else "_tv"
    hits = []
    for cand in candidates(name):
        hits.extend(h for h in INDEX.get(cand, []) if "/main/" in h)
    if not hits:
        return "MISSING"
    # The side the original path named decides which twin to pick: a test that
    # read src/mobile/.../SiteDialog.java must keep asserting on the phone
    # dialog, not silently start checking the TV one. Collect every candidate
    # FIRST -- returning on the first non-empty candidate list would always
    # resolve to the Tv twin simply because "Tv" sorts before "Phone" here.
    hits = sorted(set(hits), key=lambda h: (
        0 if (wanted in os.path.basename(h) or wanted_xml in os.path.basename(h)) else 1,
        len(h)))
    rel = hits[0]
    if prefix:
        return rel  # index paths already start with app/
    return rel[len("app/"):]


def apply(path, dry_run):
    src = open(path, encoding="utf-8").read()
    changes = []

    # --- pass 1: segment-style Path.of("src", "mobile", "java", ..., "X.java")
    def fix_segments(m):
        segs = re.findall(r'"([^"]+)"', m.group(1))
        if not segs or segs[0] not in ("src", "app"):
            return m.group(0)
        try:
            i = segs.index("leanback" if "leanback" in segs else "mobile")
        except ValueError:
            return m.group(0)
        if i == 0:
            return m.group(0)
        side = segs[i]
        kind = segs[i + 1] if segs[i + 1] in ("java", "res") else None
        if kind is None:
            return m.group(0)
        tail = "/".join(segs[i + 2:])
        new = resolve("app/" if segs[0] == "app" else "", side, kind, tail)
        if new is None:
            return m.group(0)
        if new == "MISSING":
            changes.append((m.group(0), None))
            return m.group(0)
        changes.append((m.group(0), new))
        parts = new.split("/")
        return "Path.of(" + ", ".join(f'"{p}"' for p in parts) + ")"

    out = SEGMENTS_RX.sub(fix_segments, src)

    # --- pass 2: plain string literals
    pieces, pos = [], 0
    for m in LITERAL_RX.finditer(out):
        new = resolve(m.group(1) or "", m.group(2), m.group(3), m.group(4))
        if new is None:
            continue
        pieces.append(out[pos:m.start()])
        if new == "MISSING":
            pieces.append(m.group(0))
            changes.append((m.group(0), None))
        else:
            pieces.append(new)
            changes.append((m.group(0), new))
        pos = m.end()
    pieces.append(out[pos:])
    final = "".join(pieces)

    if not dry_run and any(c[1] for c in changes):
        open(path, "w", encoding="utf-8", newline="").write(final)
    return changes


def main():
    dry = "--dry-run" in sys.argv
    files = [a for a in sys.argv[1:] if not a.startswith("--")]
    total = miss = 0
    for path in files:
        for old, new in apply(path, dry):
            total += 1
            rel = os.path.relpath(path, ".").replace(os.sep, "/")
            if new is None:
                miss += 1
                print(f"  NO SUCCESSOR  {old}")
            else:
                print(f"  {old}\n    -> {new}")
        if total:
            print(f"({rel})")
    print(f"\n{total} stale path(s), {miss} without a successor"
          + (" [dry run]" if dry else ""))


if __name__ == "__main__":
    main()
