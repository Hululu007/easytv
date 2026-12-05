# T4-C20：`history↔ui` 剪除（36 → 35）

> 恢复锚点（Recovery anchor）

## 目标与验收

从剩余 36 对里挑最低反向边的一对剪除。验收：`bidirectional_pairs` 下降；
`guard.sh` rc=0；`--self-test` rc=0；双变体 `test-gate` rc=0；双变体 `assemble*Debug` 通过；
不新增任何双向对。

## 结果

| 项 | 前 | 后 |
|---|---:|---:|
| `deps.bidirectional_pairs` | 36 | **35** |
| `totals.java_lines` | 577,032 | 577,035（+3） |
| `history → ui` | 2 个文件 | **0** |
| 新增双向对 | — | **0** |

## 选它的理由

36 对里按反向边升序：`bean↔history` 1/13、`node↔playback` 2/1 都已实测不可动
（前者反向边是真依赖，后者是共享协议），下一顺位里 `history↔ui` 是 **2/2 对称且两边都薄**，
一共只有 4 个文件。

## 根因：`EpisodeSeasonPolicy` 放错了包

实测 `history→ui` 的**全部**两个 import 都指向同一个类：

```
history/HistoryDisplayPolicy.java:7   import ...ui.helper.EpisodeSeasonPolicy;
history/HistorySourceResolver.java:19 import ...ui.helper.EpisodeSeasonPolicy;
```

而 `EpisodeSeasonPolicy`（255 行）自己**只依赖 `title` 包**：

```
ui/helper/EpisodeSeasonPolicy.java
  import com.fongmi.android.tv.title.MediaTitleParser;
  import com.fongmi.android.tv.title.MediaTitleRequest;
```

使用方横跨三个包：`ui` 10 处、`history` 2 处、`service` 1 处。它挂在 `ui` 下纯属历史遗留。

## 处置：移入 `title`

先确认 `title` 不反向依赖任何一方（否则等于把 1 对换成 3 对）：

```
title → history: 0   title → ui: 0   title → service: 0
=> history↔title / ui↔title / service↔title 均不在双向对中
```

移动后 `history` 不再 import `ui`，`history↔ui` 消失，且未新增任何对。

## 分段执行与验证

| 段 | 动作 | 结果 |
|---|---|---|
| 1 | `git mv` + 改包声明，删两行已同包的 `title.*` import | 编译报错，错误全部落在调用方（符合预期） |
| 2 | 改 8 个显式 import（含 `androidTest`） | — |
| 3 | **补 5 个 `ui/helper` 同包免 import 的引用** | 双变体编译通过 |
| 4 | **补 5 个 `testMobile` 同包免 import 的引用** | 双变体测试源集编译通过 |

第 3、4 段是这次真正容易漏的地方：Java 同包引用不需要 import，所以「改 import」这个动作
看不出它们；它们只在编译时才暴露。上一批 `db↔playback` 也是同类问题（`Migrations` 之外
还有 14 个调用方）。

## 验证

```
guard.sh                    rc=0（prune 后无提示）
guard.sh --self-test        rc=0
test-gate.sh --variant both rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
assemble MobileArm64_v8aDebug + LeanbackArm64_v8aDebug  BUILD SUCCESSFUL 50s
dep-graph.sh                35 对，history<->ui 不在列表
grep history/ import ui     无
```

## 未解决风险

- `EpisodeSeasonPolicy` 现在在 `title` 下，而 `ui/helper` 里另有 5 个类（`TmdbSeasonResolver`、
  `TmdbUIAdapter`、`TmdbEpisodeMatcher`、`EpisodeSeasonSegments`、`SourceEpisodeSeasonCache`）
  都依赖它。这些类自身也在 `ui/helper`，若后续要让 `ui` 不再依赖 `title`，
  需要同样的手段处理；本批没有动它们。
- 测试文件 `EpisodeSeasonPolicyTest` / `EpisodeSeasonPolicyGapTest` /
  `CrossSeasonEpisodeMappingTest` / `EpisodeSeasonSegmentsTest` / `TmdbEpisodeWiringTest`
  仍留在 `testMobile`，包名是 `…tv.ui.helper` 但被测类在 `…tv.title`。包名与位置不一致，
  是本次移动的遗留，不影响编译与运行。

## 下一步（恰好一个）

36→35 后按反向边升序，下一对是 `api↔playback`（2/10）：`api` 侧只有
`AdBlockStatsStore`、`VodSiteCatalog` 两个文件依赖 `playback`，先查这两个具体用到什么。
