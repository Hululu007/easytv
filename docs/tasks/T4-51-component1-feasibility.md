# T4-51：分量 #1 的可行性精算——净收益 +567，但断言成本才是真门槛

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

按 `T4-45` 的割点结果执行分量 #1（68 方法 / 625 行）的抽取准备，
用 `T4-50` 的量化判据（搬走行数 > 适配器行数）先算账。

## 二、判据下的六个分量

`adapter ≈ 触及字段数 + 外部调用方法数`（每一项需要一行转发）。

| # | 方法 | 行数 | 触及字段 | 外部调用 | 适配器≈ | **净收益** |
|---:|---:|---:|---:|---:|---:|---:|
| **1** | **68** | **625** | 40 | 18 | 58 | **+567** |
| 2 | 39 | 546 | 49 | 46 | 95 | +451 |
| 3 | 28 | 301 | 26 | 1 | 27 | +274 |
| 4 | 16 | 130 | 14 | 4 | 18 | +112 |
| 5 | 11 | 241 | 6 | 24 | 30 | +211 |
| 6 | 10 | 127 | 6 | 16 | 22 | +105 |

**六个分量全部净正**，分量 #1 收益最大。

## 三、字段使用高度集中（分量 #1）

| 次数 | 字段 | 类型 |
|---:|---|---|
| 18 | `inlineState` | `InlinePlaybackState` |
| 12 | `binding` | `ActivityTmdbDetailBinding` |
| 10 | `history` | `History` |
| 9 | `selectedFlag` | `Flag` |
| 7 | `vod` | `Vod` |
| ≤5 | 其余 35 个字段 | 各种 |

**前 5 个字段占 56/86 次引用。** 这意味着一个 `InlineSnapshot`（承载 `inlineState`
的快照）+ 一个 `InlineHost`（承载 `binding`/`history`/`selectedFlag`/`vod` 的访问与
18 个外部方法）就能覆盖绝大部分。

## 四、我原本以为最小的一步，失败得很有信息量

先找「只依赖 `inlineState`」的方法作为第一批，筛出 5 个（28 行）：

```
11L  shouldShowInlinePauseInfo
 6L  setInlineFullscreenOrientation
 5L  enterInlineFullscreenIfCurrentInlinePlayback
 3L  isInlinePlayerSettledOnSelection
 3L  isInlinePlayerCurrentMediaReady
```

逐个读后发现**前四个全部调用 Activity 的其他方法**：

| 方法 | 它还调用 |
|---|---|
| `shouldShowInlinePauseInfo` | `isInlinePlayerMode()`、`service()`、`player()`、`isPaused()` |
| `setInlineFullscreenOrientation` | `getInlineFullscreenOrientation()`、`getRequestedOrientation()`、`setRequestedOrientation()` |
| `enterInlineFullscreenIfCurrentInlinePlayback` | `isCurrentInlinePlayback()`、`enterInlineFullscreen()` |
| `isInlinePlayerSettledOnSelection` | `isInlinePlayerCurrentMediaReady()` |

**我的筛选器只看字段、没看方法调用。** 这是本轮第四次「文本特征漏掉真实依赖」
（前三次：`T4-26` 的边成本估算、`T4-28` 的 `dead-symbols.py` 裸引用、
`T4-30` 的可搬性判据）。

只有 `isInlinePlayerCurrentMediaReady()`（1 行，`return inlineState.playerMediaReady;`）
是真正自足的。

## 五、真正的门槛不是适配器，是断言

分量 #1 的引号内方法名引用，按测试文件分布：

| 处数 | 文件 |
|---:|---|
| 14 | `TmdbDetailActivityLayoutTest` |
| 5 | `VideoActivityHistoryTitleTest` |
| 2 | `DetailModeControllerTest` |
| 2 | `DetailPlaybackHandoffSourceTest` |
| 2 | `VideoActivityLayoutTest` |
| 各 1 | `PluginFullscreenWiringTest`、`TmdbDetailDirectPlayTransitionSourceTest`、`TmdbDetailInlineOsdTitleTest`、`TmdbEpisodeWiringTest`、`TmdbDetailDirectFullscreenSourceTest`、`VideoDanmakuOwnershipTest` |
| 5 | `origin`（**误报**：只是字符串里含这个词） |

**真实引用约 30 处，`TmdbDetailActivityLayoutTest` 独占 14 处（47%）。**

### 5.1 一个关键的有利事实

抽查 `isInlinePlayerCurrentMediaReady` 的 3 处引用：

```java
progress.contains("if (!inlineState.playbackSettled || !isInlinePlayerCurrentMediaReady())")
source.contains("return inlineState.playbackSettled && isInlinePlayerCurrentMediaReady();")
```

**它们断的是「调用点」，不是「方法声明」。** 只要 facade 保留同名同签名的委托，
这些断言全部不受影响。

这与 `T4-49` 的发现一致：**断言的判别条件不是「有几处」，而是「断的是名字/位置还是声明文本」**。

## 六、结论与下一批的形状

**分量 #1 值得做，且可以做，但要按「声明断言」与「调用点断言」分开处理。**

抽查表明多数断言是调用点断言（天然免疫），少数是声明断言（需按 A/B/C 处置）。
这需要在正式搬迁前逐条核实，不能假设。

## 七、当前位置

分支 `master`，本批只新增本文档，待提交。
`java_lines` 577,101、`tmdb_detail_lines` 12,987、`pairs` 20 均未变。

## 八、下一步（恰好一个）

把分量 #1 的 30 处引用**逐条判定**属于「声明断言」（需处置）还是「调用点断言」（免疫），
产出准确的可执行清单。这是搬迁前必须完成的一步，且是本轮反复验证的必要步骤——
`T4-47`/`T4-48`/`T4-49` 三次都是因为先查清了断言性质才没白做。
