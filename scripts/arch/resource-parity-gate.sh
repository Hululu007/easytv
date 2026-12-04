#!/usr/bin/env bash
# resource-parity-gate.sh — 资源 parity 门禁（ADR-0083）。
#
# 为什么需要它（ADR-0082 的真实事故）：
#   单包化（ADR-0020）之后，res/layout* 里的布局**同时被电视和手机消费**。
#   如果布局引用的 style/string/color/dimen 只定义在 values-television 这类
#   qualifier 目录里，手机（默认配置）就解析不到：
#
#     InflateException: activity_video_phone line #410
#       Caused by: UnsupportedOperationException:
#           You must supply a layout_width attribute.
#
#   ——因为 style 没解析到，节点拿不到 layout_width。
#   lint 的 MissingDefaultResource 只认同名 layout/values 文件是否存在，
#   **不校验 layout 引用的资源在默认配置下是否有定义**，所以这类缺陷在
#   编译、单测、guard.sh、test-gate 全绿的情况下直接到真机才爆。
#   本次发版是靠一次性脚本扫出来的，脚本不是门禁；这就是那个门禁。
#
# 判据（纯静态，不跑 Gradle）：
#   1. 扫 app/src/main/res/layout*/**/*.xml 里所有
#      @style/ @drawable/ @color/ @string/ @dimen/ @layout/ @menu/ @mipmap/ @raw/ 引用；
#   2. 对每个引用，判断它是否有「无 qualifier 的 fallback 定义」：
#        - values 类型（style/string/color/dimen/…）→ 必须在 res/values/ 里有定义
#        - @color/X 也可以由 res/color/X.xml（selector）提供，两者都算 base
#        - drawable/mipmap → res/drawable/ 或任意 density 目录（lint 也认这条豁免）
#        - layout/menu/raw/anim/xml → 同名无 qualifier 目录
#   3. 我们的 res 里**完全没有**该资源 → 视为依赖（Material/Media3 等 AAR）提供，
#      **不算失败**（否则 Widget.Material3.* 这类会全部误报）；
#      只有「我们的 res 有它，但只在 qualifier 目录」才是真缺陷。
#
# 用法：
#   bash scripts/arch/resource-parity-gate.sh            # 判定，红则 exit 1
#   bash scripts/arch/resource-parity-gate.sh --verbose  # 每条引用都打印
#   bash scripts/arch/resource-parity-gate.sh --self-test # 三项自测（含注入探针）
#
# Exit: 0 通过, 1 有 qualifier-only 引用, 2 用法/环境错误
set -uo pipefail

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "ERROR: not in a Git worktree" >&2; exit 2; }
cd "$repo_root"

VERBOSE=0
SELF_TEST=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --verbose|-v) VERBOSE=1; shift ;;
    --self-test)  SELF_TEST=1; shift ;;
    -h|--help) sed -n '2,40p' "$0"; exit 0 ;;
    *) echo "ERROR: unknown argument: $1" >&2; exit 2 ;;
  esac
done

PY=""
for candidate in python python3 py; do
  if command -v "$candidate" >/dev/null 2>&1 && "$candidate" -c 'import sys' >/dev/null 2>&1; then
    PY="$candidate"; break
  fi
done
[[ -n "$PY" ]] || { echo "ERROR: no working Python (tried python, python3, py)" >&2; exit 2; }

ARGS=()
[[ "$VERBOSE" == "1" ]] && ARGS+=(--verbose)
[[ "$SELF_TEST" == "1" ]] && ARGS+=(--self-test)
[[ ${#ARGS[@]} -eq 0 ]] && ARGS+=(--gate)

exec "$PY" -I scripts/arch/resource-parity-gate.py "${ARGS[@]}"
