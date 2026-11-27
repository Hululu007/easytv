#!/usr/bin/env python3
"""delete-symbol.py - remove a dead method or field by structural location, with verification.

Companion to dead-symbols.py. That tool produces candidates; this one deletes exactly one
symbol and refuses to write anything it cannot prove it located correctly.

Safety rules, each of which has caught a real corruption in this repo before:

  * strings, chars and comments are masked before brace counting, so braces inside literals
    never affect depth;
  * the symbol must be found exactly once - ambiguous matches abort;
  * the file's total brace balance must be unchanged by the deletion;
  * the file must still end at depth 0;
  * the symbol's name must not appear anywhere else in the file afterwards.

Usage:
  python -I scripts/arch/delete-symbol.py FILE --line N --name NAME [--kind method|field] [--dry-run]
"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import _archlib as lib


def mask(src):
    """Same-length copy of src with strings/chars/comments replaced by spaces."""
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


def depth_at(code, pos):
    return code.count("{", 0, pos) - code.count("}", 0, pos)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("file")
    ap.add_argument("--line", type=int, required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--kind", choices=["method", "field"], default="method")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    src = open(args.file, encoding="utf-8", errors="replace", newline="").read()
    code = mask(src)
    eol = "\r\n" if "\r\n" in src else "\n"

    # byte offset of the requested declaration line
    lines = src.splitlines(True)
    if not (1 <= args.line <= len(lines)):
        print(f"ERROR: line {args.line} out of range", file=sys.stderr)
        return 2
    start = sum(len(l) for l in lines[: args.line - 1])
    line_text = lines[args.line - 1].rstrip("\r\n")

    if args.name not in line_text:
        print(f"ERROR: line {args.line} does not mention {args.name}", file=sys.stderr)
        print(f"       {line_text!r}", file=sys.stderr)
        return 2

    # the name must occur exactly once in the whole masked file
    occurrences = code.count(args.name)
    if occurrences != 1:
        print(f"ERROR: {args.name} occurs {occurrences} time(s) in {args.file}; refusing",
              file=sys.stderr)
        return 2

    indent = len(line_text) - len(line_text.lstrip())
    base_depth = depth_at(code, start)

    if args.kind == "field":
        # field ends at the ';' that closes its declaration
        end = code.find(";", start)
        if end < 0:
            print("ERROR: no terminating ';' for field", file=sys.stderr)
            return 2
        end += 1
        # swallow trailing newline
        while end < len(src) and src[end] in "\r\n":
            end += 1
            break
    else:
        # find the opening brace on the declaration line or shortly after
        brace = code.find("{", start)
        semi = code.find(";", start)
        if brace < 0 or (0 <= semi < brace):
            print("ERROR: declaration looks abstract/native; not supported", file=sys.stderr)
            return 2
        if code.count("\n", start, brace) > 8:
            print("ERROR: opening brace too far from signature", file=sys.stderr)
            return 2
        d = 0
        end = None
        for k in range(brace, len(code)):
            ch = code[k]
            if ch == "{":
                d += 1
            elif ch == "}":
                d -= 1
                if d == 0:
                    end = k + 1
                    break
        if end is None:
            print("ERROR: unbalanced braces", file=sys.stderr)
            return 2
        # swallow trailing newline and one blank line
        while end < len(src) and src[end] in "\r\n":
            end += 1
            break
        if end < len(src) and src[end:end + 1] in ("\r", "\n"):
            pass

    # include the leading indentation of the declaration line
    cut_start = start
    while cut_start > 0 and src[cut_start - 1] in " \t":
        cut_start -= 1

    new_src = src[:cut_start] + src[end:]

    # ---- verification ----
    new_code = mask(new_src)
    if new_code.count("{") - new_code.count("}") != code.count("{") - code.count("}"):
        print("ERROR: brace balance changed; aborting", file=sys.stderr)
        return 2
    if depth_at(new_code, len(new_code)) != 0:
        print("ERROR: file no longer ends at depth 0", file=sys.stderr)
        return 2
    if args.name in new_code:
        print("ERROR: name still present after deletion; aborting", file=sys.stderr)
        return 2

    removed_lines = src[:end].count("\n") - src[:cut_start].count("\n")
    print(f"OK  {os.path.basename(args.file)}: -{removed_lines} line(s), {args.name} "
          f"(depth {base_depth}, indent {indent})")
    if not args.dry_run:
        open(args.file, "w", encoding="utf-8", errors="replace", newline="").write(new_src)
    return 0


if __name__ == "__main__":
    sys.exit(main())
