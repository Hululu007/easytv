"""zero-dep-pool.py - measure the zero-host-dependency method pool of one Java file.

ADR-0011's T5-A-1 metric: how many methods in TmdbDetailActivity reference no field of
the class and call no method of the class and invoke no inherited Activity/Context API.
That subset can be moved out with no host interface at all, so it is the part of the
god-class reduction that is machine-verifiable and monotone.

Caliber (deliberately conservative - if in doubt, a method is NOT in the pool):
  - every field reference of the method must be absent from the class's own fields
  - every method call must be either absent from the class's own methods, or itself
    in the pool (closure over callees)
  - no call to an Activity/Context/FragmentManager API from the inherited list

Usage:
  python -I scripts/arch/zero-dep-pool.py <File.java> [--list]
"""
import json
import re
import sys
from collections import defaultdict

BS = chr(92)
Q = chr(34)
SQ = chr(39)
NL = chr(10)

FIELD_DECL = re.compile(
    r'^    (?:(?:public|private|protected|static|final|volatile|transient)[ \t]+)+'
    r'[\w<>\[\],.?\s]+?[ \t]+(\w+)[ \t]*(?:=|;)', re.M)

SIG = re.compile(
    r'^[ \t]*(?:@[\w.]+(?:\([^)]*\))?[ \t]*\r?\n[ \t]*)*'
    r'(?:(?:public|private|protected|static|final|abstract|synchronized|native|default)[ \t]+)*'
    r'([\w<>\[\],.?\s]+?)[ \t]+(\w+)[ \t]*\(([^)]*)\)[ \t\r\n]*(?:throws [\w., \t]+)?\{', re.M)

# APIs that only exist because the code lives in an Activity/Context. A method that
# touches any of these cannot be moved without handing it a host object.
INHERITED = {
    "service", "player", "getCurrentFocus", "findViewById", "startActivity",
    "startActivityForResult", "getIntent", "getResources", "getString",
    "getApplicationContext", "getWindow", "getSupportFragmentManager", "runOnUiThread",
    "isFinishing", "isDestroyed", "getLayoutInflater", "setResult", "finish",
    "invalidateOptionsMenu", "getSharedPreferences", "getContentResolver",
    "getPackageManager", "getTheme", "onBackPressed", "getLifecycle",
    "getMenuInflater", "requestWindowFeature", "setRequestedOrientation",
    "getRequestedOrientation", "getWindowManager", "isCinemaStyle",
    "getSupportActionBar", "setSupportActionBar", "setContentView", "getAssets",
    "getFilesDir", "getCacheDir", "getDatabasePath", "getDrawable", "getColor",
    "getSplashScreen", "getOnBackPressedDispatcher", "onWindowFocusChanged",
    "dispatchKeyEvent", "onKeyDown", "onTouchEvent", "overridePendingTransition",
    "getMainLooper", "post", "postDelayed", "removeCallbacks", "requireContext",
    "getViewLifecycleOwner", "openFileOutput", "registerReceiver",
}

NOT_METHOD = {"if", "for", "while", "switch", "catch", "synchronized", "return",
              "new", "else", "try", "do", "assert", "throw"}


def strip_comments(src):
    out = []
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == Q or c == SQ:
            quote = c
            i += 1
            while i < n:
                if src[i] == BS:
                    i += 2
                    continue
                if src[i] == quote:
                    i += 1
                    break
                i += 1
            out.append('""')
            continue
        if c == '/' and i + 1 < n and src[i + 1] == '/':
            while i < n and src[i] != NL:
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


def split_methods(src):
    clean = strip_comments(src)
    methods = []
    last_end = -1
    for m in SIG.finditer(clean):
        if m.start() < last_end:
            continue
        ret, name, params = m.group(1).strip(), m.group(2), m.group(3).strip()
        if name in NOT_METHOD:
            continue
        rp = ret.split()
        if rp and rp[-1] in ("class", "interface", "enum", "record"):
            continue
        brace = clean.index('{', m.end() - 1)
        depth, i = 0, brace
        while i < len(clean):
            c = clean[i]
            if c == '{':
                depth += 1
            elif c == '}':
                depth -= 1
                if depth == 0:
                    break
            i += 1
        if depth != 0:
            continue
        # Only top-level members of the class are movable: members of a nested
        # type (record/enum/inner class) are part of that type and move with it.
        # m.start() may point at the first annotation line; find the actual
        # signature line (the one with the method name) to measure indentation.
        sig_line_start = clean.rfind(NL, 0, m.start() + m.group(0).index(name)) + 1
        head = clean[sig_line_start:]
        indent = len(head) - len(head.lstrip(' '))
        if indent != 4:
            continue
        # @Override methods are hooks into the superclass contract: they cannot move
        # without the host class, so they are not part of the movable pool.
        # The signature regex consumes leading annotations, so the @Override marker
        # is inside the match itself rather than before it.
        if "@Override" in m.group(0):
            continue
        # `protected` members are the host's extension contract: anonymous inner
        # classes and subclasses call them, so the host cannot lose them.
        if re.search(r'\bprotected\b', m.group(1)):
            continue
        body = clean[brace:i + 1]
        methods.append({
            "name": name,
            "params": params,
            "lines": src[clean.index('\n', 0) if False else 0:0] and 0,  # placeholder
            "body": body,
            "start": clean.count(NL, 0, m.start()) + 1,
            "end": clean.count(NL, 0, i) + 1,
        })
        last_end = i + 1
    return methods


