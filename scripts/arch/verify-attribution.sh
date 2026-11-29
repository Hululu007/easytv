#!/usr/bin/env bash
# verify-attribution.sh — 「门禁红，但红的每一条都有据吗？」
#
# 与 test-gate.sh 的分工：
#   test-gate.sh       问「有没有失败？」           → 有就红，这是它的职责
#   verify-attribution 问「红的每一条都归因了吗？」 → 有未归因的就红
#
# 本脚本**不参与** test-gate 判定，也不会让门禁变绿。它只证明：
#   1) known_failures 之外的失败全部属于某个 ADR 已解释的族；
#   2) known_failures 之内的失败全部带 category。
#
# 收尾指令 §2-1b 禁止把 inflate 失败登记成 known_failures，所以门禁必然红；
# 本脚本是该约束下「归因完整」这一结论的机器核验入口。
#
#   bash scripts/arch/verify-attribution.sh
#
# Exit: 0 全部已归因, 1 有未归因的失败, 2 缺少测试结果/基线文件。
set -uo pipefail

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "ERROR: not in a Git worktree" >&2; exit 2; }
cd "$repo_root"

PY=""
for candidate in python python3 py; do
  if command -v "$candidate" >/dev/null 2>&1 && "$candidate" -c 'import sys' >/dev/null 2>&1; then
    PY="$candidate"; break
  fi
done
[[ -n "$PY" ]] || { echo "ERROR: no working Python (tried python, python3, py)" >&2; exit 2; }

exec "$PY" -I scripts/arch/verify-attribution.py "$@"
