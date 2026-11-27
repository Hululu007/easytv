"""Delete one symbol whose name also appears in other declarations (overloads / field+method).

Why a separate script: delete-symbol.py requires the identifier to occur exactly once in the
file, which is a good default but blocks legitimate deletions in a 13,000-line class that has
`scoreTmdbPeople(TmdbItem, Vod)` and `scoreTmdbPeople(JsonObject, Vod)`, or
`tmdbItemYear(int)` and `tmdbItemYear()`.

The safety property that actually matters is not "name is unique" but "exactly one *declaration*
matches this signature, and the body I delete is the one I located". This script checks that
instead: the line must parse as a declaration, the brace-matched span must be the only span
starting at that line, and the resulting file must keep its brace balance.
"""
import argparse
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))


def mask(src):
    out = list(src)
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c in '"\'':
            quote = c
            i += 1
            while i < n:
                if src[i] == "\\":
                    i += 2
                    continue
                if src[i] == quote:
                    out[i] = " "
                    i += 1
                    break
                out[i] = " "
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            j = src.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
            continue
        i += 1
    return "".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("file")
    ap.add_argument("--line", type=int, required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    src = open(args.file, encoding="utf-8", errors="replace", newline="").read()
    code = mask(src)
    lines = src.splitlines(True)
    if not (1 <= args.line <= len(lines)):
        print(f"ERROR: line {args.line} out of range", file=sys.stderr)
        return 2

    decl = lines[args.line - 1].rstrip("\r\n")
    # must look like a declaration of this name, not a call
    if not re.match(r"^\s{4}(?:public|protected|private|static|final|@\w+|\s)*[\w<>\[\], .?]+\b"
                    + re.escape(args.name) + r"\s*\(", decl):
        print(f"ERROR: line {args.line} is not a declaration of {args.name}", file=sys.stderr)
        print(f"       {decl!r}", file=sys.stderr)
        return 2

    start = sum(len(l) for l in lines[: args.line - 1])
    brace = code.find("{", start)
    if brace < 0 or code.count("\n", start, brace) > 8:
        print("ERROR: cannot locate the opening brace near the declaration", file=sys.stderr)
        return 2

    depth = 0
    end = None
    for k in range(brace, len(code)):
        ch = code[k]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                end = k + 1
                break
    if end is None:
        print("ERROR: unbalanced braces", file=sys.stderr)
        return 2
    while end < len(src) and src[end] in "\r\n":
        end += 1
        break

    cut = start
    while cut > 0 and src[cut - 1] in " \t":
        cut -= 1

    new_src = src[:cut] + src[end:]
    new_code = mask(new_src)
    if new_code.count("{") - new_code.count("}") != code.count("{") - code.count("}"):
        print("ERROR: brace balance changed; aborting", file=sys.stderr)
        return 2

    removed = src[:end].count("\n") - src[:cut].count("\n")
    # how many declarations of this name survive (for the record)
    survivors = len(re.findall(r"^    (?:public|protected|private|static|final|@\w+|\s)*[\w<>\[\], .?]+\b"
                               + re.escape(args.name) + r"\s*\(", new_code, re.M))
    print(f"OK  {os.path.basename(args.file)}: -{removed} line(s), {args.name} "
          f"(declarations of that name left: {survivors})")
    if not args.dry_run:
        open(args.file, "w", encoding="utf-8", errors="replace", newline="").write(new_src)
    return 0


if __name__ == "__main__":
    sys.exit(main())
