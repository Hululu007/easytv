# ADR-0036：`TmdbUIAdapterTest` 的探针结论——47/61 已是行为测试，14 个文本锁各需一次重构

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-29（§3 剩余三个最大类的可行性探针）
- **相关**：ADR-0027（第一批 A 类迁移）、ADR-0032（第二批 + Robolectric 崩溃根因）、ADR-0035（`theme` 的 R 阻断）

> 状态说明：探针完成，整批迁移不做。

## Context

§3 点名四个最大的 lock 类，其中 `TvFocusRingContractTest`（1,510 行）已在 `c13be15`
做了部分迁移（14 个 token 类型化，但计数未降）。本批对其余三个中**最小的**
`TmdbUIAdapterTest`（1,341 行 / 61 个 `@Test`）做可行性探针。

## 测量一：这个类已经有 77% 是行为测试

按 `@Test` 切分，逐个数每个测试方法里有没有文本读取（`.contains(` / `Files.readString` / `read(`）：

| 类别 | 数量 |
|---|---:|
| **纯行为测试**（无任何文本读取） | **47** |
| 文本锁测试 | 14 |
| 合计 | 61 |

**这是本轮最重要的数字**：`TmdbUIAdapterTest` 并不是「1,341 行的文本锁」，
而是一个已经大部分行为化的测试类，被 14 个文本锁拖进 `source_text_locks` 的统计。

## 测量二：那 14 个文本锁，各需要一次生产代码提取

逐个看方法体，它们锁的都是**语句顺序或调用关系**：

| 测试 | `contains` 次数 | 锁什么 |
|---|---:|---|
| `mobileVideoActivityUsesFineGrainedTmdbRefreshHandlers` | 20 | Activity 里注册了哪些细粒度刷新回调 |
| `leanbackDirectTmdbPlaybackHydratesSynopsisWithoutFullDetailBind` | 18 | 直接播放路径不走完整详情绑定 |
| `tmdbRatingRequestsAreSharedAndLifecycleScoped` | 11 | 评分请求的共享与生命周期作用域 |
| `episodeMetadataUsesStructuredSeasonResolutionWithoutBlindFallback` | 1 + 68 行 | 季解析不能盲回落 |
| `autoMatchSkipsCachedSplitSeasonVariantBeforeSearching` | 3 | cache 检查必须在 TMDB 搜索**之前** |
| `tmdbDetailPlaybackHistoryUsesSourceAwareTitle` | 1 | 调用了 `sourceAwareTitle(...)` |
| `tmdbAdapterConsumesPrefetchWithoutTemporaryVod` | 3 | prefetch 不得 `new Vod(` / `enrichVod(` / `notifyVodChanged(` |
| 其余 7 个 | 1–4 | 同类模式 |

每一个都是「某段代码里必须出现某个调用，且顺序正确」。行为化需要先把那段逻辑
提取成可测函数——与 `TmdbDetailGenerationTest` 的 `isStaleLoad` 提取同一个量级。

**14 个 = 14 次小重构。** 不是「一个批次」，而且每次都要确认碰的不是 13,000 行的
`TmdbDetailActivity` 的热路径。

## 探针：做了最简单的那个，零生产代码改动

`tmdbDetailPlaybackHistoryUsesSourceAwareTitle` 锁的是
`TmdbDetailActivity.playbackHistoryName()` 里调用了
`TmdbUIAdapter.sourceAwareTitle(sourceVodName, matchedTmdbItem, matchedTmdbTitle())`。

而 `sourceAwareTitle` **本身已经是 public 静态方法**：

```java
public static String sourceAwareTitle(String sourceTitle, TmdbItem item, String tmdbTitle) {
    if (item != null && item.isTv() && EpisodeSeasonPolicy.resolveSourceSeason(sourceTitle) >= 0) return sourceTitle;
    return tmdbTitle;
}
```

所以可以**零生产代码改动**地行为化——直接驱动它，验证三条语义：

