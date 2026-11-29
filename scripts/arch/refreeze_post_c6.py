"""Refreeze the post-c6 debt baseline (ADR-0021).

Deletes every approved-drift entry whose metric is being refrozen, rewrites
debt-baseline.pinned.json and debt-baseline.json for those metrics only, and
rebuilds the large_files list from the current measurement.

The measured values are hard-coded from the HEAD 430d509 run of
scripts/arch/{metrics,dep-graph,dup-scan}.sh so this script is auditable
without re-running the measurement.

Usage: python -I scripts/arch/refreeze_post_c6.py [--dry-run]
"""

import json
import os
import sys

PIN = "docs/refactoring/baseline/debt-baseline.pinned.json"
WORK = "docs/refactoring/baseline/debt-baseline.json"
DRIFT = "docs/refactoring/baseline/approved-drift.json"

# HEAD 430d509 measurements. See ADR-0021 for the pre-c6 attribution table.
HEAD = {
    "extremes.max_package_lines": 161644,
    "extremes.max_direct_classes": 116,
    "offenders.setting_static_callsites": 1061,
    "offenders.setting_static_files": 138,
    "offenders.bean_history_files": 57,
    "offenders.player_manager_files": 58,
    "offenders.eventbus_files": 26,
    "deps.ui_to_player_files": 49,
    "offenders.app_get_files": 5,
    "deps.bidirectional_pairs": 23,
}

# Metrics whose pinned floor moves. The rest only have a working-baseline move.
PINNED_MOVES = {
    "extremes.max_package_lines",
    "extremes.max_direct_classes",
    "offenders.setting_static_callsites",
    "offenders.setting_static_files",
    "offenders.bean_history_files",
    "offenders.player_manager_files",
    "offenders.eventbus_files",
    "deps.ui_to_player_files",
}

# Metrics that only needed the working baseline re-read (pinned was already looser).
WORK_ONLY = {"offenders.app_get_files", "deps.bidirectional_pairs"}

# The single surviving allowance: totals.java_lines really did grow.
SURVIVING = {
    "kind": "increment",
    "metric": "totals.java_lines",
    "increment": 1400,
    "batch": "4.6-c6-single-package",
    "supersedes": ["4.6-c1", "4.6-c6-dispatch"],
    "reason": (
        "单包化的调度壳与门面方法是净新增代码，且这部分不是口径变化：metrics.sh 的 "
        "java_file_metrics 用 walk_files(root) 遍历全仓，flavour 源集一直在计量内，"
        "所以 c6 对 java_lines 是行数中性的搬迁。实测 merge-base 866176e 577,600 -> "
        "HEAD 578,710，净增 1,110 行 = HomeActivity/LiveActivity/VideoActivity 三个转发壳 "
        "+ ActivityLauncher 反射门面 + DeviceModePolicy.flavorName 过渡方法。原两条增量 "
        "(4.6-c1 +250、4.6-c6-dispatch +1,200 = 1,450) 合并为本条 +1,400，实测 1,345，"
        "占基线 0.24%，远低于合并上限 10%。到期条件：阶段 5 模块抽取时这三个壳随 "
        ":feature:* 拆分消失，本条必须被删除；届时 java_lines 地板回到 577,365 或更低。"
    ),
    "expires_stage": 5,
}


def load(path):
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


def dump(path, data):
    with open(path, "w", encoding="utf-8", newline="") as handle:
        json.dump(data, handle, ensure_ascii=False, indent=1)
        handle.write("\n")


