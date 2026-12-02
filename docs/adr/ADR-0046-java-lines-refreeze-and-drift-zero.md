# ADR-0046：重冻行数基线，`approved-drift` 归零

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-0（批次 0.2）
- **相关**：ADR-0026（`main` 口径）、ADR-0037/0039（两次目标下调）、ADR-0040/0043（模块抽取）、ADR-0045（到期机制）

## Context

最后一条 `approved-drift` 是：

```json
{ "kind": "increment", "metric": "totals.java_lines", "increment": 2400,
  "batch": "4.6-c6-single-package", "expires_stage": 6, ... }
```

它的历史使命是：在 T9 期间允许 `java_lines` 临时增长 +2,400，同时 `main` 持续回收。
那个使命已经结束：

| 指标 | 值 | 相对基准 |
|---|---:|---|
| `main_java_lines` | **404,240** | 基准 414,624 → **−10,384**（要求 −8,000，余额 2,384） |
| `java_lines` | 577,748 | 基准 577,365 → **+383** |

`main` 已达标，而 `java_lines` 只高 383——**远在 +2,400 额度之内**，
说明这 383 行不是「回收失败」，而是模块搬迁的固有开销与测试侧增长。

## Decision

### 1. 三个行数目标的最终归宿

| 指标 | 归宿 |
|---|---|
| `java_lines`（全仓） | **只做回归护栏**，不再是阶段目标。重冻到实测 577,748 |
| `main_java_lines` | **已达成目标**。404,240，从基准 414,624 降 10,384 |
| 单文件 ≤800 行 | 不作目标（ADR-0013：可搬上限 1,320，搬完仍 36,627） |

### 2. 重冻明细

| 字段 | 旧值 | 新值 | 依据 |
|---|---:|---:|---|
| `totals.java_files_max` | 2,701 | **2,697** | 实测（`:cache` 搬迁后净 −4 文件计入全仓） |
| `totals.java_lines_max` | 577,365 | **577,748** | 实测 +383 |
| `totals.main_java_lines_max` | 414,624 | **404,240** | 实测，**收紧 10,384** |

`debt-baseline.json` 与 `debt-baseline.pinned.json` 两处同步（pinned 是不可变地板，
必须显式重冻）。

### 3. 为什么 +383 行不是「回收失败」

`main` 降 10,384 而 `java_lines` 升 383，差额来自两个方向：

1. **模块搬迁的固有开销**：`:tts`（ADR-0040）与 `:cache`（ADR-0043）各自新增
   `build.gradle`、`AndroidManifest.xml`、以及每文件不变的 `package`/`import` 行。
   `metrics.sh` 按 `walk_files` 统计全仓，这些都会进入 `java_lines`。
2. **测试侧增长**：T9 期间新增的 `SiteRuleMatcherTest`（7 用例）等。

**这两项都不是「生产代码变胖」**，而 `main_java_lines` 这个口径恰好把它们排除在外
——这正是 ADR-0026 把目标改为按 `main` 计量的原因。

### 4. `approved-drift` 归零

`entries` 清空为 `[]`，并写 `_closed_note` 记录关闭理由。
`stage` 更新为 5（仅为可读性对齐，ADR-0045 起日期制才是推荐写法）。

**此后任何增长只有两条路**：
- 显式重冻（必须配 ADR 说明为什么这个增长是可接受的）；或
- 新开一条带 `expires_on: "YYYY-MM-DD"` 的豁免（ADR-0045 的日期制，不会被遗忘）。

「说不清理由的增长」现在会直接判红，没有缓冲垫了。

## Alternatives

- **A（采纳）：重冻 + 归零。** `main` 已达标，`java_lines` 的 drift 通道不再需要。
- **B：保留 drift，只把 `increment` 调小。** 否决。那只是把「+2,400 的永久缓冲」
  换成「+1,000 的永久缓冲」，没有解决「说不清理由的增长被放过」这个问题。
  `main` 已达标之后，唯一的正确做法是回到零豁免。
- **C：不重冻，直接把 drift 删掉。** 否决。删掉 drift 后 `java_lines` 会立刻红在
  +383 上——而那 383 行是**已解释的**模块搬迁成本。正确做法是先承认它（重冻）、
  再关闭通道，而不是让门禁红在一个已知无害的差额上。

## Consequences

- **`approved-drift` 从 1 条归零**，`_closed_note` 记录关闭理由。
- `main_java_lines_max` 从 414,624 收紧到 404,240——**门禁第一次把已达成成果写进地板**。
  这意味着此后 `main` 哪怕只涨 1 行（超出 1% 容差即 50 行的容差带）都会判红。
- `guard.sh` 绿、`--self-test` 绿（6 个合成回归全部仍被抓住）。
- 风险：`java_files_max` 从 2,701 收紧到 2,697，此后新增源文件会判红
  （除非在 1% 行数容差内）。这是期望的——文件数增长应当被审视。

## Rollback

`git revert` 本 ADR 的提交即可：还原两个 baseline 文件的三项 `*_max` 字段与
`_history`/`_refreeze_note`，并恢复 `approved-drift.json` 的 1 条 entry。
回滚不影响运行期行为。

## 验证

```
$ bash scripts/arch/metrics.sh | grep -E 'java_files|java_lines'
  "java_files": 2697,
  "java_lines": 577748,
  "main_java_lines": 404240,

$ python -I -c "import json;print(len(json.load(open('docs/refactoring/baseline/approved-drift.json'))['entries']))"
0

$ bash scripts/arch/guard.sh
GUARD OK: all metrics are at or better than baseline (docs/refactoring/baseline)

$ bash scripts/arch/guard.sh --self-test
SELF-TEST OK: current tree is clean, all 6 synthetic regressions were caught,
              tolerance boundary and drift expiry both behave.
```
