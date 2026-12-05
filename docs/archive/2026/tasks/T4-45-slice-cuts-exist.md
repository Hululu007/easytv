# T4-45：切片是可行的——125 个割点，保留 40 个就能分出 465 块

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**（新增一个可复现的割点分析脚本）。

## 一、目标

`T4-36` 测得 `TmdbDetailActivity` 是一个 875 方法的单一连通分量，据此判定
「按前缀切 6 个 slice 不成立」。但那个结论只回答了「按名字切不行」，
没有回答计划真正需要的问题：**为了让其余部分能分开，必须留多少在 facade 里？**

本批用割点（articulation point）分析回答这个问题。

## 二、方法

新增 `scripts/arch/slice-cut.py`（复用 `slice-candidates.py` 的解析器）：

1. 建与 `T4-36` 相同的**无向**调用图（方法 A 调用方法 B 即一条边）；
2. 用 Tarjan 求**割点**——删除后会使图不连通的顶点；
3. 贪心：每轮从当前割点里挑「删掉后分量最多、最大分量最小」的那个，重复。

割点的语义正好对应 §4.6.2 的 facade：**它是编排方法，别的 slice 要靠它互相到达。**

## 三、结果：125 个割点，切 40 个即分成 465 块

```
file: TmdbDetailActivity.java (12989 lines)
methods: 865   components with no cut: 233
articulation points: 125

greedy cut of 40 methods:
   facade cost: 1,806 lines across 40 methods
   resulting components: 465
   remaining methods placed in slices: 825
   largest slice: 68 methods / 625 lines
```

关键：**1,806 行的 facade + 最大的 slice 只有 625 行**。

对比 §4.6.2 的目标（facade ≤600 行 + 6 个 slice 各 ≤700/600/500/650/400/350）：

| 项 | 计划目标 | 本批实测 |
|---|---:|---:|
| facade | ≤600 行 | **1,806 行**（40 个方法） |
| 最大 slice | ≤700 行 | **625 行**（68 个方法） |
| slice 数 | 6 | 465（其中 6 个有 ≥10 方法） |

**slice 侧达标，facade 侧超 3 倍。** 这是买得到的：facade 超出的 1,200 行是
编排逻辑，把它压缩需要**设计接口**而不是继续切。

## 四、切出来的分量职责与计划的对应关系

贪心切出的前 6 个分量（≥10 方法）职责高度内聚：

| # | 方法数 | 代表方法 | 职责 | 对应计划 slice |
|---|---:|---|---|---|
| 1 | **68** | `advanceInlineEpisode`、`enterInlineFullscreen`、`hideInlineControls`、`inlineControlsView` | 内联播放/全屏/控制条 | **S1** `InlinePlaybackSession` |
| 2 | **39** | `applyTmdbResult`、`bindHeader`、`renderSeasonSelection`、`computeVisibleEpisodes` | TMDB 结果应用 + 季集渲染 | **S2** `EpisodeListPresenter` |
| 3 | **28** | `addFollowing`、`playbackHistoryPic`、`tmdbDetailTitle`、`availableSeasonNumbers` | 追剧/元数据/海报 | 计划外，新增 |
| 4 | **16** | `applyEpisodeViewport`、`updatePlayLabel`、`scrollEpisodeToSelected` | 剧集视图与 URL 回落 | **S2** 的一部分 |
| 5 | **11** | `completeTmdbLoad`、`searchResolvedTmdbMatch`、`initialStandaloneSeasonNumber` | TMDB 搜索/初始季推导 | **S4** `TmdbDetailRepository` |
| 6 | **10** | `handleInlineKey`、`onSeeking`、`toggleInlinePlayback` | 内联按键/手势 | **S6** `DetailInputRouter` |

**S1、S2、S4、S6 都以真实调用的形式出现了**，且边界比计划更准：
计划按前缀认为 S1 是「32 个 `inline*` 方法共 160 行」，实测 S1 是 **68 个方法、
625 行**——包括 `advanceInlineEpisode`、`enterInlineFullscreen` 这些不以 `inline`
开头的方法。

## 五、其余 459 个分量的形状

```
>= 10 methods:  6
==  1 method: 366
```

459 个分量里 **366 个是单方法**。它们不是「slice」，是叶子工具（取值器、
单步渲染）。它们的正确归属是**跟随调用它的那个 slice**，而不是各自成块。

所以真实的切片数是 **6 个大 slice + 若干叶子并回**，不是 465。

## 六、这修正了 `T4-36` 的结论（但不推翻它）

| 结论 | T4-36 | 本批 |
|---|---|---|
| 按前缀切 6 个 slice | **不成立** | 仍然不成立 |
| 整个类是一个连通块 | 是（875 方法 / 10,966 行） | 是（865 方法） |
| 能否切出内聚的分量 | **未测** | **能**：125 个割点，切 40 个即可 |
| facade 代价 | 未测 | **1,806 行**（超计划 3 倍） |

`T4-36` 说「需要设计接口」是对的；本批给出了**接口应该切在哪里**——
那 40 个割点方法就是 facade 的最小可行集合。

## 七、可执行方案（供裁决）

**阶段 3 的第一个可执行 slice：分量 #1（68 方法 / 625 行，内联播放）。**

理由：
1. 它对应计划的 S1，且实测边界清晰（割点已确定）；
2. 625 行 < 700 行目标；
3. 它需要的 facade 接口就是那 40 个割点里与 inline 相关的那几个
   （`initFusionPlayer` 222 行、`updateInlineButtons` 71 行、`showInlineEpisodes` 141 行、
   `startInlinePlayer` 75 行、`setupMobileInlineControl` 55 行、`showNativeEnhancedInlineEpisodes` 182 行）。

**但这一步仍然需要授权**：把 68 个方法搬进新类、并在 facade 里保留 6 个编排方法，
会改变 `TmdbDetailActivity` 的公开形态（新类、新接口、跨类调用），
且必须同批处置锁定 S1 的 SourceTest（`TmdbDetailActivityLayoutTest` 的
`inlinePlayback` 主题组）。

## 八、当前位置

分支 `master`，本批只新增一个脚本与本文档，待提交。
`java_lines` 576,997、`tmdb_detail_lines` 12,989、`pairs` 20 均未变。

## 九、下一步（恰好一个）

**等待授权后**执行分量 #1 的抽取（68 方法 → 新类，facade 保留 6 个编排方法）。

在此之前没有可执行的代码工作——`T4-44` 已把批次 2.1 的机械部分做完。
