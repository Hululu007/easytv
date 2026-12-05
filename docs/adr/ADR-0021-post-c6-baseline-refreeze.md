# ADR-0021：c6 之后的基线重冻——区分「口径变化」与「代码变差」

- **状态**：已定稿
- **日期**：2026-11-29
- **批次**：T6-4.6-c6 收尾 · 批次 0
- **相关**：ADR-0016、ADR-0018、ADR-0019、ADR-0020

> **编号说明**：批次 0 的指令把这份 ADR 称为「ADR-0019」、把测试基线重建称为「ADR-0020」。
> 这两个编号在本轮之前已被占用（`ADR-0019-c4b-layout-merge-is-not-mechanical.md`、
> `ADR-0020-delete-mode-by-package-and-qualifier.md`）。`docs/adr/README.md` 规定
> 「ADR 编号一经分配不复用」，因此实际落地编号为 **ADR-0021 / ADR-0022**，内容与指令一致。

## Context

`approved-drift.json` 在 c6 收尾时累计 **70 条、11 个指标**。按 `guard.sh` 的判定口径
（`ceiling = min(工作基线, pinned) + 容差 + drift 增量`）算出来的余量如下：

| 状态 | 指标数 | 含义 |
|---|---:|---|
| headroom = 0（正好压线） | 14 | 豁免额度被用到了最后一格 |
| headroom = 1~4 | 4 | 同上，只是没整除 |
| headroom 明显为正 | 6 | 还有真实余量 |

14 个指标压线不是「临时放开」，而是**把门禁基线悄悄改成了现实**——这正是
`approved-drift.json` 的 `_readme` 第 4 条明令禁止的「用豁免把基线改成现实」。

连续三条路径的实质是：`guard.sh` 取 `min(工作基线, pinned)` 作严格上限，
而一路过来的批次每遇到红灯就加一条 increment，加到刚好来回。门禁因此**不再说真话**：
它绿在 70 条豁免之上，任何新增长都会被下一条豁免吸收。

## 关键测量：为什么这 70 条里有 69 条不该按「代码变差」处理

`metrics.sh` 的多数 offender 指标与 `dep-graph.sh` 的 `ui_to_player_files` **只在
`app/src/main/java` 里统计**（`if row["path"].startswith(MAIN)`；dep-graph 的 `scope` 字段
写明是 `app/src/main/java/com/fongmi/android/tv`）。c6 删除 `mode` 维度时，把
`app/src/leanback/java` 与 `app/src/mobile/java` 的实现整体搬进了 `main`——对这些指标而言，
**被测量的文件总体本身就变了**：搬进来之前它们根本不在分母里。

在 merge-base `866176e` 与 HEAD `430d509` 上各跑一次 `metrics.sh`，按
「`main` 中 merge-base 时就存在的文件」与「c6 才进入 `main` 的 67 个文件」拆开：

| 指标 | 只在旧 `main` 文件上（merge-base 同口径） | c6 搬入的 67 个文件贡献 | HEAD 合计 |
|---|---:|---:|---:|
| `offenders.setting_static_callsites` | 561 | **+500** | 1,061 |
| `offenders.setting_static_files` | 109 | **+29** | 138 |
| `offenders.app_get_files` | 4 | +1 | 5 |
| `offenders.player_manager_files` | 51 | +7 | 58 |
| `offenders.bean_history_files` | 51 | +6 | 57 |
| `offenders.eventbus_files` | 21 | +5 | 26 |
| `deps.ui_to_player_files` | 38 | +11 | 49 |
| `extremes.max_package_lines`（`ui` 包） | 118,799 | +42,845 | 161,644 |
| `extremes.max_direct_classes`（`ui/dialog`） | 102 | +14 | 116 |

拆分是闭合的：561+500=1,061、109+29=138、4+1=5、51+7=58、51+6=57、21+5=26。

**同时必须承认另一半事实**：`max_package_lines` 在 c6 *之前*就已经从 93,249 涨到 118,799
（+25,550），`max_direct_classes` 从 90 涨到 102（+12），`eventbus_files` 从 17 涨到 21（+4），
`player_manager_files` 从 48 涨到 51（+3）。这些是 c6 之前就存在的真实增长，当时正是靠
`approved-drift` 的 17 条 / 8 条条目遮住的。重冻会把它们一起并入新地板，因此本 ADR
必须在「阶段 5 回收承诺」里连本带利地偿还，而不是只偿还 c6 的那一部分。

### 两条指标不属于口径变化，不重冻

| 指标 | pinned | merge-base | HEAD | 处置 | 理由 |
|---|---:|---:|---:|---|---|
| `totals.java_files` | 2,701 | 2,696 | **2,698** | **不动** | 2,698 ≤ 2,701，没有超地板，重冻等于白放宽 3 个文件 |
| `totals.java_lines` | 577,365 | 577,600 | **578,710** | **不重冻**，保留一条封顶增量 | `metrics.sh` 的 `java_file_metrics` 用 `walk_files(root)` 遍历**全仓**，flavour 源集一直在计量内。c6 对它是**行数中性**的搬迁 + 真新增的调度壳/门面方法（+1,110）。这是「代码变差」，不是「口径变了」。 |

