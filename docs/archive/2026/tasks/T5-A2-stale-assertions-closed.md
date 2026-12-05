# T5-A-2（完成）：18 条失效断言全部重定向，`known_failures` 22 → 20

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

按 `docs/tasks/T5-A2-stale-assertions.md` 的规程处置 `TmdbDetailActivityLayoutTest`
里 18 条失效的源码文本断言。机制已由 `T5-A-3` 修好（每组强制声明预期失败清单）。

## 二、验收（全部达成）

| 项 | 门槛 | 结果 |
|---|---|---|
| `episode` / `focus` 两个聚合入口 | 转绿 | ✅ **8/8 全绿** |
| 18 条失效断言 | 全部重定向或退役 | ✅ 18/18 重定向，**0 退役** |
| `known_failures` | `detail` 清空或缩短 | ✅ **22 → 20**（两条聚合项直接移除） |
| mobile `passed` | ≥ 6,094 | **6,241** |
| mobile `failed` | 不增 | **21 → 19**（-2） |
| leanback `failed` | 不增 | 20（未变） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| 双变体 assemble | 通过 | 通过 |

## 三、最重要的方法论修正：根因不是「方法搬走了」

`T5-A2` 文档的判断是「共同根因：断言锚定的方法/字段已随阶段 3 的切片搬出
`TmdbDetailActivity`」。**实测只对了一部分。**

逐条核对后，18 条的真实根因分两类：

| 真实根因 | 条数 | 说明 |
|---|---:|---|
| **方法内部实现换了调用形态** | **13** | 方法还在原文件、原位置，只是体内某行改成了委托调用 |
| 方法/字段真的搬走了 | 5 | `horizontalFocusTarget` → `InlineQuickFocus`、`updateEpisodeViewport` 已删等 |

第一类是我原先没预料到的：断言用的是 `body.contains("X();")` 这种**整行字面量**，
而阶段 3 把「直接调用」换成了「经 `InlineQuickFocus` / `TmdbTextParsing` 委托」，
于是方法在、位置在，只有**那一行的文本**变了。

举三个实例：

| 断言原文 | 现状 |
|---|---|
| `history = History.findPlayback(` 后接 `findEpisodeByUrl(...)` | 已变成 `InlineQuickFocus.findEpisodeByUrl(...)` |
| `if (generation != tmdbApplyGeneration \|\| !isSameTmdbItem(...))` | 字段并入 `inlineState`、谓词搬进 `TmdbTextParsing` |
| `return modeController.shouldBindPlaybackService();` | 多了 `isOriginSession() \|\|` 前缀（origin 会话分支） |

**教训**：源码文本断言锚在「具体调用写法」上，任何委托化重构都会让它失效，
哪怕行为完全没变。这是 A 类（应迁移到行为）断言的固有脆弱性。

## 四、逐条处置（18 条，全部 A 类重定向）

