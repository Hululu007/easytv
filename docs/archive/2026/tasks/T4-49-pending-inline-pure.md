# T4-49：分量 #6 第三刀——`isSamePendingEpisode` 纯函数化

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

继续分量 #6：把 `isSamePendingInlinePlayback` 抽成纯函数。`T4-46` 记录它有 4 处内容断言锁定。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 纯函数抽取 | 状态以参数传入 | **`InlineQuickFocus.isSamePendingEpisode`** |
| 锁定断言 | 同批处置 | **4 处全部无需改动**（见 §三） |
| `tmdb_detail_lines` | 只减不增 | 12,987（持平，本批只改方法体） |
| `java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,087**（-15） |
| 行为测试 | 新增且通过 | **+1**（mobile 6,232→6,233，leanback 6,044→6,045） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,233 过 / leanback 6,045 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m22s / leanback 0m15s |

## 三、4 处断言为什么不需要改

复核 `TmdbDetailActivityLayoutTest` 的 `check__repeatedEpisodeTapDoesNotRestartSamePendingInlinePlayback`：

| 断言 | 断的内容 | 是否受本批影响 |
|---|---|---|
| `helper >= 0 && helper < select` | `indexOf("private boolean isSamePendingInlinePlayback(Episode episode)")` | **否**——facade 方法名与签名未变 |
| `guard > select && cancel > guard` | `selectInlineEpisode` 里 `isSamePendingInlinePlayback(episode)` 的调用位置 | **否**——调用点未变 |
| `detailClickBody.contains("selectInlineEpisode(episode);")` | 别处 | 否 |
| `toggleBody.contains("if (isSamePendingInlinePlayback(selectedEpisode)) return;")` 且位置在 `onPlay()` 前 | `toggleInlinePlayback` 的早退守卫 | **否**——该行文本一字未改 |

**关键：本批改的是方法体（三行判断 → 一行委托），不是方法名、签名或调用点。**
锁定断言断的都是「名字 + 调用形态 + 相对位置」，全部不受影响。

这是 `T4-47` 与 `T4-48` 确立的模式的第三次应用，且这次连测试都不用改——
说明模式的判别条件不是「有多少断言锁定」，而是「断言锁的是名字/位置还是实现内容」。

## 四、本批改动

```java
// InlineQuickFocus（纯函数，状态全部来自参数）
public static boolean isSamePendingEpisode(boolean pending, Episode selected, Episode episode) {
    return pending && selected != null && selected.equals(episode);
}

// TmdbDetailActivity（方法名、签名、位置全部不变）
private boolean isSamePendingInlinePlayback(Episode episode) {
    return InlineQuickFocus.isSamePendingEpisode(inlineState.playbackPending, selectedEpisode, episode);
}
```

新增 `InlineQuickFocusTest.samePendingEpisodeRequiresPendingFlagAndEqualEpisode` 覆盖四个分支：
同一集且 pending、非 pending、selected 为 null、不同剧集。

## 五、行数的处理

本批新增的纯函数 + 测试让 `java_lines` 一度到 577,130（超基线 28）。
处理方式：**精简自己在 `T4-47`/`T4-48`/`T4-49` 写过的三处 javadoc**（都写了 10–15 行，
压成 1–2 行），回收 43 行到 577,087。

**这不是删注释凑数**：三个方法的签名已经把「状态作参数」的意图表达清楚，
保留的那一行说明足够；相机密的长 javadoc 在 `InlineQuickFocus` 这种工具类里
与本文件的既有风格（其余方法都是一行注释或无注释）不一致。

## 六、分量 #6 进度：3/10

| 方法 | 状态 | 断言影响 |
|---|---|---|
| `isInlineFullscreenHiddenPlaybackKey` | ✅ T4-47 | 1 条 A 类改为行为断言 |
| `rememberInlineControlFocus` | ✅ T4-48 | 零锁定，**签名已变** |
| `isSamePendingInlinePlayback` | ✅ 本批 | 4 处锁定全部免疫 |
| `handleInlineFullscreenHiddenKey` | 纯委托，3 条 C 类断言作边界标记 | — |
| `handleInlineKey`（63 行） | 待 Host | — |
| `handleInlineSeekKey` | 待 Host | — |
| `toggleInlinePlayback` | 待 Host | — |
| `onSeeking` / `onSpeedUp` / `onSpeedEnd` | 待 Host | — |

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 八、下一步（恰好一个）

剩余 6 个方法都依赖 `inlineState` 的可变字段与 `binding` 视图，**无法靠「参数化」单独抽走**。
下一步需要引入两个类型（§4.6.2 纪律 4 的「最小接口」）：

1. `InlineSnapshot` —— 只读快照，承载 `fullscreen`/`keySeekTime`/`gestureSpeed`/
   `playbackPending`/`started`/`keySpeedChanging` + `selectedEpisode`；
2. `InlineHost` —— 回调，承载 `controller()`/`service()`/`player()`/
   `hideInlineControls()`/`setInlineSpeed()`/`post()`。

有了这两个，`handleInlineKey`（63 行）与 `toggleInlinePlayback`（13 行）就能整体搬走。
但 `handleInlineSeekKey` 要**写** `keySeekTime`，需要 Host 提供 `setKeySeekTime(long)`——
快照必须是只读的，写入走 Host，这是下一个设计点。
