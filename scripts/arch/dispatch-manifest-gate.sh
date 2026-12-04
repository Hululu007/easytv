#!/usr/bin/env bash
# dispatch-manifest-gate.sh — 派生式清单检查（ADR-0079）。
#
# 为什么需要它：badging-gate.sh 的 REQUIRED_ACTIVITIES 是手写类名清单，
# 靠人记得同步。2026-12 的 P0 就是「壳用 setClassName 跳真身、真身没进清单」，
# 而当时四个门禁全绿。本门禁从源码里的字符串派发目标反推必须在清单里的组件。
#
# 用法：
#   bash scripts/arch/dispatch-manifest-gate.sh
#   bash scripts/arch/dispatch-manifest-gate.sh --variant arm64_v8aDebug
#   bash scripts/arch/dispatch-manifest-gate.sh --self-test    # 三项双向自测
#
# Exit: 0 通过, 1 有缺失, 2 用法/环境错误
set -uo pipefail

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "ERROR: not in a Git worktree" >&2; exit 2; }
cd "$repo_root"

PY="${PYTHON:-python}"
if ! "$PY" -c "import sys; sys.exit(0 if sys.version_info >= (3, 8) else 1)" 2>/dev/null; then
  if python3 -c "import sys; sys.exit(0 if sys.version_info >= (3, 8) else 1)" 2>/dev/null; then
    PY=python3
  else
    echo "ERROR: no python >= 3.8 found" >&2
    exit 2
  fi
fi

# -I：隔离模式，避免从当前目录/脚本目录加载到同名模块。
exec "$PY" -I scripts/arch/dispatch-manifest-gate.py "$@"
