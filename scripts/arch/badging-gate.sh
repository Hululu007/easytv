#!/usr/bin/env bash
# badging-gate.sh — 发布期硬门禁：用 aapt dump badging 断言 APK 的 uses-feature 声明。
#
# 为什么需要它（主方案 §4.8.4）：
#   `android.software.leanback` / `android.hardware.touchscreen` 等 uses-feature 的
#   `required` 默认值是 **true**。忘了写 `required="false"` 不会在运行期报任何错，
#   也不会让任何单测变红 —— 它只在 Play 商店/设备筛选时静默过滤安装包。
#   也就是说这是本项目唯一一类「本地全绿、用户装不上」的失败模式，
#   必须用可执行断言在发布前拦住。
#
# 用法：
#   bash scripts/arch/badging-gate.sh                       # 检查 debug 双变体
#   bash scripts/arch/badging-gate.sh --variant mobile
#   bash scripts/arch/badging-gate.sh --apk path/to/x.apk   # 检查指定 APK
#
# Exit: 0 通过, 1 断言失败, 2 用法/环境错误
set -uo pipefail

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "ERROR: not in a Git worktree" >&2; exit 2; }
cd "$repo_root"

VARIANT="both"
APK=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --variant) VARIANT="${2:-}"; shift 2 ;;
    --apk)     APK="${2:-}"; shift 2 ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "ERROR: unknown argument: $1" >&2; exit 2 ;;
  esac
done

# aapt: 取 SDK 里最新的 build-tools
SDK="$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null | tr -d '\r')"
[[ -n "$SDK" ]] || { echo "ERROR: local.properties has no sdk.dir" >&2; exit 2; }
AAPT=""
for candidate in $(ls -1d "$SDK"/build-tools/*/aapt 2>/dev/null | sort -V -r); do
  if [[ -x "$candidate" ]]; then AAPT="$candidate"; break; fi
done
if [[ -z "$AAPT" ]]; then
  # Windows 上是 aapt.exe
  for candidate in $(ls -1d "$SDK"/build-tools/*/aapt.exe 2>/dev/null | sort -V -r); do
    if [[ -f "$candidate" ]]; then AAPT="$candidate"; break; fi
  done
fi
[[ -n "$AAPT" ]] || { echo "ERROR: no aapt found under $SDK/build-tools" >&2; exit 2; }

apks=()
if [[ -n "$APK" ]]; then
  apks=("$APK")
else
  case "$VARIANT" in
    mobile)   apks=("app/build/outputs/apk/mobileArm64_v8a/debug/app-mobile-arm64_v8a-debug.apk") ;;
    leanback) apks=("app/build/outputs/apk/leanbackArm64_v8a/debug/app-leanback-arm64_v8a-debug.apk") ;;
    both)     apks=("app/build/outputs/apk/mobileArm64_v8a/debug/app-mobile-arm64_v8a-debug.apk"
                    "app/build/outputs/apk/leanbackArm64_v8a/debug/app-leanback-arm64_v8a-debug.apk") ;;
    *) echo "ERROR: --variant must be mobile|leanback|both" >&2; exit 2 ;;
  esac
fi

# 这些 feature 必须存在且为 not-required。缺一条就可能在商店侧被过滤。
REQUIRED_FALSE=(
  "android.software.leanback"
  "android.hardware.touchscreen"
  "android.hardware.microphone"
  "android.hardware.camera"
)

problems=0
for apk in "${apks[@]}"; do
  if [[ ! -f "$apk" ]]; then
    echo "ERROR: APK not found: $apk（先构建对应变体）" >&2
    exit 2
  fi
  badging="$("$AAPT" dump badging "$apk" 2>/dev/null)"
  if [[ -z "$badging" ]]; then
    echo "ERROR: aapt produced no output for $apk" >&2
    exit 2
  fi
  echo "==> $(basename "$apk")"
  for feature in "${REQUIRED_FALSE[@]}"; do
    if grep -q "uses-feature-not-required: name='$feature'" <<<"$badging"; then
      echo "    OK    $feature = not-required"
    elif grep -q "uses-feature: name='$feature'" <<<"$badging"; then
      echo "    FAIL  $feature = required  ← 会被设备筛选过滤" >&2
      problems=$((problems + 1))
    elif grep -q "uses-feature-not-required: name='$feature" <<<"$badging"; then
      echo "    OK    $feature = not-required (implied)"
    else
      echo "    FAIL  $feature 未声明  ← 默认 required=true" >&2
      problems=$((problems + 1))
    fi
  done
  # 额外护栏：任何仍为 required 的 hardware.* 都值得看一眼
  stray="$(grep -E "^\s+uses-feature: name='android\.(hardware|software)\." <<<"$badging" || true)"
  if [[ -n "$stray" ]]; then
    echo "    WARN  仍有 required 的 feature：" >&2
    sed 's/^/          /' <<<"$stray" >&2
    problems=$((problems + 1))
  fi
done

if [[ $problems -gt 0 ]]; then
  echo "" >&2
  echo "BADGING GATE FAILED: $problems 项" >&2
  exit 1
fi
echo ""
echo "BADGING GATE OK: 所有目标 feature 均为 not-required，无残留 required"
