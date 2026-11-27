# T5-A-2 遗留：18 条失效的源码文本断言

> 状态：**未关闭**。`TmdbDetailActivityLayoutTest` 的 `episode` / `focus` 两个聚合入口
> 报出的失败，实际是 18 条独立的源码文本断言失效。
> 关联：ADR-0011（T5 门禁改写）、`3cea0c3`（132→8 聚合）、`ac41bd8`（S1d 抽取）

## 为什么这是一个必须单独记账的问题

`3cea0c3` 把 132 个 `@Test` 聚合成 8 个入口，聚合器 `run()` 会把同组内所有失败收集起来、
最后一次性报出。这保住了覆盖率，但**让失败条数在门禁视野里塌缩了**：

| 视角 | 看起来红了多少 |
|---|---|
| JUnit / XML / `known_failures` | **2 条**（`TmdbDetailActivityLayoutTest::episode`、`::focus`） |
| 实际失效的断言 | **18 条** |

`known_failures` 是按 `(class, test)` 匹配的，聚合后只能登记 2 条。于是"欠 18 条"在门禁上
表现为"欠 2 条"，下一位执行者会低估这块债。**这是聚合方案的已知代价，不是回归**，
但必须显式记账（见本文件与 `debt-baseline.json` 的 `detail` 字段）。

## 18 条清单与症状

共同根因：断言锚定的方法/字段已随阶段 3 的切片搬出 `TmdbDetailActivity`，
但断言仍按旧位置做 `indexOf`／`contains`，取到空串后失败。

| # | 原用例 | 症状（来自测试自身的失败消息） |
|---:|---|---|
| 1 | `returningFromExternalPlaybackRefreshesTheSelectedEpisodeFromHistory` | 外部播放返回后必须刷新历史并重绘剧集选中 |
| 2 | `manualTmdbEpisodeRebindWaitsForWindowFocusBeforeNextFrame` | 延迟 rebind 必须在下一帧执行并拒绝已销毁状态 |
| 3 | `colorfulDetailDoesNotKeepPlaybackServiceBoundBetweenEpisodeLaunches` | colorful 模式不得持有 PlaybackService |
| 4 | `repeatedEpisodeTapDoesNotRestartSamePendingInlinePlayback` | 同集请求 pending 时必须忽略重复点击 |
| 5 | `detailThemeToggleRestylesDynamicViewsWithoutRebuildingEpisodes` | 主题切换需就地重绘 chips / 外链 |
| 6 | `switchingLongStandaloneEpisodeFlagsReusesEpisodeRenderCaches` | 缺 episode render cache 方法（锚点 `private int sourceEpisodeNumber` 已移出） |
| 7 | `detailEpisodeToolsAndCardsKeepDistinctFocusChrome` | DPAD 移动应聚焦已可见卡片且不触发 re-scroll |
| 8 | `detailEpisodeTitleSharesToolFocusChromeAndNavigation` | 未聚焦季按钮在 light cinema 下保持 chip |
| 9 | `inlineEpisodesReuseSharedNativeEnhancedAdaptivePanel` | 原生增强面板需按整行移动焦点 |
| 10 | `detailEpisodeGridDpadUpDownUsesFullHeightRecyclerViewUntilBoundary` | 缺 detail episode focus helpers |
| 11 | `detailEpisodeRangeDpadDownUsesButtonPositionInsteadOfSelectedEpisode` | 空间焦点需回退到首个可见剧集 |
| 12 | `detailEpisodeListModeDpadLeftRightStaysInsideHorizontalEpisodeRow` | 缺 detail episode list focus helpers |
| 13 | `detailEpisodeListModeCentersTheFocusedCardLikeNativeEnhanced` | 列表模式对齐需走横向 LayoutManager |
| 14 | `detailEpisodeDownToTmdbRowsUsesImmediateFocusWithoutScrollFlicker` | 从剧集卡向下应停止行滚动 |
| 15 | `detailEpisodeHeaderToolsStayVisibleAndDpadReachable` | Activity 级按键分发需兜住子监听被绕过的情况 |
| 16 | `leanbackFusionEpisodeFocusTakesPriorityOverInlineSeekKeys` | 左右 seek 仅在播放器面板持有焦点时生效 |
| 17 | `detailFocusableButtonGroupsUseExplicitDpadNavigation` | 缺显式按钮导航 helpers（锚点 `private View horizontalFocusTarget` 已移出） |
| 18 | `detailExternalLinkFirstRowDpadUpReturnsToRecommendationCardRow` | 缺外链向上焦点 helpers（同上） |

## 已确认的部分搬迁去向（用于重定向，不是全部）

| 原锚点 | 现在的位置 |
|---|---|
| `private View horizontalFocusTarget` | `ui/detail/focus/InlineQuickFocus.java:357` → `static View horizontalFocusTarget(ViewGroup, View, boolean)` |
| `private int sourceEpisodeNumber` | `InlineQuickFocus.sourceEpisodeNumbers(...)`（集合形式） |
| `private boolean isSamePendingInlinePlayback` | 仍在 Activity（`:9791`），但调用点改成了 `InlineQuickFocus` 风格的谓词位置 |
| 34 个 TMDB 文本处理 | `ui/detail/data/TmdbTextParsing.java` |

## 处置规程（每条二选一，禁止"先留着"）

对每一条失效断言：

1. **重定向（首选，A/B 类）**：用 `git log -S '<锚点字符串>' --oneline` 找到搬迁提交，
   把断言改成读新文件、或改成 `TmdbTextParsing.xxx(` / `InlineQuickFocus.xxx(` 的形态。
   已有先例：`ac41bd8` 把 4 条断言按此规则改对了。
2. **退役（C 类）**：若该不变量已经由类型系统/结构化约束保证（例如字段消失后
   "字段在某文件里"本身不再成立），删除断言并在 `docs/adr/` 记一条，
   写明"放弃了哪个保护、由什么替代"。参照 ADR-0014 的写法。

**禁止**：把新发现的失效断言继续塞进 `known_failures` 而不写明条数。

## 验收标准

1. `TmdbDetailActivityLayoutTest` 的 `episode` / `focus` 两个聚合入口转绿，
   或只剩已登记并解释过的新债（且 `known_failures` 的 `detail` 字段同步更新）。
2. `debt-baseline.json` 的 `tests.known_failures` 中这两条聚合项的 `detail` 数组清空或缩短。
3. `bash scripts/arch/test-gate.sh --variant mobile` rc=0，且 `passed` 不低于 6,094。
4. `guard.sh` rc=0、`guard.sh --self-test` rc=0。

## 建议做法

不要一条一条手工改 18 遍。先写一个一次性脚本：
从 `TmdbDetailActivityLayoutTest` 里抽出这 18 个 `check__` 方法体，对每个
`indexOf("<marker>")` 判断该 marker 是否还在 `TmdbDetailActivity`；
不在的话在 `app/src/main` 全树 grep，命中唯一一个文件就自动把读取目标改过去，
命中多个或零个则列入人工清单。参考 `scripts/arch/replace-method.py` 的写法。
