# ADR-0036：`TmdbUIAdapterTest` 的探针结论——47/61 已是行为测试，14 个文本锁各需一次重构

- **状态**：已定稿（探针完成，整批迁移**不做**）
- **日期**：2026-12-01
- **批次**：T8-29（§3 剩余三个最大类的可行性探针）
- **相关**：ADR-0027（第一批 A 类迁移）、ADR-0032（第二批 + Robolectric 崩溃根因）、ADR-0035（`theme` 的 R 阻断）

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