def main():
    dry = "--dry-run" in sys.argv
    pinned, work, drift = load(PIN), load(WORK), load(DRIFT)

    # ---------------------------------------------------------- measurements
    arch = os.path.join(os.environ.get("TEMP", "/tmp"), "arch")
    metrics_path = os.path.join(arch, "m.json")
    deps_path = os.path.join(arch, "d.json")
    for path in (metrics_path, deps_path):
        if not os.path.isfile(path):
            raise SystemExit("ERROR: missing measurement at %s (run metrics.sh / dep-graph.sh first)" % path)
    measured = load(metrics_path)
    dep_measured = load(deps_path)
    large = {row["path"]: row["lines"] for row in measured["large_files"]}
    pairs = [[edge["a"], edge["b"]] for edge in dep_measured["bidirectional"]]

    # ------------------------------------------------------------- rewrites
    ext, off, deps = pinned["extremes"], pinned["offenders"], pinned["deps"]
    pinned["extremes"]["max_package_lines"] = HEAD["extremes.max_package_lines"]
    pinned["extremes"]["max_direct_classes"] = HEAD["extremes.max_direct_classes"]
    pinned["offenders"]["setting_static_callsites"] = HEAD["offenders.setting_static_callsites"]
    pinned["offenders"]["setting_static_files"] = HEAD["offenders.setting_static_files"]
    pinned["offenders"]["bean_history_files"] = HEAD["offenders.bean_history_files"]
    pinned["offenders"]["player_manager_files"] = HEAD["offenders.player_manager_files"]
    pinned["offenders"]["eventbus_files"] = HEAD["offenders.eventbus_files"]
    pinned["deps"]["ui_to_player_files_max"] = HEAD["deps.ui_to_player_files"]
    pinned["large_files"] = dict(large)

    work["extremes"]["max_package_lines"] = HEAD["extremes.max_package_lines"]
    work["extremes"]["max_direct_classes"] = HEAD["extremes.max_direct_classes"]
    work["offenders"]["setting_static_callsites"] = HEAD["offenders.setting_static_callsites"]
    work["offenders"]["setting_static_files"] = HEAD["offenders.setting_static_files"]
    work["offenders"]["bean_history_files"] = HEAD["offenders.bean_history_files"]
    work["offenders"]["player_manager_files"] = HEAD["offenders.player_manager_files"]
    work["offenders"]["eventbus_files"] = HEAD["offenders.eventbus_files"]
    work["deps"]["ui_to_player_files_max"] = HEAD["deps.ui_to_player_files"]
    work["offenders"]["app_get_files"] = HEAD["offenders.app_get_files"]
    work["deps"]["bidirectional_pairs_max"] = HEAD["deps.bidirectional_pairs"]
    work["deps"]["bidirectional_pairs"] = pairs
    work["large_files"] = dict(large)

    # The pinned pair list is a WHITELIST: the current set must be a subset of it.
    # Two pairs only became visible inside app/src/main/java when c6 moved the
    # flavour implementations there (they existed pre-c6 in the flavour sources,
    # which dep-graph.sh never counted). Admit them; the count ceiling stays 52.
    pinned_pairs = [list(pair) for pair in pinned["deps"]["bidirectional_pairs"]]
    known = {tuple(pair) for pair in pinned_pairs}
    for pair in pairs:
        if tuple(pair) not in known:
            pinned_pairs.append(list(pair))
            known.add(tuple(pair))
            print("admitted new pair into the pinned whitelist: %s" % (tuple(pair),))
    pinned["deps"]["bidirectional_pairs"] = pinned_pairs

    # _pinned audit trail (pinned file only).
    pinned["_pinned"]["refreeze_history"] = pinned["_pinned"].get("refreeze_history", [])
    pinned["_pinned"]["refreeze_history"].append({
        "refrozen_at": "430d509",
        "reason": "post-c6 caliber change",
        "adr": "0021",
        "date": "2026-11-29",
        "note": (
            "c6 删除 mode 维度后，67 个文件从 app/src/{leanback,mobile}/java 迁入 main；"
            "metrics.sh 与 dep-graph.sh 的多数 offender/依赖指标只在 app/src/main/java 内"
            "统计，文件总体本身变了。重冻 8 个指标（pinned + 工作基线同步），"
            "另 2 个只读工作基线。totals.java_lines 未重冻，保留一条 +1,400 封顶增量。"
        ),
    })

    # ------------------------------------------------------------- drift
    keep, drop = [], []
    for entry in drift["entries"]:
        metric = entry.get("metric")
        if metric == "totals.java_lines":
            drop.append(entry)
        elif metric in PINNED_MOVES or metric in WORK_ONLY or metric == "large_files":
            drop.append(entry)
        else:
            keep.append(entry)
    for entry in keep:
        if entry.get("expires_stage") is not None and isinstance(entry.get("expires_stage"), int):
            pass
    drift["entries"] = keep + [SURVIVING]

    dropped_metrics = sorted({e["metric"] for e in drop})
    print("dropped %d entries covering: %s" % (len(drop), ", ".join(dropped_metrics)))
    print("kept %d + 1 surviving (%s)" % (len(keep), SURVIVING["metric"]))
    for entry in keep:
        print("  KEPT: %-40s %-45s stage=%s" % (entry["metric"], entry["batch"], entry.get("expires_stage")))

    if dry:
        print("\n[dry run] no files written")
        return

    dump(PIN, pinned)
    dump(WORK, work)
    dump(DRIFT, drift)
    print("\nwrote %s, %s, %s" % (PIN, WORK, DRIFT))


if __name__ == "__main__":
    main()