| 输入 | 期望 |
|---|---|
| TV 项 + 源标题带季（`某剧 第二季`） | 返回**源标题** |
| 电影项 + 源标题 | 回落到 TMDB 标题（电影没有季概念） |
| 空源标题 | 回落到 TMDB 标题 |

`TmdbUIAdapterTest` 61 个测试全部通过。

## Decision

1. **探针已完成并保留**（1 个测试从文本锁变成行为测试）。
2. **其余 13 个不做** —— 每个都要一次生产代码提取，量级与 `isStaleLoad` 相当。
   在 §3 的「4 个最大的类」这个范围内，`TmdbUIAdapterTest` 需要约 13 次重构才归零。
3. **`source_text_locks` 保持 206**（该类仍有 13 个文本锁，整体仍匹配 `SOURCE_TEXT_RX`）。

## 对 §3 剩余三个大类的判断

| 类 | 行数 | 文本锁测试数 | 归零需要 |
|---|---:|---:|---|
| `VideoActivityLayoutTest` | 4,240 | 159 | 159 次判断；其中大量是布局 XML 结构断言 |
| `TmdbDetailActivityLayoutTest` | 3,831 | 8（聚合入口）+ 132 个 `check__` | 132 次判断 |
| `TmdbUIAdapterTest` | 1,341 | **14**（已测） | 13 次生产代码提取 |

**`TmdbUIAdapterTest` 是三者中成本最低的**，仍需 13 次提取。另外两个更大。

## Alternatives

- **A：硬迁 `TmdbUIAdapterTest` 的 14 个。** 否决于本批：14 次生产代码改动 + 14 次
  全量验证（每次 ~9 分钟），远超单批范围；且 `TmdbDetailActivity` 已用掉 64/78 行
  `large_files` 余量，再插方法会顶到上限。
- **B：改 `SOURCE_TEXT_RX` 把「读资源文件」与「读 Java 源码」分开。** 这是 ADR-0025
  建议但一直未做的事。**本轮实测再次支持这个方向**：`TvFocusRingContractTest` 的 65 处
  `read` 全是资源，`TmdbUIAdapterTest` 的 47/61 根本不含文本读取。口径修正比逐类迁移
  的成本低一个数量级。但它需要一条 ADR + 一次基线重冻，是独立决策。
- **C：删掉这些测试。** 否决：它们锁的是真实不变量（语句顺序、回调注册、不得出现的调用）。

## Consequences

- §3 的「4 个最大的类」在可预见的单批范围内**不可完成**。这不再是估算问题——
  本批给出了逐个的数字：159 / 132 / 13 次判断或重构。
- 探针本身是有价值的：它证明了「其中一部分可以零生产代码改动地迁移」，
  只要断言对象本身已是公开纯函数。
- `java_lines` 净变化 +5（探针测试体略长于原来的文本断言）。
- 本批最重要的产出是**数字**：`TmdbUIAdapterTest` 的 47/61 行为化率说明
  `source_text_locks` 这个指标严重高估了「文本锁」的实际规模——与 ADR-0025 的
  「83% 是测试读了文件」是同一结论的第二次独立验证。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest --tests '...TmdbUIAdapterTest'   # 61 tests, 0 failed
