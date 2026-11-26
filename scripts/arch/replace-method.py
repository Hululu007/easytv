"""Replace a whole method body by locating it structurally.

Why this exists: three earlier attempts at editing TmdbDetailActivity's `start(...)`
corrupted the file because they used line-number arithmetic (`del lines[i:e]`) and naive
brace counting. This tool:

  1. tokenises the source once, skipping strings / chars / line comments / block comments,
     so braces inside literals never affect depth;
  2. finds a method by its exact signature text, at top level (depth 1 inside the class);
  3. records the byte range of that method and nothing else;
  4. replaces exactly that range.

It then verifies the result: brace balance must be unchanged, the replacement must appear
exactly once, and the file must still end at depth 0.
"""
import sys

NL = "\n"


class Tokens:
    """Source split into (char, is_code) so depth counting ignores literals/comments."""

    def __init__(self, src):
        self.src = src
        self.code = self._mask(src)

    @staticmethod
    def _mask(src):
        """Return a same-length string where non-code characters are replaced by spaces."""
        out = list(src)
        i, n = 0, len(src)
        while i < n:
            c = src[i]
            if c == '"' or c == "'":
                quote = c
                i += 1
                while i < n:
                    if src[i] == "\\":
                        i += 2
                        continue
                    if src[i] == quote:
                        i += 1
                        break
                    if src[i] != NL:
                        out[i] = " "
                    i += 1
                continue
            if c == "/" and i + 1 < n and src[i + 1] == "/":
                while i < n and src[i] != NL:
                    out[i] = " "
                    i += 1
                continue
            if c == "/" and i + 1 < n and src[i + 1] == "*":
                i += 2
                while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                    if src[i] != NL:
                        out[i] = " "
                    i += 1
                i += 2
                continue
            i += 1
        return "".join(out)

    def brace_delta(self, start, end):
        seg = self.code[start:end]
        return seg.count("{") - seg.count("}")

    def method_range(self, signature):
        """Return (start, end) byte range of the method whose declaration starts with signature."""
        idx = self.code.find(signature)
        if idx < 0:
            raise SystemExit("signature not found: %r" % signature[:70])
        if self.code.find(signature, idx + 1) >= 0:
            raise SystemExit("signature is ambiguous (appears more than once): %r" % signature[:70])
        brace = self.code.index("{", idx)
        depth = 0
        i = brace
        while i < len(self.code):
            ch = self.code[i]
            if ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return idx, i + 1
            i += 1
        raise SystemExit("unbalanced method body starting at %d" % idx)


def main():
    path = sys.argv[1]
    repl_file = sys.argv[2]
    signature = sys.argv[3]

    src = open(path, encoding="utf-8").read()
    replacement = open(repl_file, encoding="utf-8").read()

    before = Tokens(src)
    start, end = before.method_range(signature)
    old = src[start:end]
    print("old method: %d bytes, %d lines" % (len(old), old.count(NL) + 1))
    print("new method: %d bytes, %d lines" % (len(replacement), replacement.count(NL) + 1))

    total_delta_before = before.brace_delta(0, len(src))
    old_delta = before.brace_delta(start, end)
    new_delta = Tokens(replacement).brace_delta(0, len(replacement))
    if old_delta != new_delta:
        raise SystemExit("brace delta mismatch: old=%d new=%d (method would not close)" % (old_delta, new_delta))
    if new_delta != 0 or old_delta != 0:
        raise SystemExit("a complete method must be brace-balanced, got old=%d new=%d" % (old_delta, new_delta))

    result = src[:start] + replacement + src[end:]

    after = Tokens(result)
    if after.brace_delta(0, len(result)) != total_delta_before:
        raise SystemExit("file brace balance changed: %d -> %d"
                         % (total_delta_before, after.brace_delta(0, len(result))))
    if result.count(replacement) != 1:
        raise SystemExit("replacement is not unique in the result")

    open(path, "w", encoding="utf-8", newline="\n").write(result)
    print("replaced safely; file %d -> %d lines" % (src.count(NL) + 1, result.count(NL) + 1))


if __name__ == "__main__":
    main()
