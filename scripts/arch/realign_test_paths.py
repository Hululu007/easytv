"""Reusable realignment helper for 4.6-c6 test source-text assertions.

Why this exists: the 4.6-c6 migration moved classes into tv/phone subpackages and
pooled layouts into app/src/main/res with _tv/_phone suffixes. Hundreds of
source-text assertions still build paths like

    findMobileJavaPath().resolve(Path.of("com", "fongmi", ..., "Foo.java"))
    findMobileResPath().resolve(Path.of("layout", "bar.xml"))

Rewriting these with a regex does not work:
  * a character class does not match the trailing ".java" segment, and
  * the nested parens in `Path.of(...)))` make non-greedy matching stop early.

So we scan paren depth from each `Path.of(` and rebuild the argument list from an
index of where the class / layout actually lives now.
"""

import glob
import os
import re


def index_java(main_root='app/src/main/java'):
    """class simple name -> list of package dirs (/-separated) under main_root.

    Some classes exist twice (dialog/tv/X.java and dialog/phone/X.java) with the SAME
    simple name, so the index must keep every candidate and let the caller pick by side.
    """
    out = {}
    for f in glob.glob(os.path.join(main_root, '**', '*.java'), recursive=True):
        out.setdefault(os.path.basename(f)[:-5], []).append(
            os.path.relpath(os.path.dirname(f), main_root).replace(os.sep, '/'))
    return out


def index_layouts(layout_roots=('app/src/main/res',)):
    """layout base name -> set of suffixes present ('tv' / 'phone' / '')."""
    out = {}
    for root in layout_roots:
        for f in glob.glob(os.path.join(root, 'layout*', '*.xml')):
            name = os.path.basename(f)[:-4]
            m = re.match(r'(.+)_(tv|phone)$', name)
            if m:
                out.setdefault(m.group(1), set()).add(m.group(2))
            else:
                out.setdefault(name, set()).add('')
    return out


def _scan_args(src, start):
    """Return (arg_text, end_pos) for the call whose '(' is at start."""
    i = start + 1
    depth = 1
    while i < len(src) and depth:
        if src[i] == '(':
            depth += 1
        elif src[i] == ')':
            depth -= 1
        i += 1
    return src[start + 1:i - 1], i


def _pick(dirs, want):
    """Prefer the dir whose last segment equals *want* ('tv' / 'phone')."""
    if want:
        for d in dirs:
            if d.split('/')[-1] == want:
                return d
    return dirs[0] if dirs else None


def realign(path, java_index=None, layout_index=None):
    """Rewrite Path.of(...) calls in *path*. Returns (java_hits, layout_hits)."""
    java_index = java_index if java_index is not None else index_java()
    layout_index = layout_index if layout_index is not None else index_layouts()
    src = open(path, encoding='utf-8').read()
    out, pos, jh, lh = [], 0, 0, 0
    marker = 'Path.of('
    while True:
        i = src.find(marker, pos)
        if i < 0:
            out.append(src[pos:])
            break
        # the helper may sit on an earlier line (multi-line Path.of calls)
        # take the *nearest* helper before this Path.of( so a preceding statement
        # using the other side does not leak in
        back = src[max(0, i - 400):i]
        m_mobile = back.rfind('findMobile')
        m_lean = back.rfind('findLeanback')
        if m_mobile > m_lean:
            want = 'phone'
        elif m_lean >= 0:
            want = 'tv'
        else:
            # findMainResPath()/findMainJavaPath() name no side. Use the statement that
            # *contains* this Path.of( : walk back to the previous ';' or '{' and inspect it.
            start = max(back.rfind(';'), back.rfind('{'), back.rfind('}'))
            stmt = back[start + 1:] if start >= 0 else back
            low = stmt.lower()
            want = 'phone' if 'mobile' in low else ('tv' if ('leanback' in low or ' tv' in low) else None)
        inner, end = _scan_args(src, i + len(marker) - 1)
        parts = re.findall(r'"([\w.]+)"', inner)
        repl = None
        if parts:
            last = parts[-1]
            if last.endswith('.java'):
                base = last[:-5]
                if base in java_index:
                    d = _pick(java_index[base], want)
                    newargs = ', '.join(f'"{x}"' for x in d.split('/'))
                    repl = f'Path.of({newargs}, "{base}.java")'
                    jh += 1
            elif last.endswith('.xml'):
                base = last[:-4]
                sides = layout_index.get(base, set())
                if want and want in sides:
                    suffix = want
                else:
                    suffix = 'phone' if 'phone' in sides else ('tv' if 'tv' in sides else None)
                if suffix and len(parts) >= 2:
                    # keep everything up to (but excluding) the file name, then append the
                    # side-suffixed name. parts[-2] is the "layout" / "layout-land" segment.
                    head = [f'"{x}"' for x in parts[:-1]]
                    head.append(f'"{base}_{suffix}.xml"')
                    repl = f'Path.of({", ".join(head)})'
                    lh += 1
        out.append(src[pos:i])
        out.append(repl if repl else src[i:end])
        pos = end
    new = ''.join(out)
    if new != src:
        open(path, 'w', encoding='utf-8', newline='').write(new)
    return jh, lh


def rewrite_side_helpers(path):
    """Point findMobileJavaPath()/findLeanbackJavaPath() at main/java.

    The realign() pass already rewrote the Path.of(...) arguments to include the
    tv/phone subpackage, so the helper only needs to resolve from main.
    """
    src = open(path, encoding='utf-8').read()
    out = src
    for fn in ('findMobileJavaPath', 'findLeanbackJavaPath'):
        old_a = f'Path.of("src", "mobile", "java")'
        old_b = f'Path.of("app", "src", "mobile", "java")'
        if fn == 'findLeanbackJavaPath':
            old_a = f'Path.of("src", "leanback", "java")'
            old_b = f'Path.of("app", "src", "leanback", "java")'
        # replace only inside this helper's body
        idx = out.find(f'private static Path {fn}()')
        if idx < 0:
            continue
        end = out.find(chr(10) + '    }', idx)
        body = out[idx:end]
        nb = body.replace(old_a, 'Path.of("src", "main", "java")').replace(old_b, 'Path.of("app", "src", "main", "java")')
        out = out[:idx] + nb + out[end:]
    if out != src:
        open(path, 'w', encoding='utf-8', newline='').write(out)
    return out != src


if __name__ == '__main__':
    import sys
    ji = index_java()
    li = index_layouts()
    for p in sys.argv[1:]:
        print(p, realign(p, ji, li))