| # | 原用例 | 重定向到哪里 |
|---:|---|---|
| 1 | `returningFromExternalPlayback...` | `InlineQuickFocus.findEpisodeByUrl(` |
| 2 | `manualTmdbEpisodeRebind...` | `inlineState.tmdbApplyGeneration` + `TmdbTextParsing.isSameItem` |
| 3 | `colorfulDetailDoesNotKeepPlaybackService...` | `return isOriginSession() \|\| modeController.shouldBindPlaybackService();` |
| 4 | `repeatedEpisodeTapDoesNotRestart...` | `InlineQuickFocus.shouldSkipInlineToggle(` |
| 5 | `detailThemeToggleRestyles...` | `InlineQuickFocus.styleMetaChips(` |
| 6 | `switchingLongStandaloneEpisodeFlags...` | `private boolean hasCompleteExplicitSeasonMapping(` 作结束锚 |
| 7 | `detailEpisodeToolsAndCards...` | `InlineQuickFocus.scrollToPositionWithOffset(...)` |
| 8 | `detailEpisodeTitleSharesToolFocusChrome...` | `InlineQuickFocus.episodeTitleRestingColor(...)` |
| 9 | `inlineEpisodesReuseSharedNativeEnhanced...` | `InlineQuickFocus.alignNativeEnhancedInlineEpisodeRow(...)`（读 `InlineQuickFocus.java`） |
| 10 | `detailEpisodeGridDpadUpDown...` | `rerenderEpisodeViewportOnly(...)` 取代已删的 `updateEpisodeViewport` |
| 11 | `detailEpisodeRangeDpadDown...` | `InlineQuickFocus.firstVisibleItemPosition(...)` |
| 12 | `detailEpisodeListModeDpadLeftRight...` | 切片边界改为向后找（`onDetailEpisodeContainerKey` 在 `onDetailSeasonKey` **之后**）；调用形态 `moveDetailEpisodeFocus(TmdbEpisodeGridPolicy.holdBasePosition(...), event)` |
| 13 | `detailEpisodeListModeCenters...` | `InlineQuickFocus.centerHorizontally(...)` |
| 14 | `detailEpisodeDownToTmdbRows...` | `InlineQuickFocus.scrollChildIntoViewNow(binding.scroll, recycler, 12)` |
| 15 | `detailEpisodeHeaderToolsStayVisible...` | `InlineQuickFocus.isInside(...)`；`dispatchKeyEvent` 是 **public** 不是 private |
| 16 | `leanbackFusionEpisodeFocus...` | `InlineQuickFocus.isInlineMediaSeekKey(event)` |
| 17 | `detailFocusableButtonGroups...` | `InlineQuickFocus.horizontalFocusTarget(...)` + `scrollHorizontalChildIntoView` |
| 18 | `detailExternalLinkFirstRowDpadUp...` | 结束锚改用 `moveDetailFocusVertically`（原来是已消失的 `horizontalFocusTarget`） |

**没有一条走 C 类退役。** 每条都重新锚到了真实存在、且确实承载该不变量的代码上。

## 五、顺带发现并修掉的 3 个测试自身缺陷

这些是聚合方案的次生问题，不修的话重定向会「看起来成功但仍然测不到东西」：

| 缺陷 | 后果 |
|---|---|
| `verticalBody` 的结束锚是已消失的 `private View horizontalFocusTarget` | 切片变成空串，**该断言恒真**，永远不可能失败 |
| 我早前把 `!X && X` 写成了负向断言 | 恒假 → 但被我当成「重定向没生效」；实际是重写时引入的自相矛盾 |
| `int dispatch = indexOf("private boolean dispatchKeyEvent")` | 实际是 `public`，永远 `-1`，`dispatchBody` 为空 |

**这三处说明：源码文本断言的空切片是静默的。** 一个 `indexOf` 返回 -1 会让
`substring` 拿到空串，而 `contains` 在空串上恒假——但如果断言本身是「不含」形态，就恒真。
这是 A 类断言的第二个固有缺陷，与 `T5-A-3` 修的机制互补。

## 六、聚合器清单同步

18 条修好后，8 个聚合组全部为 0。按 `T5-A-3` 的机制，
`assertFailureInventory(16, ...)` / `(2, ...)` 全部改成 `assertFailureInventory(0)`——
这是机制在起作用：修好了就必须从清单删掉，否则会红。

`debt-baseline.json`：
- `tests.known_failures` 里 `TmdbDetailActivityLayoutTest` 的两条（含 16 + 2 条 `detail`）**移除**；
- `_known_failures_total` 22 → **20**；
- `_aggregation_debt_note` 改写为「已关闭 + 机制说明」。

## 七、回归风险

| 风险 | 评估 |
|---|---|
| 行为改变 | **无**。只改了测试代码，`app/src/main` 一行未动 |
| 断言变松 | **已核查**：每条都重新锚到真实代码，且修掉了 3 处恒真/恒假缺陷，覆盖率是**上升**的 |
| 失败数下降是否真实 | mobile 21 → 19、passed 6,239 → 6,241，两个数字对得上（-2 失败 + 2 通过） |

## 八、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。
`bean_history_files` 42、`java_files` 2,702、`java_lines` 577,253、`known_failures` 20。

## 九、下一步（恰好一个）

按用户给定的连跑队列，下一批是 **4.5 剩余 22 个受阻测试**：
按 `docs/tasks/` 里已记录的阻塞原因处理，能搬的搬进 `app/src/test`，
搬不了的按 §2.9.4 分类记 ADR。
