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
  # 4.6-c6 之后 mode 维度已删除，只剩 abi 维度，因此有**两个**包。mobile /
  # leanback / both / single 四个旧名字现在都表示「所有 ABI」，保留它们是为了让
  # 既有的调用脚本与 CI 配置不用改。
  #
  # 为什么必须两个都查：uses-feature 的 required 默认值是 true，漏写
  # required="false" 只会在商店侧静默过滤安装包。若只查 arm64，armeabi_v7a
  # 的清单回归（两个 ABI 的清单由同一份 main 清单生成，但仍可能是 abi 源集
  # 或 manifestPlaceholders 引入差异）就完全没有断言覆盖。
  case "$VARIANT" in
    mobile|leanback|both|single)
      apks=(
        "app/build/outputs/apk/arm64_v8a/debug/app-arm64_v8a-debug.apk"
        "app/build/outputs/apk/armeabi_v7a/debug/app-armeabi_v7a-debug.apk"
      ) ;;
    arm64|arm64_v8a)
      apks=("app/build/outputs/apk/arm64_v8a/debug/app-arm64_v8a-debug.apk") ;;
    armeabi|armeabi_v7a)
      apks=("app/build/outputs/apk/armeabi_v7a/debug/app-armeabi_v7a-debug.apk") ;;
    *) echo "ERROR: --variant must be mobile|leanback|both|single|arm64|armeabi" >&2; exit 2 ;;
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


# 组件清单断言（2026-11-29 新增，起因见 docs/tasks/T6-4.6-c6-remaining-strongly-connected.md §18）
#
# 背景：一次 Manifest 合并（commit 35a42d9）用 tools:node="remove" 把 16 个组件从
# 最终 APK 里彻底删掉了，而 guard.sh / 双变体 assemble / 本脚本的 uses-feature 断言
# **全部是绿的**。装上这样的包，点播放直接 ActivityNotFoundException。
#
# 所以这里补一层「组件必须在场」的断言：核心 Activity 一个都不能少。
REQUIRED_ACTIVITIES=(
  "com.fongmi.android.tv.ui.activity.HomeActivity"
  "com.fongmi.android.tv.ui.activity.VideoActivity"
  "com.fongmi.android.tv.ui.activity.LiveActivity"
  "com.fongmi.android.tv.ui.activity.SearchActivity"
  # 4.6-c6 转发壳的真身。壳只做 setClassName(...)+startActivity+finish，
  # 真身不在清单里就抛 ActivityNotFoundException——壳类在场不代表能用。
  "com.fongmi.android.tv.ui.activity.HomeActivityTv"
  "com.fongmi.android.tv.ui.activity.HomeActivityPhone"
  "com.fongmi.android.tv.ui.activity.LiveActivityTv"
  "com.fongmi.android.tv.ui.activity.LiveActivityPhone"
  "com.fongmi.android.tv.ui.activity.VideoActivityTv"
  "com.fongmi.android.tv.ui.activity.VideoActivityPhone"
)

for apk in "${apks[@]}"; do
  xmltree="$("$AAPT" dump xmltree "$apk" AndroidManifest.xml 2>/dev/null)"
  echo "    -- 组件清单"
  for activity in "${REQUIRED_ACTIVITIES[@]}"; do
    if grep -q "android:name([^)]*)=\"$activity\"" <<<"$xmltree"; then
      echo "    OK    ${activity##*.} 在场"
    else
      echo "    FAIL  ${activity##*.} 缺失 ← 组件从 APK 里消失了" >&2
      problems=$((problems + 1))
    fi
  done
done

if [[ $problems -gt 0 ]]; then
  echo "" >&2
  echo "BADGING GATE FAILED: $problems 项" >&2
  exit 1
fi
echo ""
echo "BADGING GATE OK: 所有目标 feature 均为 not-required，无残留 required"
