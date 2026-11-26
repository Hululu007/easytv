"""video-activity-cmp.py - method-level token comparison of the two VideoActivity copies.

Stage 3.4 (plan 4.6.4) step 1 asks: which methods can be hoisted into a shared kernel
because both sides are line-identical or equivalent? This script answers that with a
deliberately strict caliber; see docs/tasks/T5-3.4-videoactivity-kernel-feasibility.md
for the measured result and the two false-positive corrections that produced it.

Usage:
  python -I scripts/arch/video-activity-cmp.py <leanback.java> <mobile.java> <out.json>

Original docstring follows.

Plan §4.6.4 step 1: identify methods whose bodies are line-identical or equivalent
after normalising whitespace/literals, so they can be hoisted into a shared kernel.

This version keys on (name, arity) and stores the body text directly, so line numbers
are only reported for convenience and never used for lookups across files.
"""
import re
import sys
import json

BS = chr(92)
Q = chr(34)
SQ = chr(39)
NL = chr(10)


def strip_noise(src, blank_literals=False):
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == Q:
            j = i + 1
            while j < n:
                if src[j] == BS:
                    j += 2
                    continue
                if src[j] == Q:
                    j += 1
                    break
                j += 1
            out.append(Q + ("<STR>" if blank_literals else src[i + 1:j - 1]) + Q)
            i = j
            continue
        if c == SQ:
            j = i + 1
            while j < n:
                if src[j] == BS:
                    j += 2
                    continue
                if src[j] == SQ:
                    j += 1
                    break
                j += 1
            out.append(SQ + ("<CH>" if blank_literals else src[i + 1:j - 1]) + SQ)
            i = j
            continue
        if c == '/' and i + 1 < n and src[i + 1] == '/':
            while i < n and src[i] != NL:
                out.append(' ')
                i += 1
            continue
        if c == '/' and i + 1 < n and src[i + 1] == '*':
            i += 2
            while i + 1 < n and not (src[i] == '*' and src[i + 1] == '/'):
                out.append(NL if src[i] == NL else ' ')
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


SIG = re.compile(
    r'^[ \t]*(?:@[\w.]+(?:\([^)]*\))?[ \t]*\r?\n[ \t]*)*'
    r'(?:(?:public|private|protected|static|final|abstract|synchronized|native|default)[ \t]+)*'
    r'([\w<>\[\],.?\s]+?)[ \t]+(\w+)[ \t]*\(([^)]*)\)[ \t\r\n]*(?:throws [\w., \t]+)?\{',
    re.M)

NOT_METHOD = {"if", "for", "while", "switch", "catch", "synchronized", "return",
              "new", "else", "try", "do", "assert", "throw"}


def line_index(src):
    offs = [0]
    for i, ch in enumerate(src):
        if ch == NL:
            offs.append(i + 1)
    return offs


def line_of(offs, pos):
    lo, hi = 0, len(offs) - 1
    while lo < hi:
        mid = (lo + hi + 1) // 2
        if offs[mid] <= pos:
            lo = mid
        else:
            hi = mid - 1
    return lo + 1


def split_methods(src):
    """Return list of {name, arity, start_line, end_line, raw, clean}."""
    clean = strip_noise(src, blank_literals=False)
    offs = line_index(src)
    methods = []
    last_end = -1
    for m in SIG.finditer(clean):
        if m.start() < last_end:
            continue
        ret = m.group(1).strip()
        name = m.group(2)
        params = m.group(3).strip()
        if name in NOT_METHOD:
            continue
        rp = ret.split()
        if rp and rp[-1] in ("class", "interface", "enum", "record"):
            continue
        arity = 0 if not params else params.count(',') + 1
        brace = clean.index('{', m.end() - 1)
        depth = 0
        i = brace
        while i < len(clean):
            ch = clean[i]
            if ch == '{':
                depth += 1
            elif ch == '}':
                depth -= 1
                if depth == 0:
                    break
            i += 1
        if depth != 0:
            continue
        raw = src[m.start():i + 1]
        methods.append({
            "name": name,
            "arity": arity,
            "start_line": line_of(offs, m.start()),
            "end_line": line_of(offs, i),
            "raw": raw,
            "clean": clean[m.start():i + 1],
        })
        last_end = i + 1
    return methods


def squash(text):
    # Only normalise horizontal whitespace. Newlines are preserved on purpose:
    # collapsing them made a method that lost a whole statement compare equal.
    lines = [re.sub(r'[ 	]+', ' ', ln).strip() for ln in text.split(NL)]
    return NL.join(ln for ln in lines if ln)


def literal_masked(clean_text):
    """Mask literal *contents* so a changed label does not count as equivalent."""
    return squash(strip_noise(clean_text, blank_literals=True))