def main():
    path = sys.argv[1]
    want_list = "--list" in sys.argv
    src = open(path, encoding="utf-8").read()
    methods = split_methods(src)
    fields = set(FIELD_DECL.findall(strip_comments(src)))
    names = {m["name"] for m in methods}

    refs = {}
    for m in methods:
        body = m["body"]
        f = {t for t in re.findall(r'\b([A-Za-z_][A-Za-z0-9_]*)\b', body) if t in fields}
        # `synchronized (instanceField)` locks host state; be explicit so a field that
        # only appears inside a monitor expression still blocks the move.
        f |= {t for t in re.findall(r'synchronized\s*\(\s*([A-Za-z_][A-Za-z0-9_]*)\s*\)', body)
              if t in fields}
        # only calls that resolve to *this* class count as a coupling edge
        c = {t for t in re.findall(r'\b([a-zA-Z_][A-Za-z0-9_]*)\s*\(', body) if t in names}
        c.discard(m["name"])
        inh = {t for t in re.findall(r'\b([a-zA-Z_][A-Za-z0-9_]*)\s*\(', body) if t in INHERITED}
        # Passing the host instance itself (as Activity, Context, or a listener owner)
        # is a host dependency even when no field is read. Without this, a method like
        # `dialog.show(this, item, source, this::onX)` scored as zero-dependency.
        if re.search(r'\(\s*this\s*[,)]', body) or re.search(r',\s*this\s*[,)]', body):
            inh.add("<passes-this>")
        if "this::" in body:
            inh.add("<method-ref-on-this>")
        refs[m["name"]] = (f, c, inh)

    # ADR-0011 T5-A-1 registered exceptions. These are methods that the caliber *would*
    # count as zero-dependency but which cannot move without pushing another
    # only-decrease metric up. They are reported separately so the pool number stays
    # honest rather than being either inflated or quietly argued away.
    #
    #   normalizeDetailMode
    #     Its only body is a Setting default-value guard (2 references). Inlining it
    #     multiplies setting_static_callsites at every call site; moving it needs a host
    #     for the same reason. Neither direction is a real improvement.
    #
    #   startDirectFromHistory
    #     Takes a History bean and forwards it to VideoActivity.startDirect, which needs
    #     the whole object: it reads getCid() and passes it to HistoryResumePayload.encode.
    #     Hosting this helper in InlineQuickFocus therefore adds that file to
    #     bean_history_files - measured: 56 -> 57 - i.e. it trades one only-decrease
    #     metric for another. Reducing the parameter to primitives would require changing
    #     HistoryResumePayload.encode's public contract, which is out of scope here.
    SETTING_GUARD = {"normalizeDetailMode", "startDirectFromHistory"}

    pool = {n for n in names if not refs[n][0] and not refs[n][1] and not refs[n][2]}
    exceptions = {n for n in pool if n in SETTING_GUARD}
    pool -= exceptions
    changed = True
    while changed:
        changed = False
        for n in list(pool):
            f, c, inh = refs[n]
            if f or inh or (c - pool):
                pool.discard(n)
                changed = True

    lines = {m["name"]: m["end"] - m["start"] + 1 for m in methods}
    total = sum(lines[n] for n in pool)
    print(json.dumps({
        "file": path,
        "file_lines": src.count(NL) + 1,
        "methods": len(methods),
        "pool_methods": len(pool),
        "pool_lines": total,
        "known_exceptions": sorted(exceptions),
    }, ensure_ascii=False))
    if want_list:
        for n in sorted(pool, key=lambda z: -lines[z]):
            print("  %4d  %s" % (lines[n], n))


if __name__ == "__main__":
    main()
