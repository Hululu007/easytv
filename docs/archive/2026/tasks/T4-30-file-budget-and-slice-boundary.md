# T4-30：解除文件数死锁 + 阶段 3 S1 的实测边界

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

上一批（`c0257a9`）登记了批次 C 停在 23 对，根因之一是 `java_files` 顶死在上限 2701，
导致任何「抽一个新类来减行」的方案都不可执行。本批：

1. 找并删除真正的死文件，腾出文件名额；
2. 用腾出的名额尝试阶段 3 的 S1「方法后动」。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `totals.java_files` | ≤2701（且本批应下降） | 2701 → **2699**（腾出 2 个名额） |
| `totals.java_lines` | 只减不增 | 576,982 → **576,962**（-20） |
| `deps.bidirectional_pairs` | ≤20 | 23（未变，本批不动环） |
| `guard.sh` | rc=0 | rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m38s（47.1MB）/ leanback 1m26s（45.5MB） |
| `approved-drift.json` | 只减不增 | 0 条 |
| `debt-baseline.pinned.json` | 不得触碰 | 未触碰 |

## 三、腾出名额的两个死文件

`gitcloud/drive/GitTask.java`（11 行）与 `GitTaskState.java`（8 行）是**互相引用、
且项目内零外部引用**的一对孤立类：

```bash
grep -rn "GitTask" --include=*.java --include=*.xml app/src
# 只有 GitTaskState.java 和 GitTask.java 自己
```

同包的 `GitDriveEngine` / `JGitDriveEngine` 用的是 `GitDriveState`，不是 `GitTask`。
删掉它们后 `java_files` 2701 → 2699，`java_lines` -20。

## 四、S1「方法后动」仍然不可行（第三次撞同一面墙）

腾出名额后核查了 S1 的真实工作量，结果是**比计划小两个数量级，且不可搬**：

### 4.1 32 个 `inline*` 方法只有 160 行

计划 §4.6.2 说 S1 承接「`inline*` 50 个状态字段 + 33 个方法（`initFusionPlayer` 203 行、
`showNativeEnhancedInlineEpisodes` 181 行、`toggleInlineFullscreen` 45 行等）」。

实测：`inline*` 前缀的方法共 **32 个、合计 160 行**（平均 5 行）。
最大的是 `inlinePlayerButtonMap`（31 行）。`initFusionPlayer` /
`showNativeEnhancedInlineEpisodes` / `toggleInlineFullscreen` 这三个**不以 `inline` 开头**，
按前缀统计根本没被算进来。

**「33 个方法」这个数字来自按前缀 grep，不是来自方法职责归类。**

### 4.2 那 160 行也不能搬

上一轮我用「方法体内是否出现 `this.`」判定可搬性，本轮复核发现这个判据**不成立**：

```java
private View inlineControlsView() {
    return Util.isMobile() ? binding.detailControlHost : binding.playerControls;
}
private CharSequence inlineDecodeText(boolean hasPlayer) {
    return hasPlayer ? player().getDecodeText() : getString(R.string.play_decode_idle);
}
private long inlineControlsHideDelayMs() {
    return Util.isMobile() ? Constant.INTERVAL_HIDE : INLINE_CONTROLS_HIDE_DELAY_MS;
}
```

它们**没有一处在写 `this.`**，但每一处都读了 Activity 的 `binding` / `getString` / `player()`。
**裸字段访问不会被 `this.` 正则捕获**——我在 `T4-28` 已经踩过同一个坑
（`dead-symbols.py` 也漏裸引用），这次用于可搬性判据又踩了一次。

结论：这 32 个方法全部依赖 Activity 宿主，搬进 `InlinePlaybackSession` 必须把
`binding`/`Context`/`player` 打包成一个 Host 参数，等于把 Activity 换个名字传进去——
正是 §4.6.2 纪律 4 明令禁止的形态。

### 4.3 `InlinePlaybackSession` 不存在，且建了也没内容放

`app/src/main/java/com/fongmi/android/tv/ui/detail/inline/` 下只有 `InlinePlaybackState.java`。
「状态先动」已完成（248 处 `inlineState.` 访问、49 个值字段已迁），
但「方法后动」没有可搬的方法——建一个空的 session 类只会增加一个文件。

## 五、三次撞同一面墙的汇总

| 批次 | 想做的事 | 撞的墙 |
|---|---|---|
| `c0257a9` | `setting↔utils` 注入 | `Setting.java` 行数 ceiling + `java_files` 满 |
| 本批 | S1 方法后动 | 方法全部依赖 Activity 宿主（真约束，非资源约束） |
| 本批 | 建 `InlinePlaybackSession` | 前两者 → 建了也是空壳 |

**共同点：计划 §4.6.2 里「按前缀归类」的字段/方法清单，与真实可搬集合没有对应关系。**
按前缀 grep 会把「名字含 inline」当成「职责属于 inline」，而这些方法大多只是
在 Activity 里读 binding 的小工具。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

阶段 3 的 6 个 slice 按前缀口径全部不成立（S1 已实测）。下一步应按**真实职责**
重新统计 `TmdbDetailActivity` 的可搬方法集合（而不是按 `inline*`/`episode*`/`theme*`
这类前缀），先产出准确的分片清单，再决定是否还有可执行的 slice。
在此之前不再尝试按前缀搬方法。