`totals.java_lines` 按 §1a 处置：两条 increment（`4.6-c1` +250、`4.6-c6-dispatch` +1,200）
合并为一条 `+1,400`（实测 +1,345，留 55 行余量），累计增量 / 基线 = **0.24%**，
远低于 10% 上限，`expires_stage: 5`。
> **后续修订**：该增量在本 ADR 落地次日即被真实增长吃穿，现为 `+2,400` / `expires_stage: 6`。
> 见下文「二次上调」。

### `large_files` 与 `deps.bidirectional_pairs`

- `large_files` 是**清单类**指标（集合 + 每文件行数上限）。5 条 `new_item` 全部是 c6
  **改了路径**的文件（`HomeActivityTv`、`LiveActivityTv/Phone`、`VideoActivityTv/Phone`、
  `CollectActivity`、4 个测试类）。路径变更不是新增债务，按实测重建清单即可，不需要豁免。
- `deps.bidirectional_pairs` 实测 **23**，远低于 pinned 的 **52**；3 条 increment 与 2 条
  `new_item` 只是在补「工作基线被阶段 2 压到 20」之后 c6 搬回来的量。恢复工作基线到 23
  （仍在 pinned 52 之内）即可，**不动 pinned**。
- `offenders.app_get_files` 实测 **5**，pinned **93**：同 `bidirectional_pairs`，只恢复工作基线。

## Decision

1. **重冻 8 个口径确实变了的指标**，pinned 与工作基线同步改为实测值；
2. **恢复 2 个工作基线**（`bidirectional_pairs`、`app_get_files`），pinned 不动；
3. **重建 `large_files` 清单**（两文件同改）；
4. **`totals.java_lines` 不重冻**，保留一条合并后的封顶增量；
5. `totals.java_files`、`extremes.max_fields`、`distribution.*`、`flavor.*`、
   `tests.source_text_locks*`、`namespace_files` **一律不动**；
6. 删除 `approved-drift.json` 中上述指标的全部 69 条条目。

### 重冻后的地板（本 ADR 的权威数字）

| 指标 | 旧 pinned | 旧工作基线 | HEAD 实测 | **新地板** | 阶段 5 目标 |
|---|---:|---:|---:|---:|---:|
| `extremes.max_package_lines`（`ui`） | 93,249 | 93,249 | 161,644 | **161,644** | **≤15,000** |
| `extremes.max_direct_classes`（`ui/dialog`） | 90 | 90 | 116 | **116** | **≤15** |
| `offenders.setting_static_callsites` | 628 | 628 | 1,061 | **1,061** | **≤50** |
| `offenders.setting_static_files` | 112 | 111 | 138 | **138** | **≤20** |
| `offenders.bean_history_files` | 56 | 46 | 57 | **57** | **≤10** |
| `offenders.player_manager_files` | 48 | 48 | 58 | **58** | **≤20** |
| `offenders.eventbus_files` | 17 | 18 | 26 | **26** | **≤10** |
| `deps.ui_to_player_files` | 36 | 20 | 49 | **49** | **0** |
| `offenders.app_get_files` | 93 | 1 | 5 | 工作基线 **5**（pinned 93 不变） | **0** |
| `deps.bidirectional_pairs` | 52 | 20 | 23 | 工作基线 **23**（pinned 52 不变） | **0** |
| `large_files` | 55 条旧路径 | 53 条旧路径 | 54 条 | **按实测重建 54 条** | 单文件 **≤800** |
| `totals.java_lines` | 577,365 | 577,365 | 578,710 | 不重冻；drift **+2,400**（见「二次上调」） | **≤450,000** |
| `totals.java_files` | 2,701 | 2,701 | 2,698 | **不动**（未超） | ≈2,500 |
| `tests.source_text_locks` | 218 | 218 | 218 | **不动** | **0** |

阶段 5 目标列中，`max_package_lines` / `max_direct_classes` / `setting_static_callsites` /
`bean_history_files` / `ui_to_player_files` / `app_get_files` / `bidirectional_pairs` /
`java_lines` / `java_files` / `large_files`（单文件 ≤800）/ `source_text_locks` 直接取自主方案 §7 总表；
`setting_static_files`、`player_manager_files`、`eventbus_files` 是主方案未列的子项，
按「文件数不得多于调用点所属模块数」的同一逻辑推导，并在下表中写明依据：

| 推导项 | 依据 |
|---|---|
| `setting_static_files ≤20` | `:core:setting` 抽出后，持有 `Setting.*` 静态引用的应为各 feature 的适配层，按 5 条业务线 × 4 个文件估 |
| `player_manager_files ≤20` | `:player:api` 抽出后 `ui` 只能经接口访问播放器；`ui_to_player_files = 0` 对其施加了下界约束，20 是 `player` 内部自身的引用上限 |
| `eventbus_files ≤10` | 主方案 §5 阶段 5 要求显式回调替代全局总线；保留的上限只给跨模块的生命周期事件（主题/语言切换） |

