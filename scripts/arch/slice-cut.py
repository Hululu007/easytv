#!/usr/bin/env python3
"""slice-cut.py -- find the method cut-set that actually splits the god class.

T4-36 measured TmdbDetailActivity as ONE connected component: 875 methods,
10966 lines, zero calls leaving it. That killed the plan's premise that six slices
can be peeled off by name prefix, but it did not answer the question the plan
actually needs answered: what has to stay in the facade for the rest to split?

This script answers that. It builds the same undirected call graph and looks for
articulation points -- methods whose removal disconnects the graph. In 4.6.2's
terms those are the facade's orchestration methods: everything else can live in a
slice and reach the others only through the facade.

  python -I scripts/arch/slice-cut.py [--json] [--max-cut N]

Exit: 0 ok, 2 usage/env, 3 parse failure.
"""
import argparse
import collections
import json
import sys

sys.path.insert(0, "scripts/arch")
from importlib import util as _util  # noqa: E402

_spec = _util.spec_from_file_location("sc", "scripts/arch/slice-candidates.py")
sc = _util.module_from_spec(_spec)
_spec.loader.exec_module(sc)

PATH = "app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"


def build(path):
    lines, fields, methods = sc.parse(path)
    by_name = collections.defaultdict(list)
    for m in methods:
        by_name[m["name"]].append(m)
    for m in methods:
        m["calls"] = sorted({c for c in by_name
                             if c != m["name"] and
                             __import__("re").search(r"(?<![\w.$])" + __import__("re").escape(c) + r"\s*\(", m["body"])})
    return lines, fields, methods, by_name


def articulation_points(names, adj):
    """Tarjan on an undirected graph given as name -> set(names)."""
    index = {n: i for i, n in enumerate(names)}
    rev = names
    n = len(names)
    nadj = [set() for _ in range(n)]
    for a, bs in adj.items():
        for b in bs:
            i, j = index[a], index[b]
            nadj[i].add(j)
            nadj[j].add(i)

    disc = [-1] * n
    low = [0] * n
    parent = [-1] * n
    ap = set()
    clock = [0]

    for start in range(n):
        if disc[start] != -1:
            continue
        disc[start] = low[start] = clock[0]
        clock[0] += 1
        children = 0
        stack = [(start, iter(sorted(nadj[start])))]
        while stack:
            u, it = stack[-1]
            descended = False
            for v in it:
                if disc[v] == -1:
                    parent[v] = u
                    disc[v] = low[v] = clock[0]
                    clock[0] += 1
                    if u == start:
                        children += 1
                    stack.append((v, iter(sorted(nadj[v]))))
                    descended = True
                    break
                if v != parent[u]:
                    low[u] = min(low[u], disc[v])
            if descended:
                continue
            stack.pop()
            p = parent[u]
            if p != -1:
                low[p] = min(low[p], low[u])
                if parent[p] != -1 and low[u] >= disc[p]:
                    ap.add(p)
            elif children > 1:
                ap.add(u)
    return {rev[i] for i in ap}


def components(names, adj, removed):
    keep = [n for n in names if n not in removed]
    kset = set(keep)
    seen = set()
    comps = []
    for n in keep:
        if n in seen:
            continue
        stack = [n]
        seen.add(n)
        group = []
        while stack:
            u = stack.pop()
            group.append(u)
            for v in adj.get(u, ()):
                if v in kset and v not in seen:
                    seen.add(v)
                    stack.append(v)
        comps.append(group)
    return sorted(comps, key=lambda g: -len(g))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--path", default=PATH)
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--max-cut", type=int, default=40)
    a = ap.parse_args()

    try:
        lines, fields, methods, by_name = build(a.path)
    except OSError as e:
        print("ERROR: %s" % e, file=sys.stderr)
        return 2

    size = {m["name"]: m["lines"] for m in methods}
    names = sorted({m["name"] for m in methods})
    adj = {m["name"]: set(m["calls"]) for m in methods}
    for m in methods:
        for c in m["calls"]:
            adj.setdefault(c, set())

    aps = articulation_points(names, adj)
    base = components(names, adj, set())
    print("file: %s (%d lines)" % (a.path, len(lines)))
    print("methods: %d   components with no cut: %d" % (len(names), len(base)))
    print("articulation points (removal disconnects the graph): %d" % len(aps))
    print()

    if not aps:
        print("no articulation point: the graph is 2-connected, so no single method")
        print("can be held back in a facade to split it. A split needs a designed")
        print("interface, not a cut.")
        return 0

    # greedy: repeatedly take the articulation point that breaks the graph best
    removed = []
    remaining = set(names)
    history = []
    for _ in range(a.max_cut):
        cur_adj = {u: {v for v in vs if v in remaining} for u, vs in adj.items() if u in remaining}
        cur_names = sorted(remaining)
        cur_aps = articulation_points(cur_names, cur_adj)
        if not cur_aps:
            break
        best = None
        for cand in cur_aps:
            comps = components(cur_names, cur_adj, {cand})
            score = (len(comps), -max(len(g) for g in comps))
            if best is None or score > best[0]:
                best = (score, cand, comps)
        _score, cand, comps = best
        removed.append(cand)
        remaining.discard(cand)
        history.append({"removed": cand,
                        "lines": size.get(cand, 0),
                        "components": len(comps),
                        "largest": len(comps[0]) if comps else 0})

    cur_adj = {u: {v for v in vs if v in remaining} for u, vs in adj.items() if u in remaining}
    final = components(sorted(remaining), cur_adj, set())
    cut_lines = sum(size.get(n, 0) for n in removed)

    if a.json:
        print(json.dumps({"articulation_points": sorted(aps),
                          "cut": removed,
                          "cut_lines": cut_lines,
                          "history": history,
                          "component_count": len(final),
                          "component_sizes": [len(g) for g in final],
                          "components": [[n for n in g] for g in final]},
                         indent=2, ensure_ascii=False))
        return 0

    print("greedy cut, %d method(s) held back in the facade:" % len(removed))
    for h in history:
        print("  %-46s %3d lines -> %2d components, largest %3d"
              % (h["removed"], h["lines"], h["components"], h["largest"]))
    print()
    print("facade cost: %d lines across %d methods" % (cut_lines, len(removed)))
    print("resulting slices: %d, sizes (by method count): %s"
          % (len(final), [len(g) for g in final][:12]))
    print("remaining methods placed in slices: %d" % sum(len(g) for g in final))

    # largest slice detail
    if final:
        big = final[0]
        print()
        print("largest slice: %d methods, %d lines"
              % (len(big), sum(size.get(n, 0) for n in big)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
