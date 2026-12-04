#!/usr/bin/env bash
# androidtest-compile-gate.sh — 断言 instrumented 源集仍能编译并产出测试 APK。
#
# 为什么需要它（ADR-0079）：`app/src/androidTest` 曾在 2026-12 腐坏数月没人发现——
# 三个文件引用了已经不存在的 API，而**没有任何门禁编译这个源集**。
# `test-gate.sh` 只跑 JVM 单测，`badging-gate.sh` 只看主 APK，
# `assemble<Abi>Debug` 完全不碰 androidTest。结果是：
# 「instrumented 路径可用」这个假设一路绿灯地烂掉，直到有人真要跑设备测试才暴露。
#
# 本门禁只做**编译 + 打包**，不需要设备。跑得动就说明源集没有腐坏；
# 真正跑用例需要设备的场景由 CI 的 connected 任务负责，不在本地门禁范围内。
#
# 用法：
#   bash scripts/arch/androidtest-compile-gate.sh                 # 默认 arm64_v8aDebug
#   bash scripts/arch/androidtest-compile-gate.sh --abi armeabi_v7a
#   bash scripts/arch/androidtest-compile-gate.sh --skip-build     # 只校验产物是否新鲜
#
# Exit: 0 通过, 1 编译失败/产物缺失, 2 用法错误
set -uo pipefail

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "ERROR: not in a Git worktree" >&2; exit 2; }
cd "$repo_root"

ABI="arm64_v8a"
SKIP_BUILD=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --abi) ABI="${2:-}"; shift 2 ;;
    --skip-build) SKIP_BUILD=1; shift ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "ERROR: unknown argument: $1" >&2; exit 2 ;;
  esac
done

VARIANT="${ABI}Debug"
TASK=":app:assemble${VARIANT}AndroidTest"
APK="app/build/outputs/apk/androidTest/${ABI}/debug/app-${ABI}-debug-androidTest.apk"

echo "==> androidTest 编译门禁：$VARIANT"

if [[ $SKIP_BUILD -eq 0 ]]; then
  if ! bash gradlew "$TASK" --console=plain; then
    echo "" >&2
    echo "ANDROIDTEST COMPILE GATE FAILED: $TASK 编译失败" >&2
    echo "  instrumented 源集已腐坏。修好之前，任何「设备测试可用」的说法都不成立。" >&2
    exit 1
  fi
fi

if [[ ! -f "$APK" ]]; then
  echo "ANDROIDTEST COMPILE GATE FAILED: 没找到测试 APK：$APK" >&2
  exit 1
fi

# 产物必须比 androidTest 源码新，否则是陈旧包（编译被跳过/失败但残留旧产物）
newest_src="$(find app/src/androidTest -name '*.java' -printf '%T@\n' 2>/dev/null | sort -n | tail -1)"
apk_ts="$(stat -c '%Y' "$APK" 2>/dev/null || echo 0)"
if [[ -n "$newest_src" ]]; then
  newest_int="${newest_src%.*}"
  if (( apk_ts < newest_int )); then
    echo "ANDROIDTEST COMPILE GATE FAILED: 测试 APK 比 androidTest 源码旧（可能编译被跳过）" >&2
    echo "  apk=$apk_ts  newest_src=$newest_int" >&2
    exit 1
  fi
fi

size="$(stat -c '%s' "$APK" 2>/dev/null || echo 0)"
if (( size < 100000 )); then
  echo "ANDROIDTEST COMPILE GATE FAILED: 测试 APK 体积异常（$size bytes）" >&2
  exit 1
fi

echo ""
echo "ANDROIDTEST COMPILE GATE OK: $APK（$size bytes）"
echo "  注意：这只证明源集能编译，不代表用例已在设备上跑过。"
echo "  有设备时需补跑：启动 / 详情页 / 播放页 三条冒烟（见 ADR-0079）。"