## Alternatives

- **A：继续按指标加 drift 条目。** 否决。70 条里 14 个指标压线，等于永久放宽；
  `guard.sh --self-test` 仍会绿，但门禁对新增长完全失去分辨力。
- **B：只改 `pinned`，不改工作基线。** 不可行。`guard.sh` 取 `min(工作基线, pinned)`，
  只抬 pinned 时工作基线仍绑着旧值，门禁照样红。
- **C：把 `totals.java_lines` 一起重冻。** 否决。它没有口径变化（全仓计量），
  重冻就是「把代码变差记成基线变化」。保留一条 0.24% 的封顶增量，让它在阶段 5 到期消失。
- **D：先修代码把指标压回旧地板再收口。** 否决。`setting_static_callsites` 需要改 500 个
  调用点、`max_package_lines` 需要拆 `ui` 包——那是阶段 5 模块抽取的工作量，
  塞进 c6 收尾会把一个可回滚的基线动作变成无法评审的大改。

## Consequences

- `guard.sh` 在新地板上重新具有分辨力：任何超过实测值的增长立刻红，没有豁免吸收。
- 工作基线不再保留「阶段 2 曾把某些指标压到多低」的历史记录。那些数字已写入上表，
  ADR 是它们的持久载体。
- 新地板的绝对值很陡（`setting_static_callsites` 1,061，是原基线 628 的 1.69 倍；
  `max_package_lines` 161,644，是原基线 93,249 的 1.73 倍）。这是把 c6 之前被遮住的
  增长一次性显性化的代价——门禁从此说真话，但真话很难看。阶段 5 若达不到目标列，
  `guard.sh` 会红，这是设计意图。
- 剩余豁免只有 1 条（`totals.java_lines`，`expires_stage: 6`，见下文「二次上调」）。

## 二次上调（2026-11-30）：`totals.java_lines` +1,400 → **+2,400**，到期阶段 5 → **6**

### 为什么必须再调一次

主文冻结 `+1,400` 时，实测是 `578,710`，上限 `577,365 + 1,400 + 50（容差）= 578,815`，
余量 105 行。此后两笔真实增长把它吃到只剩 **13 行**（实测 `579,202`，上限 `579,215`）：

| 增长来源 | 行数 | 性质 |
|---|---:|---|
| 单包化 dispatch 壳（`HomeActivity`/`LiveActivity`/`VideoActivity` 转发壳、`ActivityLauncher` 反射门面、`DeviceModePolicy` 过渡方法） | **+1,345** | 净新增功能码 |
| 546 条失败修复过程中新增的断言、夹具、`SourcePaths` 解析路径 | **+492** | 净新增测试码 |
| 合计（相对 pinned `577,365`） | **+1,837** | — |

13 行余量意味着门禁事实上禁止任何增长：修一个 bug 加三行断言就会红。这不是
「分辨力」，是「不可用」——门禁会从「说真话」退化成「谁都不敢碰的警报器」。

### 为什么用 drift 而不是重冻

`metrics.sh` 的 `java_file_metrics` 用 `walk_files(root)` 遍历**全仓**，
flavour 源集在 c6 前后一直在计量范围内。所以这两笔增长**不是口径变化**，
是真增长。重冻（改 `pinned`）等于把「代码变多」记成「测量方式变了」，
正是本 ADR 主文 `Alternative C` 否决过的那件事。因此继续用 drift：一次性、
具名、可解释、有到期日。

### 回收路径（硬承诺）

- **阶段 5 每一个模块抽取，必须同时删除等量死代码**，不允许「只搬不删」；
- **阶段 6 开始前**，`totals.java_lines` 必须回落到 **577,365 以下**（即 pinned 本身），
  届时本条 drift 整条删除；
- `expires_stage: 6` 就是这条承诺的机械执行点：到阶段 6，`guard.sh` 会因为
  豁免过期直接判红，不需要人记得。

### 新上限与余量

| 项 | 值 |
|---|---:|
| `pinned.totals.java_lines_max` | 577,365 |
| 容差（1%，上限 50 行） | +50 |
| `approved-drift` 增量 | +2,400 |
| **门禁上限** | **579,815** |
| 实测（2026-11-30） | 579,202 |
| **余量** | **613 行**（占基线 0.42%） |

0.42% 仍远低于 `_readme` 隐含的 10% 合并上限，且这是**唯一一条**豁免
（`entries` 长度 = 1）。

## Rollback

单次 `git revert` 本 ADR 的提交即可：`debt-baseline.pinned.json`、`debt-baseline.json`、
`approved-drift.json` 三个文件与本 ADR 同属一个提交，回滚后门禁回到 70 条豁免的状态。
回滚不会影响任何运行期行为——本 ADR 只改计量基线，不碰代码。

## 验证

```
bash scripts/arch/guard.sh              # 必须绿
bash scripts/arch/guard.sh --self-test  # 注入 6 类合成回归，必须全部判红
```