def strict_lines(method):
    """Per-line cleaned text with only *leading/trailing horizontal* whitespace removed.

    Deliberately strict: two methods are "equivalent" only if they have the same
    number of lines and every line matches after trimming indentation. Anything that
    changes a token, adds a guard clause, or reorders statements fails this.
    """
    raw = method["raw"]
    cleaned = strip_noise(raw, blank_literals=True)
    return [ln.strip() for ln in cleaned.split(NL) if ln.strip()]



def strict_lines_raw(method):
    """Same as strict_lines but keeps literal contents, so a changed string/label differs."""
    return [ln.strip() for ln in strip_noise(method["raw"], blank_literals=False).split(NL) if ln.strip()]


def main():
    lb_path, mb_path, out_json = sys.argv[1], sys.argv[2], sys.argv[3]
    lb = open(lb_path, encoding="utf-8").read()
    mb = open(mb_path, encoding="utf-8").read()
    lbm = split_methods(lb)
    mbm = split_methods(mb)
    print("leanback: %d methods, %d lines" % (len(lbm), lb.count(NL) + 1))
    print("mobile  : %d methods, %d lines" % (len(mbm), mb.count(NL) + 1))

    lbmap, mbmap = {}, {}
    for m in lbm:
        lbmap.setdefault((m["name"], m["arity"]), []).append(m)
    for m in mbm:
        mbmap.setdefault((m["name"], m["arity"]), []).append(m)

    shared = sorted(set(lbmap) & set(mbmap))
    identical, equivalent, different = [], [], []
    for key in shared:
        if len(lbmap[key]) != 1 or len(mbmap[key]) != 1:
            different.append(key)
            continue
        a, b = lbmap[key][0], mbmap[key][0]
        a_lines = a["end_line"] - a["start_line"] + 1
        b_lines = b["end_line"] - b["start_line"] + 1
        # Hard guard: a method that lost or gained a line cannot be "equivalent".
        # Without this, a dropped  statement compared equal.
        if a["raw"].strip() == b["raw"].strip():
            identical.append((key, a, b))
        elif a_lines == b_lines and strict_lines(a) == strict_lines(b) and strict_lines_raw(a) == strict_lines_raw(b):
            equivalent.append((key, a, b))
        else:
            different.append(key)

    def lines_of(pairs):
        return sum(a["end_line"] - a["start_line"] + 1 for _, a, _ in pairs)

    idl, eql = lines_of(identical), lines_of(equivalent)
    body_total = sum(m["end_line"] - m["start_line"] + 1 for m in lbm)
    only_lb = sorted(set(k[0] for k in set(lbmap) - set(mbmap)))
    only_mb = sorted(set(k[0] for k in set(mbmap) - set(lbmap)))

    print()
    print("shared (name,arity)      :", len(shared))
    print("  raw byte-identical     :", len(identical), "->", idl, "lines")
    print("  equivalent (whitespace):", len(equivalent), "->", eql, "lines")
    print("  body differs           :", len(different))
    print("leanback-only names      :", len(only_lb))
    print("mobile-only names        :", len(only_mb))
    print()
    print("MOVABLE CANDIDATE: %d lines / %d (%.1f%% of leanback method bodies)"
          % (idl + eql, body_total, 100.0 * (idl + eql) / body_total))
    print("  of which byte-identical: %d lines (zero-risk hoist)" % idl)

    json.dump({
        "leanback": {"path": lb_path, "lines": lb.count(NL) + 1, "methods": len(lbm)},
        "mobile": {"path": mb_path, "lines": mb.count(NL) + 1, "methods": len(mbm)},
        "shared_keys": len(shared),
        "identical": [{"name": k[0], "arity": k[1], "lines": a["end_line"] - a["start_line"] + 1,
                       "leanback_lines": [a["start_line"], a["end_line"]],
                       "mobile_lines": [b["start_line"], b["end_line"]]}
                      for k, a, b in sorted(identical, key=lambda x: -(
                          x[1]["end_line"] - x[1]["start_line"]))],
        "equivalent": [{"name": k[0], "arity": k[1], "lines": a["end_line"] - a["start_line"] + 1,
                        "leanback_lines": [a["start_line"], a["end_line"]],
                        "mobile_lines": [b["start_line"], b["end_line"]]}
                       for k, a, b in sorted(equivalent, key=lambda x: -(
                           x[1]["end_line"] - x[1]["start_line"]))],
        "different": ["%s/%d" % k for k in different],
        "leanback_only": only_lb,
        "mobile_only": only_mb,
        "identical_lines": idl,
        "equivalent_lines": eql,
        "movable_lines": idl + eql,
        "leanback_method_body_lines": body_total,
    }, open(out_json, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