bash scripts/arch/metrics.sh            # source_text_locks=206（探针不改计数）
bash scripts/arch/guard.sh              # 绿
bash scripts/arch/test-gate.sh          # 全量
```

---

# 追加（2026-12-01）：剩余 13 个逐个核实完毕——全部锁实现细节，无一个可零改动迁移

探针之后把 `TmdbUIAdapterTest` 剩下 13 个文本锁逐个读完，并逐个检查它们锁的
token 是否还在生产代码里。

## 13 个的分布

| 目标文件 | 测试数 |
|---|---:|
| `TmdbUIAdapter.java` | 5 |
| `VideoActivity.java` | 7 |
| `TmdbDetailActivity.java` | 1 |

## `TmdbUIAdapter` 那 5 个：全部锁局部变量名/方法存在性

| 测试 | 锁什么 | 能否零改动迁移 |
|---|---|---|
| `episodeMetadataBindingIndexesTmdbEpisodesOnce` | `Map<Integer, TmdbEpisode> episodesByNumber = indexEpisodesByNumber(episodes);` 这个**局部变量声明**，以及 `episodesByNumber.get(resolvedNumber)` | ❌ 局部变量不可从外部观测 |
| `autoMatchSkipsCachedSplitSeasonVariantBeforeSearching` | cache 检查相对 TMDB 搜索的**字符下标顺序** | ❌ 需提取排序逻辑 |
| `episodeLoadsUseTheirOwnWidePoolAndCacheIsScopedToOneDetailRequest` | `this.episodeTasks = new Task.Scope(Task.largeExecutor());` 与 `seasonEpisodeCache.clear()` 的**位置** | ❌ 需把 executor/cache 生命周期对象化 |
| `tmdbAdapterConsumesPrefetchWithoutTemporaryVod` | `detailPrefetch.start(item` / `take(item)` 的顺序，且 prefetch 体内**不得**出现 `new Vod(`/`enrichVod(`/`notifyVodChanged(` | ❌ 「不得出现」类断言只能靠文本 |
| `episodeMetadataUsesStructuredSeasonResolutionWithoutBlindFallback` | `TmdbSeasonResolver.resolve(` 与 `currentEpisodeMetadataSeason()` 的存在与相对位置 | ❌ 需提取季解析流程 |

## token 仍然存活——这些不是过时债务

逐个 grep 生产代码：

```
this.episodeTasks = new Task.Scope(Task.largeExecutor());   1 处
seasonEpisodeCache.clear();                                 3 处
detailPrefetch.start(item                                   1 处
indexEpisodesByNumber(episodes)                             1 处
TmdbSeasonResolver.resolve(                                 3 处
```

**全部命中。** 这 13 个测试锁的都是当前真实存在的实现约束，不是 c6 遗留的僵尸断言。
删掉它们是真丢保护。

## 为什么「不得出现 X」这类断言最难迁移

`tmdbAdapterConsumesPrefetchWithoutTemporaryVod` 有三条
`assertFalse(prefetchBody.contains("new Vod("))` 这类断言。它们的语义是
「prefetch 路径**不能**做这三件事」——这是一个**否定性全称断言**，
行为测试无法在有限输入下证明「不存在这样的路径」。

这类断言的正解是**类型/架构约束**（让 prefetch 路径拿不到 `Vod` 的构造权限），
那是主方案 §4.6 的垂直切片工作，不是单批能做的。

## 对 §3 的最终判断

四个最大类的归零成本（全部实测，不再是估算）：

| 类 | 行数 | 文本锁 | 归零需要 | 可行性 |
|---|---:|---:|---|---|
| `VideoActivityLayoutTest` | 4,240 | 159 | 159 次判断 | ❌ 单批不可能 |
| `TmdbDetailActivityLayoutTest` | 3,831 | 132 `check__` | 132 次判断 | ❌ 单批不可能 |
| `TvFocusRingContractTest` | 1,510 | 65 处资源读 | Robolectric 读 stroke（compileSdk 37 不可用） | ❌ API 层阻断 |
| `TmdbUIAdapterTest` | 1,341 | 14（已迁 1） | 13 次生产代码提取 | ❌ 单批不可能 |

**§3 的「只做 4 个最大的类」这条在本轮不可交付。** 原因不是优先级，是这四个类
恰好是「断言密度最高、实现细节耦合最深」的那四个——按大小排序挑目标这个策略本身
选错了对象。预算内的可迁移对象是那些**断言已经驱动公开纯函数**的类
（`PlayerDetailControllerSourceTest`、`M3u8LegacyFallbackTest`、`TmdbDetailGenerationTest` 等），
它们恰好都不在最大的四个里。
