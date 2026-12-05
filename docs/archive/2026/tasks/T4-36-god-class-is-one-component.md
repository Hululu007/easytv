# T4-36：按真实职责重算——`TmdbDetailActivity` 是**一个 875 方法的连通块**，不是 6 个 slice

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

`ADR-0013` 与 `ab1edfc` 已实测「按前缀口径的 6 个 slice 全部不成立」。
本批按**真实职责**（方法间调用关系）重算可搬方法集合，产出首个可执行 slice 的准确清单。

## 二、方法：不复用前缀，不看 `this.`，只建真实的调用图

统计脚本 `scripts/arch/slice-candidates.py`（本批新增，可复现）：

1. 解析出 195 个实例字段、912 个顶层方法；
2. 对每个方法体，找出它**读写的实例字段**与**调用的实例方法**（裸引用也算，
   不再用 `this.` 判定——`T4-30` 已证明那个判据会漏掉 `binding.x`/`getString()`/`player()`）；
3. 以「方法调用方法」为边做并查集，得到连通分量；
4. 一个分量算**可抽取**，当且仅当它**封闭**（不调用分量外的方法）且不含生命周期入口。

## 三、结果：可抽取的只有 124 行，其余全在一个连通块里

```
file: TmdbDetailActivity.java (13156 lines)
instance fields: 195   top-level methods: 912 (11102 lines in bodies)

connected components (methods linked by calls): 36
  CLOSED and not lifecycle-bound (extractable):   32  /  124 lines
  non-lifecycle members outside any extractable set: 10978 lines
```

最大的那个分量：

| 行数 | 方法数 | 分量外调用 | 代表成员 |
|---:|---:|---:|---|
| **10,966** | **875** | **0** | `AutoTmdbMatch`、`EpisodePosition`、`SourceEpisodeSeason`、`SourceMatch`、`SplitYearQuery` |

**975 个方法里 875 个在同一个连通分量内，占 10,966 行（方法体总长的 98.8%）。**

可抽取的 32 个小分量最大只有 8 行：

| 行数 | 方法 | 成员 |
|---:|---:|---|
| 8 | 1 | `dismissIntroSkipConfirm` |
| 8 | 2 | `inlineControlDialogTrack`, `showInlineTrack` |
| 7 | 1 | `onBright` / `onVolume` |
| 7 | 2 | `inlineControlDialogTitle`, `showInlineTitle` |
| 6 | 1 | `hasAdjacentEpisode` |
| … | | 其余全是 3–4 行的取值器 |

## 四、这组数据说明什么

### 4.1 「6 个 slice」的前提是错的，而且错得很彻底

`§4.6.2` 假设这个类可以按**主题**切成 6 块：`inline*` 一块、`episode*` 一块、
`theme*` 一块……连通分量分析否定了这个假设——**这 875 个方法不是「6 组巧合地叫不同名字」，
而是一张互相调用的网**。

举例：`showInlineEpisodes`（141 行）会调 `tmdbEpisodeTitle`、`buildEpisodeAdapter`、
`restoreEpisodeDetailFocus`……后者又调回 TMDB 匹配与季集缓存。**「inline」与「episode」
在这个类里不是两个关注点，是同一条执行路径的两段。**

### 4.2 可抽取的 124 行证明「先搬小方法」这条路走到了尽头

上一轮（`T4-28`/`T4-30`）靠搬这类小方法累计减了 300 余行。现在剩下的封闭小分量
总共 124 行，且全是 3–8 行的取值器——**再搬 124 行对 13,156 行是 0.9%**。

### 4.3 真正的解法是「先断开调用网」，而不是「找到能搬的边角」

要把这个类降到 6×800 = 4,800 行，必须先把那 875 个方法的调用网**按职责切开**——
也就是**先定义 slice 之间的接口**，再逐个把方法改写成调用接口而非直接调另一个方法。
这是**设计工作**（新接口、新边界、行为不变性论证），不是搬移工作。

`§4.6.2` 的纪律 2 说「一次只切一个 slice」——在连通图里这句话没有可执行含义：
**切任何一刀都会同时切到至少两个「slice」的成员。**

## 五、首个「可执行 slice」的准确清单

按本批数据，**没有满足 §4.6.2 纪律（≤800 行、封闭、不含 Activity）的 slice 可执行**。

唯一还能搬的是那 124 行，列举完整（`--min-lines 3` 全部结果）：

| 行数 | 方法 | 触及字段 |
|---:|---|---|
| 8 | `dismissIntroSkipConfirm` | 1 |
| 8 | `inlineControlDialogTrack`, `showInlineTrack` | 1 |
| 7 | `onBright` | 1 |
| 7 | `onVolume` | 1 |
| 7 | `inlineControlDialogTitle`, `showInlineTitle` | 0 |
| 6 | `hasAdjacentEpisode` | 2 |
| 4 | `getReaderVod` / `showInlineMultiThreadProxy` / `toggleInlineDanmaku` | 0–1 |
| 3 | `getMatchedTmdbItem` / `getMatchedTmdbDetail` / `getBinding` / `customWall` / `customWallMotion` / `getNavigationCallback` / `getExoView` / `inlineControlDialogAction` / `inlineControlDialogControl` / `inlineControlDialogLutView` / `inlineControlDialogPlayer` | 0–2 |

**这批合计 124 行，占目标差距（13,156 − 800 = 12,356 行）的 1.0%。**

搬它们不改变任何结论，只降低 `java_lines` 约 124 行（如果新类不带样板）。

## 六、与前几批记录的关系

| 记录 | 结论 | 本批如何修正 |
|---|---|---|
| `T5-B` | 「180 个方法 / 2,540 行只依赖 1–3 个 binding 视图，可直接搬」 | **错误**：那个统计用了「方法体含几个 `binding.x`」作判据，没算方法间调用。本批实测这些方法几乎都在那 875 个的大分量里 |
| `ADR-0013` | 「可搬上限约 2,540 行」 | 同上，上限实为 **124 行** |
| `ab1edfc` | 「S1 按前缀口径不成立」 | 正确，但只否定了 S1；本批否定的是**全部 6 个 slice** |

**三次错误的共同根因**：用**文本特征**（前缀、`this.`、`binding.` 计数）替代**调用图**。
本批第一次真的建了调用图。

## 七、当前位置

分支 `master`，本批只新增一个测量脚本与本文档，待提交。
`TmdbDetailActivity` 仍 13,156 行。

## 八、下一步（恰好一个）

阶段 3 若要继续，必须先做**调用网切分设计**：为那 875 个方法定义 slice 接口
（谁调谁、边界在哪、每个接口的最小方法集），并论证切分后行为不变。
这是独立的设计任务，需要用户授权（它改变类的公开形态，不是搬移）。

在此之前，可执行的工作只剩搬那 124 行——收益 1.0%，不建议单独立批。
